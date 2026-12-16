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
import com.michael.chargecurve.R
import com.michael.chargecurve.data.SettingsPrefs
import com.michael.chargecurve.databinding.FragmentSettingsBinding

/** 设置页：采样频率配置 */
class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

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

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
