package com.corvofeng.fakeatv

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvIp: TextView
    private lateinit var tvPin: TextView
    private lateinit var tvMenuBinding: TextView
    private lateinit var tvInjectionMode: TextView
    private lateinit var tvDriverStatus: TextView
    private lateinit var tvEffective: TextView
    private lateinit var tvLog: TextView
    private lateinit var tvLogCount: TextView
    private lateinit var tvHttpNotice: View
    private lateinit var logBox: FrameLayout
    private lateinit var logScroll: ScrollView
    private lateinit var logSelBar: View

    private lateinit var chHardware: LinearLayout
    private lateinit var chHardwareState: TextView
    private lateinit var chHttp: LinearLayout
    private lateinit var chHttpState: TextView
    private lateinit var icHttp: ImageView
    private lateinit var chA11y: LinearLayout
    private lateinit var chA11yState: TextView
    private lateinit var icA11y: ImageView
    private lateinit var chAdb: LinearLayout
    private lateinit var chAdbState: TextView
    private lateinit var icAdb: ImageView

    private lateinit var btnToggle: View
    private lateinit var btnAccessibility: View
    private lateinit var btnInjectionMode: View
    private lateinit var btnMenuBinding: View
    private lateinit var btnHelp: View
    private lateinit var lblToggle: TextView
    private lateinit var lblAccessibility: TextView
    private lateinit var lblInjectionMode: TextView
    private lateinit var lblMenuBinding: TextView
    private lateinit var lblHelp: TextView

    private val LOG_MAX_LINES = 200
    private val LOG_PREVIEW_LINES = 8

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
    private var infoSheet = false
    private var infoScroll: ScrollView? = null

    // Active HTTP/IME probe: keeps the channel card truthful before the first key.
    private val probeHandler = Handler(Looper.getMainLooper())
    private var probing = false
    private val probeRunnable = object : Runnable {
        override fun run() {
            if (!probing) {
                probing = true
                Thread {
                    HttpKeyDriver.probe()
                    // Throttled ADB reconnect probe (5s inside LocalAdbDriver) so
                    // the channel card detects ADB enabled after boot.
                    LocalAdbDriver.isConnectedOrRetry()
                    runOnUiThread {
                        probing = false
                        updateUi()
                    }
                }.start()
            }
            probeHandler.postDelayed(this, 2500L)
        }
    }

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
        HttpKeyDriver.probe()

        tvStatus = findViewById(R.id.tvStatus)
        tvIp = findViewById(R.id.tvIp)
        tvPin = findViewById(R.id.tvPin)
        tvHttpNotice = findViewById(R.id.tvHttpNotice)
        tvMenuBinding = findViewById(R.id.tvMenuBinding)
        tvInjectionMode = findViewById(R.id.tvInjectionMode)
        tvDriverStatus = findViewById(R.id.tvDriverStatus)
        tvEffective = findViewById(R.id.tvEffective)
        tvLog = findViewById(R.id.tvLog)
        tvLogCount = findViewById(R.id.tvLogCount)
        logBox = findViewById(R.id.logBox)
        logScroll = findViewById(R.id.logScroll)
        logSelBar = findViewById(R.id.logSelBar)

        chHardware = findViewById(R.id.chHardware)
        chHardwareState = findViewById(R.id.chHardwareState)
        chHttp = findViewById(R.id.chHttp)
        chHttpState = findViewById(R.id.chHttpState)
        icHttp = findViewById(R.id.icHttp)
        chA11y = findViewById(R.id.chA11y)
        chA11yState = findViewById(R.id.chA11yState)
        icA11y = findViewById(R.id.icA11y)
        chAdb = findViewById(R.id.chAdb)
        chAdbState = findViewById(R.id.chAdbState)
        icAdb = findViewById(R.id.icAdb)

        btnToggle = findViewById(R.id.btnToggle)
        btnAccessibility = findViewById(R.id.btnAccessibility)
        btnInjectionMode = findViewById(R.id.btnInjectionMode)
        btnMenuBinding = findViewById(R.id.btnMenuBinding)
        btnHelp = findViewById(R.id.btnHelp)
        lblToggle = findViewById(R.id.lblToggle)
        lblAccessibility = findViewById(R.id.lblAccessibility)
        lblInjectionMode = findViewById(R.id.lblInjectionMode)
        lblMenuBinding = findViewById(R.id.lblMenuBinding)
        lblHelp = findViewById(R.id.lblHelp)

        // Icon button focus -> show bottom label, hide others
        val iconButtons = listOf(
            Triple(btnToggle, lblToggle, "停止服务"),
            Triple(btnAccessibility, lblAccessibility, "无障碍设置"),
            Triple(btnInjectionMode, lblInjectionMode, "切换注入模式"),
            Triple(btnMenuBinding, lblMenuBinding, "设置 Menu 键"),
            Triple(btnHelp, lblHelp, "帮助与关于")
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
            btnMenuBinding.requestFocus()
            showMenuBindingSheet()
        }
        btnInjectionMode.setOnClickListener {
            btnInjectionMode.requestFocus()
            showInjectionModeSheet()
        }
        btnHelp.setOnClickListener {
            btnHelp.requestFocus()
            showHelpSheet()
        }
        btnToggle.setOnClickListener {
            btnToggle.requestFocus()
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
            btnAccessibility.requestFocus()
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
        probeHandler.post(probeRunnable)
        updateUi()
    }

    override fun onPause() {
        super.onPause()
        probeHandler.removeCallbacks(probeRunnable)
        unregisterReceiver(receiver)
    }

    override fun onDestroy() {
        dismissConfigSheet()
        super.onDestroy()
    }

    /**
     * Single-window key handling: overlay first, then log focus navigation.
     * Consumes navigation keys while the sheet is open so they never leak to
     * the underlying buttons; both injected keys and the IR remote arrive here.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (configSheet != null) {
            val down = event.action == KeyEvent.ACTION_DOWN
            if (infoSheet) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU,
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (down) dismissConfigSheet()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> { infoScroll?.scrollBy(0, -88); return true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> { infoScroll?.scrollBy(0, 88); return true }
                    else -> return true
                }
            }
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
                    if (down) btnHelp.requestFocus()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (down) showFullLogSheet()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> return true
            }
        } else if (down && event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            // D-pad down from the last row of icon buttons enters the log area
            if (btnInjectionMode.hasFocus() || btnMenuBinding.hasFocus() || btnHelp.hasFocus()) {
                logBox.requestFocus()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun moveLogSelection(delta: Int) {
        if (logEntries.isEmpty()) return
        logSel = (logSel + delta).coerceIn(0, minOf(LOG_PREVIEW_LINES, logEntries.size) - 1)
        refreshLogSelection()
    }

    private fun refreshLogSelection() {
        if (logEntries.isEmpty()) {
            logSelBar.visibility = View.GONE
            return
        }
        logSel = logSel.coerceIn(0, minOf(LOG_PREVIEW_LINES, logEntries.size) - 1)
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
            tv.setTextColor(if (selected) 0xFFD92B1C.toInt() else 0xFF5A6754.toInt())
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
        infoSheet = false
        infoScroll = null
    }

    private fun buildOverlaySheet(): Pair<FrameLayout, LinearLayout> {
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
            setPadding(44, 36, 44, 30)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ).apply { setMargins(80, 80, 80, 80) }
            setOnClickListener { } // consume, do not dismiss when tapping the card
        }
        sheet.addView(card)
        addContentView(sheet, sheet.layoutParams)
        configSheet = sheet
        return sheet to card
    }

    private fun showConfigSheet(
        title: String,
        sub: String,
        items: Array<String>,
        currentIndex: Int,
        onSelect: (Int) -> Unit
    ) {
        dismissConfigSheet()
        infoSheet = false
        configItems = items.toList()
        configSelected = currentIndex.coerceIn(0, items.size - 1)
        configOnSelect = onSelect

        val (_, card) = buildOverlaySheet()
        val titleView = TextView(this).apply {
            text = title
            textSize = 18f
            setTextColor(0xFF1F2A1A.toInt())
            setPadding(0, 0, 0, 4)
        }
        card.addView(titleView)
        val subView = TextView(this).apply {
            text = sub
            textSize = 12f
            setTextColor(0xFF8B9786.toInt())
            setPadding(0, 0, 0, 18)
        }
        card.addView(subView)

        configRows.clear()
        items.forEachIndexed { i, label ->
            val row = TextView(this).apply {
                textSize = 14f
                setPadding(22, 13, 22, 13)
                setBackgroundResource(R.drawable.bg_opt)
                setOnClickListener { configSelected = i; commitConfigSelection() }
            }
            configRows.add(row)
            card.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 5 })
        }

        val hint = TextView(this).apply {
            text = "↑↓ 选择   •   OK 应用   •   返回 取消"
            textSize = 11f
            setTextColor(0xFF8B9786.toInt())
            setPadding(0, 18, 0, 0)
        }
        card.addView(hint)
        refreshConfigHighlight()
    }

    /** Help & About: single-window overlay so injected keys dismiss it reliably. */
    private fun showHelpSheet() {
        dismissConfigSheet()
        infoSheet = true
        val (_, card) = buildOverlaySheet()
        val ctx = this

        val titleView = TextView(ctx).apply {
            text = "帮助与关于"
            textSize = 20f
            setTextColor(0xFF1F2A1A.toInt())
            setPadding(0, 0, 0, 18)
        }
        card.addView(titleView)

        val d = resources.displayMetrics.density
        val scroll = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams((780 * d).toInt(), (350 * d).toInt())
        }
        infoScroll = scroll
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
        }
        fun heading(text: String) = TextView(ctx).apply {
            this.text = text
            textSize = 15f
            setTextColor(0xFF3A6322.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(0, 10, 0, 6)
        }
        fun body(text: String) = TextView(ctx).apply {
            this.text = text
            textSize = 13f
            setTextColor(0xFF5A6754.toInt())
            setLineSpacing(4f, 1f)
            setPadding(0, 0, 0, 6)
        }
        content.addView(heading("apple 遥控器依赖："))
        content.addView(body("- TVRemoteIME （ 建议必装：newPersonKing/TVRemoteIME ）"))
        content.addView(body("- ADB  （ 部分机型无法开启自启动，adb不是最优，但是功能最完善 ）"))
        content.addView(body("- 无障碍 （ 部分系统窗口遥控权限要靠无障碍 ）"))

        content.addView(heading("使用与操作："))
        content.addView(body("- iPhone 控制中心 →「Apple TV 遥控器」→ 输入配对码 1111"))
        content.addView(body("- ↓ 进入事件日志，↑↓ 翻看，← 返回"))
        content.addView(body("- 焦点按钮：OK 执行，返回/MENU 关闭浮层"))

        content.addView(heading("关于"))
        content.addView(body("ATVRemote"))
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "unknown"
        } catch (_: Exception) {
            "unknown"
        }
        content.addView(body("版本号：$versionName"))
        content.addView(body("移植版：fqw000/atv-core/tree:mitv4a-stable"))
        content.addView(body("核心atv-core：corvofeng/atv-core @//wangqifei.eu.org/"))
        scroll.addView(content)
        card.addView(scroll)

        val hint = TextView(ctx).apply {
            text = "返回 / MENU 关闭"
            textSize = 11f
            setTextColor(0xFF8B9786.toInt())
            setPadding(0, 16, 0, 0)
        }
        card.addView(hint)
    }

    /** Full event-log overlay triggered by OK while the log area is focused. */
    private fun showFullLogSheet() {
        dismissConfigSheet()
        infoSheet = true
        val (_, card) = buildOverlaySheet()
        val ctx = this
        val d = resources.displayMetrics.density

        card.addView(TextView(ctx).apply {
            text = "完整事件日志（最近 ${logEntries.size} 条）"
            textSize = 20f
            setTextColor(0xFF1F2A1A.toInt())
            setPadding(0, 0, 0, 16)
        })
        val scroll = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams((820 * d).toInt(), (370 * d).toInt())
            setBackgroundResource(R.drawable.bg_logbox)
        }
        scroll.addView(TextView(ctx).apply {
            text = if (logEntries.isEmpty()) "暂无事件" else logEntries.joinToString("\n")
            textSize = 12f
            setTextColor(0xFF5A6754.toInt())
            setLineSpacing(3f, 1f)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            typeface = android.graphics.Typeface.MONOSPACE
        })
        infoScroll = scroll
        card.addView(scroll)
        card.addView(TextView(ctx).apply {
            text = "↑↓ 滚动   •   OK / 返回 关闭"
            textSize = 11f
            setTextColor(0xFF8B9786.toInt())
            setPadding(0, 14, 0, 0)
        })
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

    /** level: 0=off, 1=warn, 2=ok, 3=error */
    private fun setChannelState(
        card: LinearLayout,
        icon: ImageView?,
        state: TextView,
        level: Int,
        text: String
    ) {
        when (level) {
            2 -> {
                card.setBackgroundResource(R.drawable.bg_ch_ok)
                state.setTextColor(0xFF3A6322.toInt())
                icon?.setColorFilter(Color.parseColor("#48752C"))
            }
            3 -> {
                card.setBackgroundResource(R.drawable.bg_ch_err)
                state.setTextColor(0xFFC62819.toInt())
                icon?.setColorFilter(Color.parseColor("#EA3323"))
            }
            1 -> {
                card.setBackgroundResource(R.drawable.bg_ch_warn)
                state.setTextColor(0xFFB87500.toInt())
                icon?.setColorFilter(Color.parseColor("#B87500"))
            }
            else -> {
                card.setBackgroundResource(R.drawable.bg_ch_off)
                state.setTextColor(0xFF8B9786.toInt())
                icon?.setColorFilter(Color.parseColor("#B9C2B4"))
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

        val httpOk = HttpKeyDriver.available
        val accessOk = AtvAccessibilityService.isServiceRunning
        val adbOk = LocalAdbDriver.isConnected.get()
        val lastUsed = KeyDispatcher.lastUsedEngine

        // MiTV4A virtually always has an IR/BT remote; show ready by default.
        setChannelState(chHardware, null, chHardwareState, 2, "就绪")
        setChannelState(chHttp, icHttp, chHttpState, if (httpOk) 2 else 3, if (httpOk) "已连接" else "未检测到")
        setChannelState(chA11y, icA11y, chA11yState, if (accessOk) 2 else 0, if (accessOk) "就绪" else "关闭")
        setChannelState(chAdb, icAdb, chAdbState, if (adbOk) 2 else 0, if (adbOk) "已连" else "断开")

        tvHttpNotice.visibility = if (httpOk) View.GONE else View.VISIBLE

        tvEffective.text = if (lastUsed == "未执行") "等待首个按键" else lastUsed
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
        if (logEntries.size > LOG_MAX_LINES) {
            logEntries.removeLast()
        }
        logSel = 0
        tvLog.text = logEntries.take(LOG_PREVIEW_LINES).joinToString("\n")
        tvLogCount.text = "共 ${logEntries.size} 条 · OK 查看完整"
        refreshLogSelection()
    }

    private fun getWifiIpAddress(): String {
        return DeviceInfo.getLocalIpAddress(this) ?: "Unknown"
    }
}
