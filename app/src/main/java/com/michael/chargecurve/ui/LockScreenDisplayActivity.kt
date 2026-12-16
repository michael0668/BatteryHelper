package com.michael.chargecurve.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.michael.chargecurve.battery.BatteryReading
import com.michael.chargecurve.data.SettingsPrefs
import com.michael.chargecurve.databinding.ActivityLockScreenBinding
import com.michael.chargecurve.service.ChargeMonitorService
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 锁屏显示界面：透明 Activity 覆盖在锁屏上，仅在屏幕一小块区域以低亮度显示数据。
 * 防烧屏策略：低亮度覆盖、灰暗文字、区域每 60 秒小幅移动位置。
 */
class LockScreenDisplayActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_WAKE = "wake"
        private const val EXTRA_PREVIEW = "preview"
        private const val BURN_IN_SHIFT_INTERVAL_MS = 60_000L
        private const val MIN_BRIGHTNESS = 0.1f
        private const val MAX_BRIGHTNESS = 0.5f
        private const val MIN_DIM_BRIGHTNESS = 0.02f
        private const val DIM_FACTOR = 0.3f
        private val SHIFT_OFFSETS_DP = listOf(
            -8 to -8, 8 to -8, -8 to 8, 8 to 8, 0 to 0, -6 to 6, 6 to -6
        )

        /** 当前是否有锁屏显示界面在显示 */
        @Volatile
        var isShowing = false

        /** 用户主动按电源键熄灭屏幕后抑制本次重新唤醒，避免无法灭屏 */
        @Volatile
        var suppressScreenOff = false

        fun start(context: Context, wake: Boolean, preview: Boolean = false) {
            val intent = Intent(context, LockScreenDisplayActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
                putExtra(EXTRA_WAKE, wake)
                putExtra(EXTRA_PREVIEW, preview)
            }
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
            }
        }
    }

    private lateinit var binding: ActivityLockScreenBinding
    private val powerManager by lazy { getSystemService(PowerManager::class.java) }
    private val rows = linkedMapOf<String, TextView>()
    private var renderedKeys: List<String> = emptyList()
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("M月d日 EEE", Locale.getDefault())
    private var preview = false
    private var shiftIndex = 0
    private var shiftHandler: Handler? = null
    private var shiftRunnable: Runnable? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var dimRunnable: Runnable? = null
    private var baseBrightness = 0.25f
    private var prefsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var receiverRegistered = false

    private val userPresentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_USER_PRESENT) finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preview = intent.getBooleanExtra(EXTRA_PREVIEW, false)
        val wake = intent.getBooleanExtra(EXTRA_WAKE, false)
        applyLockScreenFlags(wake)

        if (!preview && SettingsPrefs.getLockDisplayTrigger(this) == SettingsPrefs.LOCK_DISPLAY_TRIGGER_OFF) {
            finish()
            return
        }
        binding = ActivityLockScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupFullScreen()
        setupDoubleTapExit()

        isShowing = true
        baseBrightness = readBaseBrightness()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finish()
            }
        })

        binding.lockPanel.post { startBurnInShift() }

        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            if (!shouldStayVisible()) {
                finish()
                return@OnSharedPreferenceChangeListener
            }
            render()
            scheduleDim()
        }
        prefsListener = listener
        getSharedPreferences(SettingsPrefs.PREFS_NAME, Context.MODE_PRIVATE)
            .registerOnSharedPreferenceChangeListener(listener)

        ContextCompat.registerReceiver(
            this,
            userPresentReceiver,
            IntentFilter(Intent.ACTION_USER_PRESENT),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true

        observeData()
    }

    private fun applyLockScreenFlags(wake: Boolean) {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(wake)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            if (wake) {
                @Suppress("DEPRECATION")
                window.addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
            }
        }
        if (wake) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    /** 全屏沉浸显示：隐藏状态栏/导航栏，纯黑背景只让内容像素发光 */
    private fun setupFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        hideSystemBars()
    }

    private fun hideSystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    /** 双击退出 AOD，避免携带时误触单次点击 */
    private fun setupDoubleTapExit() {
        var lastTapTime = 0L
        binding.lockRoot.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                val now = event.eventTime
                if (lastTapTime > 0L && now - lastTapTime <= 450L) {
                    finish()
                    return@setOnTouchListener true
                }
                lastTapTime = now
            }
            true
        }
    }

    /** 参考 Battery Guru：读取系统亮度并限制在 10%–50% */
    private fun readBaseBrightness(): Float {
        val raw = try {
            AndroidSettings.System.getInt(contentResolver, AndroidSettings.System.SCREEN_BRIGHTNESS)
        } catch (_: Exception) {
            128
        }
        return (raw / 255f).coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)
    }

    private fun applyBrightness(brightness: Float) {
        window.attributes = window.attributes.apply { screenBrightness = brightness }
    }

    /** 按设置在一段时间后进一步降低窗口亮度 */
    private fun scheduleDim() {
        dimRunnable?.let { mainHandler.removeCallbacks(it) }
        dimRunnable = null
        val delay = SettingsPrefs.getLockDisplayDimAfter(this)
        if (delay <= 0L) return
        val runnable = Runnable {
            val dim = (baseBrightness * DIM_FACTOR).coerceIn(MIN_DIM_BRIGHTNESS, MAX_BRIGHTNESS)
            applyBrightness(dim)
        }
        dimRunnable = runnable
        mainHandler.postDelayed(runnable, delay)
    }

    private fun observeData() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { ChargeMonitorService.chargeReading.collect { render() } }
                launch { ChargeMonitorService.dischargeReading.collect { render() } }
                launch { ChargeMonitorService.isCharging.collect { render() } }
                launch { ChargeMonitorService.isPlugged.collect { render() } }
                launch { ChargeMonitorService.chargeStats.collect { render() } }
                launch { ChargeMonitorService.dischargeStats.collect { render() } }
                launch {
                    while (isActive) {
                        render()
                        delay(1000)
                    }
                }
            }
        }
    }

    private fun currentReading(): BatteryReading? {
        val charging = ChargeMonitorService.isCharging.value
        val c = ChargeMonitorService.chargeReading.value
        val d = ChargeMonitorService.dischargeReading.value
        return if (charging) c ?: d else d ?: c
    }

    /** 配置或供电状态变化后，锁屏显示是否仍应保持 */
    private fun shouldStayVisible(): Boolean {
        if (preview) return true
        val trigger = SettingsPrefs.getLockDisplayTrigger(this)
        if (trigger == SettingsPrefs.LOCK_DISPLAY_TRIGGER_OFF) return false
        if (SettingsPrefs.getLockDisplayItems(this).isEmpty()) return false
        if (trigger == SettingsPrefs.LOCK_DISPLAY_TRIGGER_CHARGING &&
            !ChargeMonitorService.isCharging.value &&
            !ChargeMonitorService.isPlugged.value
        ) {
            return false
        }
        return true
    }

    private fun render() {
        if (!::binding.isInitialized) return
        if (!shouldStayVisible()) {
            finish()
            return
        }
        val selected = SettingsPrefs.getLockDisplayItems(this)
        val keys = SettingsPrefs.LOCK_DISPLAY_ITEMS.keys.filter { it in selected }
        if (keys != renderedKeys) rebuildRows(keys)
        val reading = currentReading()
        val charging = ChargeMonitorService.isCharging.value
        val plugged = ChargeMonitorService.isPlugged.value
        val now = System.currentTimeMillis()
        for (key in keys) {
            rows[key]?.text = textFor(key, reading, charging, plugged, now)
        }
        binding.lockPanel.visibility = if (keys.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun rebuildRows(keys: List<String>) {
        binding.lockPanel.removeAllViews()
        rows.clear()
        renderedKeys = keys
        val density = resources.displayMetrics.density
        for (key in keys) {
            val tv = TextView(this)
            tv.gravity = Gravity.CENTER_HORIZONTAL
            tv.includeFontPadding = false
            val sizeSp = when (key) {
                SettingsPrefs.LOCK_DISPLAY_ITEM_TIME -> 64f
                SettingsPrefs.LOCK_DISPLAY_ITEM_DATE -> 16f
                else -> 17f
            }
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            tv.setTextColor(
                when (key) {
                    SettingsPrefs.LOCK_DISPLAY_ITEM_TIME -> Color.rgb(230, 230, 230)
                    SettingsPrefs.LOCK_DISPLAY_ITEM_DATE -> Color.rgb(158, 158, 158)
                    else -> Color.rgb(184, 184, 184)
                }
            )
            if (key == SettingsPrefs.LOCK_DISPLAY_ITEM_TIME) {
                tv.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            val previous = rows.keys.lastOrNull()
            lp.topMargin = when {
                previous == null -> 0
                key == SettingsPrefs.LOCK_DISPLAY_ITEM_DATE -> (4 * density).toInt()
                previous == SettingsPrefs.LOCK_DISPLAY_ITEM_DATE -> (12 * density).toInt()
                else -> (6 * density).toInt()
            }
            tv.layoutParams = lp
            binding.lockPanel.addView(tv)
            rows[key] = tv
        }
    }

    private fun textFor(
        key: String,
        r: BatteryReading?,
        charging: Boolean,
        plugged: Boolean,
        now: Long
    ): String = when (key) {
        SettingsPrefs.LOCK_DISPLAY_ITEM_TIME -> timeFormat.format(Date(now))
        SettingsPrefs.LOCK_DISPLAY_ITEM_DATE -> dateFormat.format(Date(now))
        SettingsPrefs.LOCK_DISPLAY_ITEM_STATUS -> when {
            charging -> "充电中"
            plugged -> "已插电 · 未充电"
            else -> "放电中"
        }
        SettingsPrefs.LOCK_DISPLAY_ITEM_BATTERY -> r?.let {
            String.format(Locale.US, "电量 %d%%", it.capacity)
        } ?: "电量 --"
        SettingsPrefs.LOCK_DISPLAY_ITEM_POWER -> r?.let {
            String.format(Locale.US, "功率 %.1f W", it.powerMw / 1000f)
        } ?: "功率 --"
        SettingsPrefs.LOCK_DISPLAY_ITEM_CURRENT -> r?.let {
            String.format(Locale.US, "电流 %d mA", it.currentMa)
        } ?: "电流 --"
        SettingsPrefs.LOCK_DISPLAY_ITEM_VOLTAGE -> r?.let {
            String.format(Locale.US, "电压 %d mV", it.voltageMv)
        } ?: "电压 --"
        SettingsPrefs.LOCK_DISPLAY_ITEM_TEMP -> r?.let {
            String.format(Locale.US, "温度 %.1f ℃", it.tempC)
        } ?: "温度 --"
        SettingsPrefs.LOCK_DISPLAY_ITEM_HEALTH -> healthText(r)
        SettingsPrefs.LOCK_DISPLAY_ITEM_CAPACITY -> if (r != null && r.chargeFullMah > 0) {
            String.format(Locale.US, "估计容量 %,d mAh", r.chargeFullMah)
        } else "估计容量 --"
        SettingsPrefs.LOCK_DISPLAY_ITEM_SESSION -> sessionText(charging, plugged)
        else -> ""
    }

    private fun healthText(r: BatteryReading?): String {
        if (r == null || r.chargeFullMah <= 0) return "健康度 --"
        val override = SettingsPrefs.getDesignCapacityOverride(this)
        val design = if (override > 0) override else r.chargeFullDesignMah
        if (design <= 0) return "健康度 --"
        return String.format(Locale.US, "健康度 %.1f%%", r.chargeFullMah * 100f / design)
    }

    private fun sessionText(charging: Boolean, plugged: Boolean): String {
        return if (charging || plugged) {
            val s = ChargeMonitorService.chargeStats.value
            val mah = s.screenOnMah + s.screenOffMah
            val label = if (charging) "本次充入" else "上次充入"
            if (mah > 0f) String.format(Locale.US, "%s %.0f mAh", label, mah) else "$label --"
        } else {
            val s = ChargeMonitorService.dischargeStats.value
            val mah = s.screenOnMah + s.screenOffMah
            if (mah > 0f) String.format(Locale.US, "本次放出 %.0f mAh", mah) else "本次放出 --"
        }
    }

    /** 每 60 秒微移区域位置，避免固定像素长期点亮造成烧屏 */
    private fun startBurnInShift() {
        if (shiftRunnable != null) return
        val handler = Handler(mainLooper)
        val runnable = object : Runnable {
            override fun run() {
                val density = resources.displayMetrics.density
                val (dx, dy) = SHIFT_OFFSETS_DP[shiftIndex++ % SHIFT_OFFSETS_DP.size]
                binding.lockPanel.animate()
                    .translationX(dx * density)
                    .translationY(dy * density)
                    .setDuration(1200)
                    .start()
                handler.postDelayed(this, BURN_IN_SHIFT_INTERVAL_MS)
            }
        }
        shiftHandler = handler
        shiftRunnable = runnable
        handler.postDelayed(runnable, BURN_IN_SHIFT_INTERVAL_MS)
    }

    override fun onResume() {
        super.onResume()
        if (!::binding.isInitialized) return
        if (!shouldStayVisible()) {
            finish()
            return
        }
        hideSystemBars()
        applyBrightness(baseBrightness)
        scheduleDim()
        render()
    }

    override fun onPause() {
        super.onPause()
        dimRunnable?.let { mainHandler.removeCallbacks(it) }
        dimRunnable = null
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::binding.isInitialized) hideSystemBars()
    }

    override fun onStop() {
        super.onStop()
        if (!preview && !isChangingConfigurations && !powerManager.isInteractive) {
            suppressScreenOff = true
            finish()
        }
    }

    override fun onDestroy() {
        isShowing = false
        shiftHandler?.removeCallbacksAndMessages(null)
        shiftHandler = null
        shiftRunnable = null
        dimRunnable?.let { mainHandler.removeCallbacks(it) }
        dimRunnable = null
        prefsListener?.let {
            getSharedPreferences(SettingsPrefs.PREFS_NAME, Context.MODE_PRIVATE)
                .unregisterOnSharedPreferenceChangeListener(it)
        }
        prefsListener = null
        if (receiverRegistered) {
            try {
                unregisterReceiver(userPresentReceiver)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
        super.onDestroy()
    }
}
