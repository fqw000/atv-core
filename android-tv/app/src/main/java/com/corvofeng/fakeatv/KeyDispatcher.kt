package com.corvofeng.fakeatv

import android.content.Context
import android.util.Log

enum class InjectionMode(val key: String, val displayName: String) {
    AUTO("auto", "自动自适应 (ADB优先 -> HTTP -> 无障碍)"),
    HTTP("http", "仅 HTTP (TVRemoteIME 127.0.0.1:9978)"),
    ADB("adb", "仅 ADB (本机 127.0.0.1:5555)"),
    EVENT("event", "仅硬件事件 (/dev/input)"),
    A11Y("a11y", "仅无障碍服务 (Accessibility)");

    companion object {
        fun fromKey(key: String): InjectionMode {
            return values().find { it.key.equals(key, ignoreCase = true) } ?: AUTO
        }
    }
}

object KeyDispatcher {
    private const val TAG = "KeyDispatcher"

    // v1.5.11: keys used to navigate SystemUI surfaces (MiTV RecentsPanel).
    // These are routed through real system key injection when ADB is already
    // connected, because IME InputConnection events bypass interceptKeyTq and
    // are never delivered to the system window.
    private val SYSTEM_NAV_KEYS = setOf(
        "up", "down", "left", "right", "select", "menu", "home", "guide"
    )

    // v1.5.14: navigation keys that can be driven inside SystemUI's
    // RecentsPanel through accessibility focus search. Only activated when the
    // panel is detected in the foreground; every other scenario keeps the
    // existing HTTP-first chain unchanged.
    private val RECENTS_PANEL_KEYS = setOf(
        "up", "down", "left", "right", "select", "guide", "menu", "home"
    )

    // v1.5.21: navigation keys usable inside MiTV/Android's system
    // "安装确认" (adb install confirmation) dialog, which rejects IME binding
    // via FLAG_ALT_FOCUSABLE_IM and is only reachable through accessibility.
    private val INSTALL_CONFIRM_KEYS = setOf(
        "up", "down", "left", "right", "select", "menu"
    )

    @Volatile
    var currentMode: InjectionMode = InjectionMode.AUTO

    @Volatile
    var menuBindingButton: String = "none"

    @Volatile
    var lastUsedEngine: String = "未执行"
        private set

    fun init(context: Context) {
        val savedModeKey = DeviceInfo.getInjectionMode(context)
        currentMode = InjectionMode.fromKey(savedModeKey)
        menuBindingButton = DeviceInfo.getMenuButtonBinding(context)
        HttpKeyDriver.init(context)
        // mitv4a: ADB is initialized for mouse-cursor gestures (tap/swipe),
        // which cannot use GestureDescription on API 23.
        LocalAdbDriver.init(context)
        Log.i(TAG, "KeyDispatcher initialized: mode=$currentMode, menuBinding=$menuBindingButton")
    }

    fun setMode(context: Context, mode: InjectionMode) {
        currentMode = mode
        DeviceInfo.setInjectionMode(context, mode.key)
        Log.i(TAG, "InjectionMode updated to: $mode")
    }

