package com.michael.chargecurve.ui

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.michael.chargecurve.R
import com.michael.chargecurve.data.ChargeDatabase
import com.michael.chargecurve.data.SettingsPrefs
import com.michael.chargecurve.data.WebDavConfig
import com.michael.chargecurve.databinding.FragmentSettingsBinding
import com.michael.chargecurve.sync.HistoryBackup
import com.michael.chargecurve.sync.WebDavBackupManager
import com.michael.chargecurve.sync.WebDavClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 设置页：采样频率配置 */
class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    private var webdavBusy = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // 亮屏采样频率
        val onMs = SettingsPrefs.getScreenOnInterval(requireContext())
        binding.onGroup.check(
            when (onMs) {
                2000L -> R.id.on2s
                5000L -> R.id.on5s
                10000L -> R.id.on10s
                else -> R.id.on1s
            }
        )
        binding.onGroup.setOnCheckedChangeListener { _, checkedId ->
            val ms = when (checkedId) {
                R.id.on2s -> 2000L
                R.id.on5s -> 5000L
                R.id.on10s -> 10000L
                else -> 1000L
            }
            SettingsPrefs.setScreenOnInterval(requireContext(), ms)
        }

        // 息屏采样频率
        val offMs = SettingsPrefs.getScreenOffInterval(requireContext())
        binding.offGroup.check(
            when (offMs) {
                10000L -> R.id.off10s
                30000L -> R.id.off30s
                60000L -> R.id.off60s
                else -> R.id.off5s
            }
        )
        binding.offGroup.setOnCheckedChangeListener { _, checkedId ->
            val ms = when (checkedId) {
                R.id.off10s -> 10000L
                R.id.off30s -> 30000L
                R.id.off60s -> 60000L
                else -> 5000L
            }
            SettingsPrefs.setScreenOffInterval(requireContext(), ms)
        }

        // 双芯电池开关
        binding.dualCellSwitch.isChecked = SettingsPrefs.isDualCell(requireContext())
        binding.dualCellSwitch.setOnCheckedChangeListener { _, checked ->
            SettingsPrefs.setDualCell(requireContext(), checked)
        }

        setupLockDisplaySettings()
        setupWebdavSettings()
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) updateOverlayPermissionButton()
    }

    /** 锁屏显示触发方式、显示项、权限入口和预览 */
    private fun setupLockDisplaySettings() {
        val ctx = requireContext()
        val trigger = SettingsPrefs.getLockDisplayTrigger(ctx)
        binding.lockDisplayTriggerGroup.check(
            when (trigger) {
                SettingsPrefs.LOCK_DISPLAY_TRIGGER_SCREEN_OFF -> R.id.lockDisplayScreenOff
                SettingsPrefs.LOCK_DISPLAY_TRIGGER_CHARGING -> R.id.lockDisplayCharging
                else -> R.id.lockDisplayOff
            }
        )
        binding.lockDisplayTriggerGroup.setOnCheckedChangeListener { _, checkedId ->
            val newTrigger = when (checkedId) {
                R.id.lockDisplayScreenOff -> SettingsPrefs.LOCK_DISPLAY_TRIGGER_SCREEN_OFF
                R.id.lockDisplayCharging -> SettingsPrefs.LOCK_DISPLAY_TRIGGER_CHARGING
                else -> SettingsPrefs.LOCK_DISPLAY_TRIGGER_OFF
            }
            SettingsPrefs.setLockDisplayTrigger(requireContext(), newTrigger)
            if (newTrigger != SettingsPrefs.LOCK_DISPLAY_TRIGGER_OFF &&
                !AndroidSettings.canDrawOverlays(requireContext())
            ) {
                requestOverlayPermission()
            }
        }

        val selected = SettingsPrefs.getLockDisplayItems(ctx)
        val boxes = linkedMapOf(
            SettingsPrefs.LOCK_DISPLAY_ITEM_TIME to binding.lockItemTime,
            SettingsPrefs.LOCK_DISPLAY_ITEM_DATE to binding.lockItemDate,
            SettingsPrefs.LOCK_DISPLAY_ITEM_STATUS to binding.lockItemStatus,
            SettingsPrefs.LOCK_DISPLAY_ITEM_BATTERY to binding.lockItemBattery,
            SettingsPrefs.LOCK_DISPLAY_ITEM_POWER to binding.lockItemPower,
            SettingsPrefs.LOCK_DISPLAY_ITEM_CURRENT to binding.lockItemCurrent,
            SettingsPrefs.LOCK_DISPLAY_ITEM_VOLTAGE to binding.lockItemVoltage,
            SettingsPrefs.LOCK_DISPLAY_ITEM_TEMP to binding.lockItemTemp,
            SettingsPrefs.LOCK_DISPLAY_ITEM_HEALTH to binding.lockItemHealth,
            SettingsPrefs.LOCK_DISPLAY_ITEM_CAPACITY to binding.lockItemCapacity,
            SettingsPrefs.LOCK_DISPLAY_ITEM_SESSION to binding.lockItemSession
        )
        boxes.forEach { (key, box) ->
            box.isChecked = key in selected
            box.setOnCheckedChangeListener { _, _ ->
                val newItems = boxes.filterValues { it.isChecked }.keys.toSet()
                SettingsPrefs.setLockDisplayItems(requireContext(), newItems)
            }
        }

        binding.btnLockDisplayPermission.setOnClickListener { requestOverlayPermission() }
        binding.btnLockDisplayPreview.setOnClickListener {
            if (SettingsPrefs.getLockDisplayItems(requireContext()).isEmpty()) {
                Toast.makeText(requireContext(), "请至少选择一个显示项", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            LockScreenDisplayActivity.start(requireContext(), wake = false, preview = true)
        }
        updateOverlayPermissionButton()
        updateDimAfterButton()
        binding.btnLockDisplayDim.setOnClickListener { showDimAfterDialog() }
    }

    private val lockDisplayDimOptions = listOf(
        0L to "永不",
        5000L to "5 秒",
        15000L to "15 秒",
        30000L to "30 秒",
        60000L to "1 分钟",
        120000L to "2 分钟",
        300000L to "5 分钟",
        600000L to "10 分钟"
    )

    private fun updateDimAfterButton() {
        val current = SettingsPrefs.getLockDisplayDimAfter(requireContext())
        val label = lockDisplayDimOptions.firstOrNull { it.first == current }?.second ?: "永不"
        binding.btnLockDisplayDim.text = "定时变暗：$label"
    }

    private fun showDimAfterDialog() {
        val current = SettingsPrefs.getLockDisplayDimAfter(requireContext())
        val labels = lockDisplayDimOptions.map { it.second }.toTypedArray()
        val checked = lockDisplayDimOptions.indexOfFirst { it.first == current }.coerceAtLeast(0)
        AlertDialog.Builder(requireContext())
            .setTitle("定时变暗")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                SettingsPrefs.setLockDisplayDimAfter(requireContext(), lockDisplayDimOptions[which].first)
                updateDimAfterButton()
                dialog.dismiss()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun updateOverlayPermissionButton() {
        val granted = AndroidSettings.canDrawOverlays(requireContext())
        binding.btnLockDisplayPermission.visibility = if (granted) View.GONE else View.VISIBLE
    }

    private fun requestOverlayPermission() {
        val ctx = requireContext()
        val intent = Intent(
            AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${ctx.packageName}")
        )
        try {
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION))
        }
    }

    /** WebDAV 配置与历史记录备份/恢复 */
    private fun setupWebdavSettings() {
        val ctx = requireContext()
        val config = SettingsPrefs.getWebDavConfig(ctx)
        binding.etWebdavName.setText(config.name)
        binding.etWebdavUrl.setText(config.url)
        binding.etWebdavUser.setText(config.username)
        binding.etWebdavPassword.setText(config.password)
        binding.etWebdavPath.setText(config.storagePath.ifBlank { "BatteryHelper" })
        updateWebdavFrequencyButton()
        val lastBackup = SettingsPrefs.getWebDavLastBackupTime(ctx)
        if (lastBackup > 0L) {
            binding.tvWebdavStatus.text = "上次备份：${formatTime(lastBackup)}"
        }
        binding.btnWebdavFrequency.setOnClickListener { showWebdavFrequencyDialog() }

        binding.btnWebdavSave.setOnClickListener {
            val saved = readWebdavConfig(showError = true) ?: return@setOnClickListener
            SettingsPrefs.setWebDavConfig(requireContext(), saved)
            binding.tvWebdavStatus.text = "配置已保存：${saved.name}"
            Toast.makeText(requireContext(), "配置已保存", Toast.LENGTH_SHORT).show()
        }
        binding.btnWebdavTest.setOnClickListener {
            runWebdavTask("测试连接") { cfg, _ ->
                WebDavClient(cfg).testConnection()
                "连接成功"
            }
        }
        binding.btnWebdavBackup.setOnClickListener {
            runWebdavTask("备份历史记录") { cfg, appContext ->
                val backup = WebDavBackupManager.performBackup(appContext, cfg)
                "备份成功：${backup.sessionCount} 条会话，${formatSize(backup.bytes.size)}"
            }
        }
        binding.btnWebdavRestore.setOnClickListener {
            runWebdavTask("恢复历史记录") { cfg, appContext ->
                val client = WebDavClient(cfg)
                val data = client.download(cfg.storagePath, HistoryBackup.FILE_NAME)
                    ?: throw IOException("云端未找到备份文件")
                val db = ChargeDatabase.get(appContext)
                val result = HistoryBackup.restore(db, data)
                "恢复完成：新增 ${result.added} 条，跳过 ${result.skipped} 条"
            }
        }
    }

    private fun readWebdavConfig(showError: Boolean): WebDavConfig? {
        val name = binding.etWebdavName.text?.toString()?.trim().orEmpty().ifEmpty { "WebDAV" }
        val url = binding.etWebdavUrl.text?.toString()?.trim().orEmpty()
        val username = binding.etWebdavUser.text?.toString()?.trim().orEmpty()
        val password = binding.etWebdavPassword.text?.toString().orEmpty()
        val path = binding.etWebdavPath.text?.toString()?.trim().orEmpty()
            .trim('/').ifEmpty { "BatteryHelper" }
        val error = when {
            !url.startsWith("https://") -> "服务器 URL 需以 https:// 开头"
            username.isEmpty() -> "请填写用户名"
            password.isEmpty() -> "请填写密码"
            else -> null
        }
        if (error != null) {
            if (showError) {
                binding.tvWebdavStatus.text = error
                Toast.makeText(requireContext(), error, Toast.LENGTH_SHORT).show()
            }
            return null
        }
        return WebDavConfig(name, url, username, password, path)
    }

    private fun runWebdavTask(
        actionName: String,
        task: suspend (WebDavConfig, android.content.Context) -> String
    ) {
        if (webdavBusy) return
        val config = readWebdavConfig(showError = true) ?: return
        val appContext = requireContext().applicationContext
        SettingsPrefs.setWebDavConfig(appContext, config)
        webdavBusy = true
        setWebdavButtonsEnabled(false)
        binding.tvWebdavStatus.text = "${actionName}中…"
        viewLifecycleOwner.lifecycleScope.launch {
            val message = try {
                withContext(Dispatchers.IO) { task(config, appContext) }
            } catch (e: Exception) {
                "${actionName}失败：${e.message ?: e.javaClass.simpleName}"
            } finally {
                webdavBusy = false
            }
            if (_binding == null) return@launch
            setWebdavButtonsEnabled(true)
            binding.tvWebdavStatus.text = message
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun setWebdavButtonsEnabled(enabled: Boolean) {
        binding.btnWebdavSave.isEnabled = enabled
        binding.btnWebdavTest.isEnabled = enabled
        binding.btnWebdavBackup.isEnabled = enabled
        binding.btnWebdavRestore.isEnabled = enabled
    }

    private val webdavFrequencyOptions = listOf(
        SettingsPrefs.WEBDAV_FREQ_MANUAL to "仅手动",
        SettingsPrefs.WEBDAV_FREQ_SESSION_END to "每次会话结束",
        SettingsPrefs.WEBDAV_FREQ_1_HOUR to "每小时",
        SettingsPrefs.WEBDAV_FREQ_6_HOURS to "每 6 小时",
        SettingsPrefs.WEBDAV_FREQ_12_HOURS to "每 12 小时",
        SettingsPrefs.WEBDAV_FREQ_DAILY to "每天",
        SettingsPrefs.WEBDAV_FREQ_3_DAYS to "每 3 天",
        SettingsPrefs.WEBDAV_FREQ_WEEKLY to "每周"
    )

    private fun updateWebdavFrequencyButton() {
        val current = SettingsPrefs.getWebDavBackupFrequency(requireContext())
        val label = webdavFrequencyOptions.firstOrNull { it.first == current }?.second ?: "仅手动"
        binding.btnWebdavFrequency.text = "备份频率：$label"
    }

    private fun showWebdavFrequencyDialog() {
        val current = SettingsPrefs.getWebDavBackupFrequency(requireContext())
        val labels = webdavFrequencyOptions.map { it.second }.toTypedArray()
        val checked = webdavFrequencyOptions.indexOfFirst { it.first == current }.coerceAtLeast(0)
        AlertDialog.Builder(requireContext())
            .setTitle("备份频率")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                SettingsPrefs.setWebDavBackupFrequency(
                    requireContext(),
                    webdavFrequencyOptions[which].first
                )
                updateWebdavFrequencyButton()
                dialog.dismiss()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun formatTime(ms: Long): String {
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
    }

    private fun formatSize(bytes: Int): String {
        return if (bytes >= 1024 * 1024) {
            String.format(Locale.US, "%.2f MB", bytes / 1048576.0)
        } else {
            String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
