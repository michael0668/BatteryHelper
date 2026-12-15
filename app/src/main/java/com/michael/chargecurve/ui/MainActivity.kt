package com.michael.chargecurve.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.lifecycleScope
import com.michael.chargecurve.R
import com.michael.chargecurve.battery.BatteryReader
import com.michael.chargecurve.databinding.ActivityMainBinding
import com.michael.chargecurve.service.ChargeMonitorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_charge, R.id.nav_discharge, R.id.nav_chart, R.id.nav_history, R.id.nav_health -> {
                    showTab(item.itemId)
                    true
                }
                else -> false
            }
        }

        // 顶部固定标题栏右侧三点菜单 → 设置界面
        binding.topBar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_settings -> {
                    openSettings()
                    true
                }
                else -> false
            }
        }

        // 始终显示第一个标签（无论是否从保存状态恢复），避免重启后多 Fragment 叠加
        showTab(R.id.nav_charge)
        binding.bottomNav.selectedItemId = R.id.nav_charge

        requestNotificationPermission()
        checkRoot()
        // 自动启动采集服务，无需手动点击
        ChargeMonitorService.start(this)
    }

    private fun createTabFragment(itemId: Int): Fragment = when (itemId) {
        R.id.nav_charge -> LiveFragment.newInstance(true)
        R.id.nav_discharge -> LiveFragment.newInstance(false)
        R.id.nav_chart -> ChartFragment()
        R.id.nav_history -> HistoryFragment()
        R.id.nav_health -> HealthFragment()
        else -> throw IllegalArgumentException("未知标签: $itemId")
    }

    /** 打开设置界面（作为二级页面叠加在当前标签页上，返回键或切换底部标签时退出） */
    private fun openSettings() {
        if (supportFragmentManager.findFragmentByTag("settings") != null) return
        val current = supportFragmentManager.fragments.firstOrNull { !it.isHidden } ?: return
        // 带 addToBackStack 的事务只能用 commit()（commitNow 与 back stack 互斥）
        supportFragmentManager.beginTransaction()
            .hide(current)
            .add(R.id.fragmentContainer, SettingsFragment(), "settings")
            .addToBackStack("settings")
            .commit()
    }

    /** 用 tag 管理标签页，show 目标、hide 其余（含重启恢复的旧 Fragment），保留状态且不叠加 */
    private fun showTab(itemId: Int) {
        // 切换标签时退出设置页/详情页等二级页面
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        }
        val tag = "tab_$itemId"
        val fragment = supportFragmentManager.findFragmentByTag(tag) ?: createTabFragment(itemId)
        val transaction = supportFragmentManager.beginTransaction()
        supportFragmentManager.fragments.forEach { frag ->
            if (frag !== fragment) transaction.hide(frag)
        }
        if (fragment.isAdded) {
            transaction.show(fragment)
        } else {
            transaction.add(R.id.fragmentContainer, fragment, tag)
        }
        // 同步执行，避免 showTab 被连续触发时异步 commit 竞态导致重复 add
        transaction.commitNow()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
    }

    private fun checkRoot() {
        lifecycleScope.launch(Dispatchers.IO) {
            val hasRoot = BatteryReader.hasRoot()
            withContext(Dispatchers.Main) {
                if (!hasRoot) {
                    Toast.makeText(this@MainActivity, "未检测到 root 权限，将使用系统 BatteryManager 读取电池数据", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