    fun dispatchButton(name: String): String {
        val lowerName = name.lowercase().trim()
        val isMappedToMenu = menuBindingButton.isNotBlank() &&
                menuBindingButton != "none" &&
                menuBindingButton.equals(lowerName, ignoreCase = true)

        var executedEngine = "none"

        when (currentMode) {
            InjectionMode.AUTO -> {
                // v1.5.21: system "安装确认" dialog (system_server TYPE_PHONE
                // with FLAG_ALT_FOCUSABLE_IM | FLAG_LOCAL_FOCUS_MODE). HTTP/IME
                // cannot reach it; verified that accessibility nodes are fully
                // visible. Placed first so it intercepts only while the dialog
                // is actually on screen, leaving all other paths unchanged.
                if (lowerName in INSTALL_CONFIRM_KEYS &&
                    AtvAccessibilityService.isInstallConfirmActive() &&
                    AtvAccessibilityService.navigateInstallConfirm(lowerName, isMappedToMenu)
                ) {
                    executedEngine = "无障碍安装确认 (系统弹窗)"
                }
                // v1.5.13: power opens SystemUI's RecentsPanel through the
                // accessibility service. This is the only path measured working
                // on MiTV4A: dadb's AUTH handshake stalls, and TVRemoteIME's IME
                // channel never reaches the system window. Falls through to the
                // existing HTTP code=26 when the service is not enabled.
                else if (lowerName == "power" && AtvAccessibilityService.openRecents()) {
                    executedEngine = "无障碍 RECENTS (后台UI)"
                }
                // v1.5.14: when the RecentsPanel is actually in the foreground,
                // route navigation keys through accessibility focus search.
                // This is a strict superset of the previous behaviour: the
                // branch is skipped entirely outside the panel, and a failed
                // focus move falls through to the original HTTP chain.
                else if (lowerName in RECENTS_PANEL_KEYS &&
                    AtvAccessibilityService.isRecentsPanelActive() &&
                    AtvAccessibilityService.navigateRecents(lowerName, isMappedToMenu)
                ) {
                    executedEngine = "无障碍面板导航 (RecentsPanel)"
                }
                // mitv4a v1.5.2: HTTP first.
                // The local-ADB probe / shell write runs synchronously on the JNI
                // callback thread. When an adb session is active (e.g. `adb logcat`
                // streaming over WiFi), that probe can block and swallow the whole
                // button dispatch — native emitted `on_button` but Java never logged
                // `onButton`. TVRemoteIME /key is the proven path on MiTV4A and works
                // after reboot without ADB, so try it first and only fall back to ADB.
                // Tier 0 (v1.5.11): when a local ADB session is already live,
                // send navigation keys as real system key events. This is the
                // only path that works inside SystemUI's RecentsPanel.
                else if (lowerName in SYSTEM_NAV_KEYS &&
                    LocalAdbDriver.isConnected.get() &&
                    HttpKeyDriver.keyCodeFor(lowerName, isMappedToMenu)?.let {
                        LocalAdbDriver.sendKeyCode(it)
                    } == true
                ) {
                    executedEngine = "ADB 系统注入 (后台UI)"
                }
                // Tier 1: HTTP /key to TVRemoteIME (works without ADB after reboot)
                else if (HttpKeyDriver.sendKey(lowerName, isMappedToMenu)) {
                    executedEngine = "HTTP /key (TVRemoteIME)"
                }
                // Tier 2: ADB (retained for cursor gestures; button fallback)
                else if (LocalAdbDriver.isConnectedOrRetry() && LocalAdbDriver.sendKey(lowerName, isMappedToMenu)) {
                    executedEngine = "ADB 驱动 (127.0.0.1:5555)"
                }
                // Tier 3: Accessibility Service fallback
                else if (AtvAccessibilityService.instance?.sendKey(lowerName, isMappedToMenu) == true) {
                    executedEngine = "无障碍服务 (Accessibility)"
                } else {
                    executedEngine = "分发失败 (无可用通道)"
                }
            }

            InjectionMode.HTTP -> {
                if (HttpKeyDriver.sendKey(lowerName, isMappedToMenu)) {
                    executedEngine = "HTTP /key (TVRemoteIME)"
                } else {
                    executedEngine = "HTTP 失败 (TVRemoteIME 未运行?)"
                }
            }

            InjectionMode.ADB -> {
                if (LocalAdbDriver.sendKey(lowerName, isMappedToMenu)) {
                    executedEngine = "ADB 驱动 (127.0.0.1:5555)"
                } else {
                    executedEngine = "ADB 失败 (需手动开启网络ADB)"
                }
            }

            InjectionMode.EVENT -> {
                if (RemoteController.sendKey(lowerName, isMappedToMenu)) {
                    executedEngine = "硬件事件驱动"
                } else {
                    executedEngine = "硬件驱动失败 (miTV4A 未 root，此通道不可用)"
                }
            }

            InjectionMode.A11Y -> {
                if (AtvAccessibilityService.instance?.sendKey(lowerName, isMappedToMenu) == true) {
                    executedEngine = "无障碍服务"
                } else {
                    executedEngine = "无障碍服务失败 (服务未开启)"
                }
            }
        }

        lastUsedEngine = executedEngine
        val display = if (isMappedToMenu) "$name -> MENU" else name
        Log.i(TAG, "dispatchButton: $display via [$executedEngine]")
        return executedEngine
    }
}
