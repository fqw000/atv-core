package com.corvofeng.fakeatv

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvForkBadge: TextView
    private lateinit var tvIp: TextView
    private lateinit var tvPin: TextView
    private lateinit var tvAccessibility: TextView
    private lateinit var tvMenuBinding: TextView
    private lateinit var tvInjectionMode: TextView
    private lateinit var tvDriverStatus: TextView
    private lateinit var tvEffective: TextView
    private lateinit var tvLog: TextView
    private lateinit var tvLogCount: TextView
    private lateinit var tvLogHint: TextView
    private lateinit var logBox: FrameLayout
    private lateinit var logScroll: ScrollView
    private lateinit var logSelBar: View

    private lateinit var chHardware: LinearLayout
    private lateinit var chHardwareState: TextView
    private lateinit var chHttp: LinearLayout
    private lateinit var chHttpState: TextView
    private lateinit var chA11y: LinearLayout
    private lateinit var chA11yState: TextView
    private lateinit var chAdb: LinearLayout
    private lateinit var chAdbState: TextView

    private lateinit var btnToggle: View
    private lateinit var btnAccessibility: View
    private lateinit var btnInjectionMode: View
    private lateinit var btnMenuBinding: View
    private lateinit var lblToggle: TextView
    private lateinit var lblAccessibility: TextView
    private lateinit var lblInjectionMode: TextView
    private lateinit var lblMenuBinding: TextView

    private val logEntries = mutableListOf<String>()
    private var logSel = 0
    private var logFocused = false

    // --- B fix: in-activity config sheet (no separate dialog window) -----------
    // Root cause: an AlertDialog creates a second window that steals focus on
    // MiTV4A; keys injected by TVRemoteIME (deviceId=-1) are then delivered to
    // the no-longer-focused main window and dropped by ViewRootImpl ("no window
    // focus"). Rendering the chooser as a view inside this Activity keeps a
    // single focused window, so both injected keys and the IR remote work.
    private var configSheet: FrameLayout? = null
    private var configRows = mutableListOf<TextView>()
    private var configItems: List<String> = emptyList()
    private var configSelected = 0
    private var configOnSelect: ((Int) -> Unit)? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val type = intent?.getStringExtra(AtvService.EXTRA_EVENT_TYPE) ?: return
            val detail = intent.getStringExtra(AtvService.EXTRA_EVENT_DETAIL) ?: ""
            appendLog("[$type] $detail")
            updateUi()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        KeyDispatcher.init(this)

        tvStatus = findViewById(R.id.tvStatus)
        tvForkBadge = findViewById(R.id.tvForkBadge)
        tvForkBadge.text = "15.21@wangqifei.eu.org"
        tvIp = findViewById(R.id.tvIp)
        tvPin = findViewById(R.id.tvPin)
        tvAccessibility = findViewById(R.id.tvAccessibility)
        tvMenuBinding = findViewById(R.id.tvMenuBinding)
        tvInjectionMode = findViewById(R.id.tvInjectionMode)
        tvDriverStatus = findViewById(R.id.tvDriverStatus)
        tvEffective = findViewById(R.id.tvEffective)
        tvLog = findViewById(R.id.tvLog)
        tvLogCount = findViewById(R.id.tvLogCount)
        tvLogHint = findViewById(R.id.tvLogHint)
        logBox = findViewById(R.id.logBox)
        logScroll = findViewById(R.id.logScroll)
        logSelBar = findViewById(R.id.logSelBar)

        chHardware = findViewById(R.id.chHardware)
        chHardwareState = findViewById(R.id.chHardwareState)
        chHttp = findViewById(R.id.chHttp)
        chHttpState = findViewById(R.id.chHttpState)
        chA11y = findViewById(R.id.chA11y)
        chA11yState = findViewById(R.id.chA11yState)
        chAdb = findViewById(R.id.chAdb)
        chAdbState = findViewById(R.id.chAdbState)

        btnToggle = findViewById(R.id.btnToggle)
        btnAccessibility = findViewById(R.id.btnAccessibility)
        btnInjectionMode = findViewById(R.id.btnInjectionMode)
        btnMenuBinding = findViewById(R.id.btnMenuBinding)
        lblToggle = findViewById(R.id.lblToggle)
        lblAccessibility = findViewById(R.id.lblAccessibility)
        lblInjectionMode = findViewById(R.id.lblInjectionMode)
        lblMenuBinding = findViewById(R.id.lblMenuBinding)

        // Icon button focus -> show bottom label, hide others
        val iconButtons = listOf(
            Triple(btnToggle, lblToggle, "停止服务"),
            Triple(btnAccessibility, lblAccessibility, "无障碍设置"),
            Triple(btnInjectionMode, lblInjectionMode, "切换注入模式"),
            Triple(btnMenuBinding, lblMenuBinding, "设置 Menu 键")
        )
        val labels = iconButtons.map { it.second }
        iconButtons.forEach { (btn, lbl, _) ->
            btn.setOnFocusChangeListener { _, hasFocus ->
                labels.forEach { it.visibility = View.GONE }
                if (hasFocus) lbl.visibility = View.VISIBLE
            }
            btn.setOnClickListener { it.requestFocus() }
        }

        btnMenuBinding.setOnClickListener {
            showMenuBindingSheet()
        }
        btnInjectionMode.setOnClickListener {
            showInjectionModeSheet()
        }
        btnToggle.setOnClickListener {
            if (AtvService.isRunningInApp(this)) {
                val intent = Intent(this, AtvService::class.java).apply {
                    action = AtvService.ACTION_STOP
                }
                startService(intent)
            } else {
                startAtvService()
            }
            btnToggle.postDelayed({ updateUi() }, 500)
        }
        btnAccessibility.setOnClickListener {
            if (RemoteController.isHardwareAvailable) {
                Toast.makeText(this, "Hardware remote driver (/dev/input/event0) is active!\nNo accessibility service needed.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (AtvAccessibilityService.isServiceRunning) {
                Toast.makeText(this, "Accessibility Service is already enabled", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            try {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                AlertDialog.Builder(this)
                    .setTitle("Accessibility Settings")
                    .setMessage(
                        "This device does not have a system Accessibility Settings page.\n\n" +
                        "Enable via ADB:\n\n" +
                        "adb shell settings put secure enabled_accessibility_services com.corvofeng.fakeatv/.AtvAccessibilityService\n" +
                        "adb shell settings put secure accessibility_enabled 1"
                    )
                    .setPositiveButton("OK", null)
                    .show()
            }
        }

        logBox.setOnFocusChangeListener { _, hasFocus ->
            logFocused = hasFocus
            tvLogHint.setTextColor(if (hasFocus) 0xFF48752C.toInt() else 0xFF8B9786.toInt())
            refreshLogSelection()
        }
        logBox.setOnClickListener { logBox.requestFocus() }

        // Auto-start service on app launch (cross-process query after :atv split)
        if (!AtvService.isRunningInApp(this)) {
            startAtvService()
        }
        btnToggle.post { btnToggle.requestFocus() }
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(AtvService.BROADCAST_EVENT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
        updateUi()
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(receiver)
    }

    override fun onDestroy() {
        dismissConfigSheet()
        super.onDestroy()
    }

    /**
     * Single-window key handling: config chooser first, then log focus navigation.
     * Consumes navigation keys while the sheet is open so they never leak to
     * the underlying buttons; both injected keys and the IR remote arrive here.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (configSheet != null) {
            val down = event.action == KeyEvent.ACTION_DOWN
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> { if (down) moveConfigSelection(-1); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) moveConfigSelection(1); return true }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> return true
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (down) commitConfigSelection()
                    return true
                }
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU -> {
                    if (down) dismissConfigSheet()
                    return true
                }
                else -> return true // swallow while the chooser is open
            }
        }
        val down = event.action == KeyEvent.ACTION_DOWN
        if (logFocused) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> { if (down) moveLogSelection(-1); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) moveLogSelection(1); return true }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_BACK -> {
                    if (down) btnMenuBinding.requestFocus()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> return true
            }
        } else if (down && event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            // D-pad down from the last row of icon buttons enters the log area
            if (btnInjectionMode.hasFocus() || btnMenuBinding.hasFocus()) {
                logBox.requestFocus()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun moveLogSelection(delta: Int) {
        if (logEntries.isEmpty()) return
        logSel = (logSel + delta).coerceIn(0, logEntries.size - 1)
        refreshLogSelection()
    }

    private fun refreshLogSelection() {
        if (logEntries.isEmpty()) {
            logSelBar.visibility = View.GONE
            return
        }
        logSel = logSel.coerceIn(0, logEntries.size - 1)
        val lineHeight = tvLog.lineHeight.toFloat()
        if (lineHeight <= 0f) {
            logSelBar.visibility = View.GONE
            return
        }
        logSelBar.visibility = if (logFocused) View.VISIBLE else View.GONE
        val top = (logSel * lineHeight).toInt()
        logSelBar.y = maxOf(0f, top - logScroll.scrollY.toFloat())
        val vTop = logScroll.scrollY
        val vBot = vTop + logScroll.height
        if (top < vTop) logScroll.scrollTo(0, top)
        else if (top + lineHeight.toInt() > vBot) logScroll.scrollTo(0, top + lineHeight.toInt() - logScroll.height)
    }

    private fun moveConfigSelection(delta: Int) {
        if (configItems.isEmpty()) return
        configSelected = (configSelected + delta).coerceIn(0, configItems.size - 1)
        refreshConfigHighlight()
    }

    private fun refreshConfigHighlight() {
        configRows.forEachIndexed { i, tv ->
            val selected = i == configSelected
            tv.text = (if (selected) "▶ " else "    ") + configItems[i]
            tv.setTextColor(if (selected) 0xFF3A6322.toInt() else 0xFF5A6754.toInt())
            tv.isSelected = selected
        }
    }

    private fun commitConfigSelection() {
        val cb = configOnSelect ?: return
        val idx = configSelected
        dismissConfigSheet()
        cb(idx)
    }

    private fun dismissConfigSheet() {
        configSheet?.let { (it.parent as? ViewGroup)?.removeView(it) }
        configSheet = null
        configRows.clear()
        configOnSelect = null
    }

    private fun showConfigSheet(
        title: String,
        sub: String,
        items: Array<String>,
        currentIndex: Int,
        onSelect: (Int) -> Unit
    ) {
        dismissConfigSheet()
        configItems = items.toList()
        configSelected = currentIndex.coerceIn(0, items.size - 1)
        configOnSelect = onSelect

        val ctx = this
        val sheet = FrameLayout(ctx).apply {
            setBackgroundColor(0x6B1F2A1A.toInt())
            isClickable = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { dismissConfigSheet() }
        }
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_sheet)
            setPadding(40, 36, 40, 30)
            minimumWidth = 760
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply { setMargins(80, 80, 80, 80) }
            setOnClickListener { } // consume, do not dismiss when tapping the card
        }
        val titleView = TextView(ctx).apply {
            text = title
            textSize = 15f
            setTextColor(0xFF1F2A1A.toInt())
            setPadding(0, 0, 0, 3)
        }
        card.addView(titleView)
        val subView = TextView(ctx).apply {
            text = sub
            textSize = 9f
            setTextColor(0xFF8B9786.toInt())
            setPadding(0, 0, 0, 16)
        }
        card.addView(subView)

        configRows.clear()
        items.forEachIndexed { i, label ->
            val row = TextView(ctx).apply {
                textSize = 10.5f
                setPadding(20, 12, 20, 12)
                setBackgroundResource(R.drawable.bg_opt)
                setOnClickListener { configSelected = i; commitConfigSelection() }
            }
            configRows.add(row)
            card.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 4 })
        }

        val hint = TextView(ctx).apply {
            text = "↑↓ 选择   •   OK 应用   •   返回 取消"
            textSize = 8.5f
            setTextColor(0xFF8B9786.toInt())
            setPadding(0, 18, 0, 0)
        }
        card.addView(hint)

        sheet.addView(card)
        addContentView(sheet, sheet.layoutParams)
        configSheet = sheet
        refreshConfigHighlight()
    }

    private fun startAtvService() {
        val deviceName = DeviceInfo.getDeviceName(this)
        val intent = Intent(this, AtvService::class.java).apply {
            action = AtvService.ACTION_START
            putExtra(AtvService.EXTRA_NAME, deviceName)
            putExtra(AtvService.EXTRA_PIN, 1111)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun setChannelState(card: LinearLayout, state: TextView, level: Int, text: String) {
        when (level) {
            2 -> { // ok / ready
                card.setBackgroundResource(R.drawable.bg_ch_ok)
                state.setTextColor(0xFF3A6322.toInt())
            }
            1 -> { // warn / untested
                card.setBackgroundResource(R.drawable.bg_ch_warn)
                state.setTextColor(0xFFB87500.toInt())
            }
            else -> { // off
                card.setBackgroundResource(R.drawable.bg_ch_off)
                state.setTextColor(0xFF8B9786.toInt())
            }
        }
        state.text = text
    }

    private fun updateUi() {
        val running = AtvService.isRunningInApp(this)
        val deviceName = DeviceInfo.getDeviceName(this)
        val deviceId = DeviceInfo.getDeviceId(this)
        tvStatus.text = if (running) "服务运行中" else "服务已停止"

        tvIp.text = "IP ${getWifiIpAddress()}"
        tvDriverStatus.text = "ID $deviceId"
        tvPin.text = "1111"

        val currentBinding = DeviceInfo.getMenuButtonBinding(this)
        tvMenuBinding.text = getMenuBindingDisplayName(currentBinding)

        val mode = KeyDispatcher.currentMode
        tvInjectionMode.text = when (mode) {
            InjectionMode.AUTO -> "自动自适应"
            InjectionMode.HTTP -> "仅 HTTP"
            InjectionMode.ADB -> "仅 ADB"
            InjectionMode.EVENT -> "仅硬件事件"
            InjectionMode.A11Y -> "仅无障碍"
        }

        val hwOk = RemoteController.isHardwareAvailable
        val httpOk = HttpKeyDriver.lastOk.get()
        val accessOk = AtvAccessibilityService.isServiceRunning
        val adbOk = LocalAdbDriver.isConnected.get()
        val lastUsed = KeyDispatcher.lastUsedEngine

        setChannelState(chHardware, chHardwareState, if (hwOk) 2 else 0, if (hwOk) "就绪" else "不可用")
        setChannelState(chHttp, chHttpState, if (httpOk) 2 else 1, if (httpOk) "已连" else "未测试")
        setChannelState(chA11y, chA11yState, if (accessOk) 2 else 0, if (accessOk) "就绪" else "关闭")
        setChannelState(chAdb, chAdbState, if (adbOk) 2 else 0, if (adbOk) "已连" else "断开")

        tvEffective.text = if (lastUsed == "未执行") "等待首个按键" else lastUsed
        tvAccessibility.text = if (accessOk) "无障碍已就绪" else "等待连接"
        refreshLogSelection()
    }

    private fun showInjectionModeSheet() {
        val modes = InjectionMode.values()
        val options = modes.map { it.displayName }.toTypedArray()
        val current = KeyDispatcher.currentMode
        val currentIndex = modes.indexOf(current).let { if (it >= 0) it else 0 }

        showConfigSheet("选择按键注入模式", "按优先级自动选择可用的按键通道", options, currentIndex) { which ->
            val selected = modes[which]
            KeyDispatcher.setMode(this, selected)
            // Sync the mode into the :atv service process (A2: separate process).
            val intent = Intent(this, AtvService::class.java).apply {
                action = AtvService.ACTION_SET_INJECTION_MODE
                putExtra(AtvService.EXTRA_MODE, selected.key)
            }
            startService(intent)
            appendLog("[Config] 按键注入模式: ${selected.displayName}")
            updateUi()
            Toast.makeText(this, "已切换: ${selected.displayName}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showMenuBindingSheet() {
        val options = arrayOf(
            "无 (默认: 保持原始按键功能)",
            "播放/暂停 键 (play_pause)",
            "电视/Home 图标 键 (home)",
            "返回 键 (menu)",
            "静音 键 (mute, 左上)",
            "电源 键 (power, 右上)",
            "CH 频道+ 键 (channel_up, 右下)",
            "CH 频道- 键 (channel_down, 右下)"
        )
        val values = arrayOf(
            "none", "play_pause", "home", "menu",
            "mute", "power", "channel_up", "channel_down"
        )
        val current = DeviceInfo.getMenuButtonBinding(this)
        val currentIndex = values.indexOf(current).let { if (it >= 0) it else 0 }

        showConfigSheet("绑定遥控器按键为 Android Menu 键", "仅转译显式按键，不改变其他按键功能", options, currentIndex) { which ->
            val selected = values[which]
            DeviceInfo.setMenuButtonBinding(this, selected)
            RemoteController.menuBindingButton = selected
            AtvAccessibilityService.instance?.menuBindingButton = selected

            // Notify running AtvService (cross-process via startService)
            val intent = Intent(this, AtvService::class.java).apply {
                action = AtvService.ACTION_SET_MENU_BINDING
                putExtra(AtvService.EXTRA_BUTTON, selected)
            }
            startService(intent)

            appendLog("[Config] Menu 键绑定: ${options[which]}")
            updateUi()
            Toast.makeText(this, "已设置: ${options[which]}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun getMenuBindingDisplayName(binding: String): String {
        return when (binding.lowercase()) {
            "play_pause" -> "播放/暂停 (play_pause)"
            "home" -> "电视/Home (home)"
            "menu" -> "返回 (menu)"
            "mute" -> "静音 (mute)"
            "power" -> "电源 (power)"
            "channel_up" -> "CH+ (channel_up)"
            "channel_down" -> "CH- (channel_down)"
            "none", "" -> "无 (默认)"
            else -> binding
        }
    }

    private fun appendLog(line: String) {
        logEntries.add(0, line)
        if (logEntries.size > 15) {
            logEntries.removeLast()
        }
        logSel = 0
        tvLog.text = logEntries.joinToString("\n")
        tvLogCount.text = "最近 ${logEntries.size} 条事件"
        refreshLogSelection()
    }

    private fun getWifiIpAddress(): String {
        return DeviceInfo.getLocalIpAddress(this) ?: "Unknown"
    }
}
