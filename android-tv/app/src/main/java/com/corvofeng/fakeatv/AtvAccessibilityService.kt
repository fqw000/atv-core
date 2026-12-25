package com.corvofeng.fakeatv

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AtvAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "AtvAccessibility"
        var instance: AtvAccessibilityService? = null
            private set

        val isServiceRunning: Boolean
            get() = instance != null

        /**
         * v1.5.13: open SystemUI's RecentsPanel (task switcher).
         * Restored from v1.5.9, where it was measured working on MiTV4A.
         * Uses the system-level global action because neither TVRemoteIME's
         * IME channel nor the local dadb session can reach the system window.
         */
        fun openRecents(): Boolean {
            val svc = instance ?: return false
            return try {
                val ok = svc.performGlobalAction(GLOBAL_ACTION_RECENTS)
                Log.i(TAG, "openRecents: performGlobalAction(GLOBAL_ACTION_RECENTS)=$ok")
                ok
            } catch (e: Exception) {
                Log.e(TAG, "openRecents failed", e)
                false
            }
        }

        /**
         * v1.5.14: detect MiTV4A's SystemUI RecentsPanel without changing the
         * global injection mode. The panel belongs to `com.xiaomi.mitv.systemui`
         * (not the AOSP `com.android.systemui`) and exposes `recents_root` /
         * `recents_container` nodes. `canRetrieveWindowContent=true` is already
         * set in accessibility_service_config.xml, so node inspection is legal.
         *
         * This is a pure read: no focus change, no global action, no side effect.
         */
        fun isRecentsPanelActive(): Boolean {
            val svc = instance ?: return false
            return try {
                val roots = ArrayList<AccessibilityNodeInfo>()
                svc.rootInActiveWindow?.let { roots.add(it) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    svc.windows?.forEach { w -> w.root?.let { roots.add(it) } }
                }
                // v1.5.15: relax the predicate. The original required BOTH
                // pkg==systemui AND a recents node in the same root; on MiTV4A
                // the active root may be the launcher while the panel window
                // is only reachable via getWindows(). Accept either signal and
                // log every root so the real window layout is observable.
                var hit = false
                for (root in roots) {
                    val pkg = root.packageName?.toString() ?: ""
                    val cls = root.className?.toString() ?: ""
                    val hasRecents = containsRecentsNode(root, 0)
                    val pkgMatch = pkg.contains("systemui") || pkg.contains("recents")
                    Log.i(TAG, "panelProbe root: pkg=$pkg cls=$cls hasRecents=$hasRecents pkgMatch=$pkgMatch")
                    if (hasRecents || pkgMatch) hit = true
                }
                Log.i(TAG, "isRecentsPanelActive=$hit (roots=${roots.size})")
                hit
            } catch (e: Exception) {
                Log.w(TAG, "isRecentsPanelActive failed", e)
                false
            }
        }

        /**
         * v1.5.21: detect MiTV/Android's system "安装确认" (adb install
         * confirmation) dialog. Measured on MiTV4A: it is a system_server
         * TYPE_PHONE window (package=android, uid=1000) with
         * FLAG_ALT_FOCUSABLE_IM | FLAG_LOCAL_FOCUS_MODE | FLAG_DIM_BEHIND,
         * so TVRemoteIME's IME channel can never bind to it and HTTP /key
         * is silently ignored. Its accessibility tree, however, is fully
         * exposed (android:id/button1 "确定", button2 "取消", item_cb).
         */
        fun isInstallConfirmActive(): Boolean {
            val svc = instance ?: return false
            return try {
                val roots = ArrayList<AccessibilityNodeInfo>()
                svc.rootInActiveWindow?.let { roots.add(it) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    svc.windows?.forEach { w -> w.root?.let { roots.add(it) } }
                }
                val hit = roots.any { root ->
                    "android" == root.packageName?.toString() &&
                            findNodeInTree(root, "android:id/button1", "确定", 0) != null
                }
                Log.i(TAG, "isInstallConfirmActive=$hit (roots=${roots.size})")
                hit
            } catch (e: Exception) {
                Log.w(TAG, "isInstallConfirmActive failed", e)
                false
            }
        }

        /**
         * Drive the system install-confirm dialog purely via accessibility
         * actions. Only translates the user's explicit button press into the
         * matching dialog action; never auto-approves an installation.
         * Returns false when no actionable node was found so KeyDispatcher
         * can fall through to the original chain.
         */
        fun navigateInstallConfirm(name: String, isMappedToMenu: Boolean): Boolean {
            val svc = instance ?: return false
            val lower = name.lowercase().trim()
            return try {
                when {
                    isMappedToMenu || lower == "menu" -> {
                        val cancel = findNode(svc, "android:id/button2", "取消")
                        val ok = cancel?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true ||
                                LocalAdbDriver.sendKeyCode(4) // KEYCODE_BACK
                        Log.i(TAG, "navigateInstallConfirm cancel -> $ok")
                        ok
                    }
                    lower == "select" -> {
                        val focused = findFocusedNode(svc)
                        val ok = focused?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true ||
                                LocalAdbDriver.sendKeyCode(23) // KEYCODE_DPAD_CENTER
                        Log.i(TAG, "navigateInstallConfirm select -> $ok")
                        ok
                    }
                    lower in setOf("up", "down", "left", "right") -> {
                        val direction = when (lower) {
                            "up" -> android.view.View.FOCUS_UP
                            "down" -> android.view.View.FOCUS_DOWN
                            "left" -> android.view.View.FOCUS_LEFT
                            else -> android.view.View.FOCUS_RIGHT
                        }
                        val code = when (lower) {
                            "up" -> 19
                            "down" -> 20
                            "left" -> 21
                            else -> 22
                        }
                        val focused = findFocusedNode(svc)
                        val next = focused?.focusSearch(direction)
                        val ok = next?.performAction(AccessibilityNodeInfo.ACTION_FOCUS) == true ||
                                LocalAdbDriver.sendKeyCode(code)
                        Log.i(TAG, "navigateInstallConfirm $lower -> $ok")
                        ok
                    }
                    else -> false
                }
            } catch (e: Exception) {
                Log.w(TAG, "navigateInstallConfirm failed", e)
                false
            }
        }

        private fun findNode(svc: AtvAccessibilityService, id: String, text: String): AccessibilityNodeInfo? {
            val roots = ArrayList<AccessibilityNodeInfo>()
            svc.rootInActiveWindow?.let { roots.add(it) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                svc.windows?.forEach { w -> w.root?.let { roots.add(it) } }
            }
            for (root in roots) {
                val found = findNodeInTree(root, id, text, 0) ?: continue
                return found
            }
            return null
        }

        private fun findNodeInTree(
            node: AccessibilityNodeInfo,
            id: String,
            text: String,
            depth: Int
        ): AccessibilityNodeInfo? {
            if (depth > 8) return null
            if (id == (node.viewIdResourceName ?: "") && text == (node.text?.toString() ?: "")) return node
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                val found = findNodeInTree(child, id, text, depth + 1)
                if (found != null) return found
                child.recycle()
            }
            return null
        }

        private const val RECENTS_PACKAGE = "com.xiaomi.mitv.systemui"

        private fun containsRecentsNode(node: AccessibilityNodeInfo, depth: Int): Boolean {
            if (depth > 6) return false
            val id = node.viewIdResourceName ?: ""
            if (id.contains("recents_root") || id.contains("recents_container")) return true
            val count = node.childCount
            for (i in 0 until count) {
                val child = node.getChild(i) ?: continue
                try {
                    if (containsRecentsNode(child, depth + 1)) return true
                } finally {
                    child.recycle()
                }
            }
            return false
        }

        /**
         * v1.5.14: navigate *inside* the RecentsPanel via focus search only.
         * Deliberately does NOT fall back to `input keyevent` (no INJECT_EVENTS
         * permission) or swipe — a silent fallback would report success while
         * leaving focus unchanged, which is exactly the v1.5.11 failure mode.
         * Returns false when no focus move could be performed so KeyDispatcher
         * can fall through to the original chain.
         */
        fun navigateRecents(name: String, isMappedToMenu: Boolean): Boolean {
            val svc = instance ?: return false
            val lower = name.lowercase().trim()
            // v1.5.16: inside the panel, HOME must be a system-level global
            // action so the SystemUI overlay is actually dismissed. HTTP
            // code=3 (startActivity HOME) leaves the panel on top.
            if (lower == "home") {
                val ok = svc.performGlobalAction(GLOBAL_ACTION_HOME)
                Log.i(TAG, "navigateRecents: HOME via GLOBAL_ACTION_HOME=$ok")
                return ok
            }
            if (isMappedToMenu || lower == "menu") {
                val ok = svc.performGlobalAction(GLOBAL_ACTION_BACK)
                Log.i(TAG, "navigateRecents: close panel via BACK=$ok")
                return ok
            }

            val action = when (lower) {
                "up" -> android.view.View.FOCUS_UP
                "down" -> android.view.View.FOCUS_DOWN
                "left" -> android.view.View.FOCUS_LEFT
                "right" -> android.view.View.FOCUS_RIGHT
                else -> 0
            }

            return if (lower == "select") {
                val focused = findFocusedNode(svc)
                if (focused == null) {
                    Log.w(TAG, "navigateRecents select: no focused node")
                    false
                } else {
                    val ok = focused.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    Log.i(TAG, "navigateRecents select: ACTION_CLICK=$ok")
                    ok
                }
            } else if (action != 0) {
                val focused = findFocusedNode(svc)
                if (focused == null) {
                    Log.w(TAG, "navigateRecents $lower: no focused node")
                    false
                } else {
                    val next = focused.focusSearch(action)
                    if (next == null) {
                        Log.w(TAG, "navigateRecents $lower: focusSearch returned null")
                        false
                    } else {
                        val ok = next.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                        Log.i(TAG, "navigateRecents $lower: focusSearch -> ACTION_FOCUS=$ok")
                        ok
                    }
                }
            } else {
                false
            }
        }

        private fun findFocusedNode(svc: AtvAccessibilityService): AccessibilityNodeInfo? {
            svc.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let {
                Log.i(TAG, "findFocusedNode: via FOCUS_INPUT cls=${it.className}")
                return it
            }
            svc.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)?.let {
                Log.i(TAG, "findFocusedNode: via FOCUS_ACCESSIBILITY cls=${it.className}")
                return it
            }
            val roots = ArrayList<AccessibilityNodeInfo>()
            svc.rootInActiveWindow?.let { roots.add(it) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                svc.windows?.forEach { w -> w.root?.let { roots.add(it) } }
            }
            for (root in roots) {
                val found = findFocusedInTree(root, 0) ?: continue
                Log.i(TAG, "findFocusedNode: via tree cls=${found.className} focusable=${found.isFocusable}")
                return found
            }
            Log.w(TAG, "findFocusedNode: none found (roots=${roots.size})")
            return null
        }

        private fun findFocusedInTree(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
            if (depth > 8) return null
            if (node.isFocused) return node
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                val found = findFocusedInTree(child, depth + 1)
                if (found != null) return found
                child.recycle()
            }
            return null
        }
    }

    private var screenWidth = 1920
    private var screenHeight = 1080
    private var pointerX = 960f
    private var pointerY = 540f

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        menuBindingButton = DeviceInfo.getMenuButtonBinding(this)
        Log.i(TAG, "AtvAccessibilityService connected, menuBindingButton=$menuBindingButton")

        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (wm != null) {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getMetrics(metrics)
            screenWidth = metrics.widthPixels
            screenHeight = metrics.heightPixels
            pointerX = screenWidth / 2f
            pointerY = screenHeight / 2f
            Log.i(TAG, "Screen resolution: ${screenWidth}x${screenHeight}")
        }

        // Auto-start AtvService if not already running (cross-process query:
        // AtvService runs in ":atv" since v1.5.5).
        if (!AtvService.isRunningInApp(this)) {
            val deviceName = DeviceInfo.getDeviceName(this)
            val serviceIntent = Intent(this, AtvService::class.java).apply {
                action = AtvService.ACTION_START
                putExtra(AtvService.EXTRA_NAME, deviceName)
                putExtra(AtvService.EXTRA_PIN, 1111)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent)
                } else {
                    startService(serviceIntent)
                }
                Log.i(TAG, "AtvService auto-started from AtvAccessibilityService")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start AtvService from AtvAccessibilityService", e)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // No-op
    }

    override fun onInterrupt() {
        Log.w(TAG, "AtvAccessibilityService interrupted")
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        Log.i(TAG, "AtvAccessibilityService destroyed")
    }

    @Volatile
    var menuBindingButton: String = "none"

    fun sendKey(name: String, isMappedToMenu: Boolean = false): Boolean {
        val lowerName = name.lowercase().trim()
        val mappedMenu = isMappedToMenu || (menuBindingButton.isNotBlank() &&
                menuBindingButton != "none" &&
                menuBindingButton.equals(lowerName, ignoreCase = true))

        if (mappedMenu) {
            Log.d(TAG, "Button $name redirected to KEYCODE_MENU")
            return execInputKeyEvent("KEYCODE_MENU") || performGlobalAction(GLOBAL_ACTION_BACK)
        }

        return when (lowerName) {
            "menu" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "power" -> performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
            "select" -> {
                val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    ?: findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
                if (focused != null && focused.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    Log.d(TAG, "Clicked focused node")
                    true
                } else {
                    execInputKeyEvent("KEYCODE_DPAD_CENTER")
                }
            }
            "up" -> navigateDpad(AccessibilityNodeInfo.FOCUS_INPUT, "KEYCODE_DPAD_UP", 0, -200)
            "down" -> navigateDpad(AccessibilityNodeInfo.FOCUS_INPUT, "KEYCODE_DPAD_DOWN", 0, 200)
            "left" -> navigateDpad(AccessibilityNodeInfo.FOCUS_INPUT, "KEYCODE_DPAD_LEFT", -200, 0)
            "right" -> navigateDpad(AccessibilityNodeInfo.FOCUS_INPUT, "KEYCODE_DPAD_RIGHT", 200, 0)
            "play_pause" -> execInputKeyEvent("KEYCODE_MEDIA_PLAY_PAUSE")
            "volume_up" -> execInputKeyEvent("KEYCODE_VOLUME_UP")
            "volume_down" -> execInputKeyEvent("KEYCODE_VOLUME_DOWN")
            "mute" -> execInputKeyEvent("KEYCODE_VOLUME_MUTE")
            "channel_up" -> execInputKeyEvent("KEYCODE_CHANNEL_UP")
            "channel_down" -> execInputKeyEvent("KEYCODE_CHANNEL_DOWN")
            "guide" -> execInputKeyEvent("KEYCODE_GUIDE")
            "siri" -> execInputKeyEvent("KEYCODE_SEARCH")
            else -> execInputKeyEvent("KEYCODE_${lowerName.uppercase()}")
        }
    }

    fun handleButton(name: String) {
        sendKey(name)
    }

    private fun navigateDpad(focusType: Int, fallbackKeycode: String, swipeDx: Int, swipeDy: Int): Boolean {
        val focused = findFocus(focusType)
        val direction = when (fallbackKeycode) {
            "KEYCODE_DPAD_UP" -> android.view.View.FOCUS_UP
            "KEYCODE_DPAD_DOWN" -> android.view.View.FOCUS_DOWN
            "KEYCODE_DPAD_LEFT" -> android.view.View.FOCUS_LEFT
            "KEYCODE_DPAD_RIGHT" -> android.view.View.FOCUS_RIGHT
            else -> 0
        }

        if (focused != null && direction != 0) {
            val next = focused.focusSearch(direction)
            if (next != null && next.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) {
                return true
            }
        }

        // Fallback: try executing input keyevent if available
        if (execInputKeyEvent(fallbackKeycode)) {
            return true
        }

        // Alternatively perform swipe gesture
        val cx = screenWidth / 2f
        val cy = screenHeight / 2f
        swipe(cx, cy, cx + swipeDx, cy + swipeDy, 100)
        return true
    }

    private fun execInputKeyEvent(keycode: String): Boolean {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("input", "keyevent", keycode))
            process.waitFor() == 0
        } catch (e: Exception) {
            false
        }
    }

    fun handleTouch(dx: Double, dy: Double, phase: Int) {
        if (phase == 2) { // Moved
            val sensitivity = 1.5f
            pointerX = (pointerX + dx.toFloat() * sensitivity).coerceIn(0f, screenWidth.toFloat())
            pointerY = (pointerY + dy.toFloat() * sensitivity).coerceIn(0f, screenHeight.toFloat())
        }
    }

    fun handleMouseClick() {
        tap(pointerX, pointerY)
    }

    // mitv4a: GestureDescription (dispatchGesture) requires API 24+, which
    // crashes on API 23. Use local ADB `input tap/swipe` for cursor gestures
    // instead. Buttons still go through HTTP (see KeyDispatcher/HttpKeyDriver).
    private fun tap(x: Float, y: Float) {
        val ok = LocalAdbDriver.tap(x, y)
        if (!ok) Log.w(TAG, "tap via ADB failed (ADB on 127.0.0.1:5555 enabled?)")
    }

    private fun swipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long) {
        val ok = LocalAdbDriver.swipe(startX, startY, endX, endY, durationMs)
        if (!ok) Log.w(TAG, "swipe via ADB failed (ADB on 127.0.0.1:5555 enabled?)")
    }
}
