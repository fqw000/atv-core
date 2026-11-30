package com.corvofeng.fakeatv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.ActivityManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat

class AtvService : Service(), AtvNative.Callback {

    companion object {
        private const val TAG = "AtvService"
        const val CHANNEL_ID = "fake_atv_service_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.corvofeng.fakeatv.ACTION_START"
        const val ACTION_STOP = "com.corvofeng.fakeatv.ACTION_STOP"
        const val ACTION_SET_MENU_BINDING = "com.corvofeng.fakeatv.SET_MENU_BINDING"
        const val ACTION_SET_INJECTION_MODE = "com.corvofeng.fakeatv.SET_INJECTION_MODE"
        const val BROADCAST_EVENT = "com.corvofeng.fakeatv.EVENT_BROADCAST"

        const val EXTRA_NAME = "extra_name"
        const val EXTRA_PIN = "extra_pin"
        const val EXTRA_BUTTON = "extra_button"
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_EVENT_TYPE = "extra_event_type"
        const val EXTRA_EVENT_DETAIL = "extra_event_detail"

        // Process-local state, valid only inside the :atv process.
        @Volatile
        var isRunning = false
            private set

        /**
         * A2: AtvService lives in the separate ":atv" process, so [isRunning]
         * in the caller's process is always false. Query the system for the
         * actual service process instead. Works on API 23+ for own-package
         * services (getRunningServices returns at least the caller's services).
         */
        fun isRunningInApp(context: Context): Boolean {
            return try {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                    ?: return false
                val list = am.getRunningServices(64)
                list.any { it.service.className == AtvService::class.java.name }
            } catch (e: Exception) {
                Log.w(TAG, "isRunningInApp failed: ${e.message}", e)
                false
            }
        }
    }

    private var multicastLock: WifiManager.MulticastLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var currentName: String? = null
    private var currentPin: Int = 1111

    // v1.5.7: onAudio() is a STATE ECHO from the system after we inject a key,
    // not an independent input. v1.5.6 wrongly injected a second HTTP /key from
    // here on every mute/volume change, doubling each press (164 twice = muted
    // then immediately unmuted -> looked dead). All mute/volume input now goes
    // through the single _hidC -> onButton() -> HTTP /key path. These fields only
    // record state for the companion/UI echo; they never trigger injection.
    @Volatile
    private var lastAudioVolume: Double = -1.0
    @Volatile
    private var lastAudioMuted: Boolean = false

    @Volatile
    private var isStopping = false
    private var startThread: Thread? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var screenReceiver: BroadcastReceiver? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        protectProcess()
        KeyDispatcher.init(this)
        initMenuBinding()
        registerNetworkCallback()
        registerScreenReceiver()
    }

    private fun initMenuBinding() {
        val binding = DeviceInfo.getMenuButtonBinding(this)
        KeyDispatcher.menuBindingButton = binding
        RemoteController.menuBindingButton = binding
        AtvAccessibilityService.instance?.menuBindingButton = binding
        Log.i(TAG, "Initialized menu button binding: $binding")
    }

    private fun applyMenuBinding(button: String) {
        val lower = button.lowercase().trim()
        DeviceInfo.setMenuButtonBinding(this, lower)
        KeyDispatcher.menuBindingButton = lower
        RemoteController.menuBindingButton = lower
        AtvAccessibilityService.instance?.menuBindingButton = lower
        Log.i(TAG, "Applied menu button binding: $lower")
        broadcast("MenuBinding", lower)
    }

    /**
     * A2: the injection mode is selected in MainActivity (main process) but
     * consumed here in the :atv process. Apply it to this process's KeyDispatcher
     * and persist it so restarts keep the choice.
     */
    private fun applyInjectionMode(modeKey: String) {
        val mode = InjectionMode.fromKey(modeKey)
        DeviceInfo.setInjectionMode(this, mode.key)
        KeyDispatcher.currentMode = mode
        Log.i(TAG, "Applied injection mode: $mode")
        broadcast("InjectionMode", mode.displayName)
    }

    private fun protectProcess() {
        try {
            val uri = android.net.Uri.parse("content://com.dangbei.dangbeiref.data/process_protect_list_info")
            val cv = android.content.ContentValues().apply {
                put("appPackageName", packageName)
                put("appName", "FakeAtv")
                put("appVersion", 1)
            }
            contentResolver.insert(uri, cv)
            Log.i(TAG, "Registered in Dangbei process protect list")
        } catch (_: Exception) {
            // Ignore if content provider not available
        }
    }

    private fun registerNetworkCallback() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        Log.i(TAG, "Network became available on Android TV")
                        if (!isRunning && !isStopping) {
                            val name = currentName ?: DeviceInfo.getDeviceName(this@AtvService)
                            startServer(name, currentPin)
                        }
                    }
                }
                cm.registerDefaultNetworkCallback(callback)
                networkCallback = callback
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register network callback", e)
        }
    }

    private fun registerScreenReceiver() {
        try {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    val action = intent?.action ?: return
                    Log.i(TAG, "Received broadcast: $action")
                    if (action == ACTION_SET_MENU_BINDING) {
                        val btn = intent.getStringExtra(EXTRA_BUTTON)
                            ?: intent.getStringExtra("button")
                            ?: "none"
                        applyMenuBinding(btn)
                        return
                    }
                    if (action == ACTION_SET_INJECTION_MODE) {
                        val mode = intent.getStringExtra(EXTRA_MODE) ?: "auto"
                        applyInjectionMode(mode)
                        return
                    }
                    if (!isRunning && !isStopping) {
                        val name = currentName ?: DeviceInfo.getDeviceName(this@AtvService)
                        startServer(name, currentPin)
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(ACTION_SET_MENU_BINDING)
                addAction(ACTION_SET_INJECTION_MODE)
            }
            registerReceiver(receiver, filter)
            screenReceiver = receiver
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register screen receiver", e)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServer()
                // mitv4a: STOP_FOREGROUND_REMOVE is API 24+; API 23 uses the boolean overload.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
                stopSelf()
            }
            ACTION_SET_MENU_BINDING -> {
                val btn = intent.getStringExtra(EXTRA_BUTTON)
                    ?: intent.getStringExtra("button")
                    ?: "none"
                applyMenuBinding(btn)
            }
            ACTION_SET_INJECTION_MODE -> {
                val mode = intent.getStringExtra(EXTRA_MODE) ?: "auto"
                applyInjectionMode(mode)
            }
            else -> {
                val name = intent?.getStringExtra(EXTRA_NAME) ?: DeviceInfo.getDeviceName(this)
                val pin = intent?.getIntExtra(EXTRA_PIN, 1111) ?: 1111
                startServer(name, pin)
            }
        }
        return START_STICKY
    }

    @Synchronized
    private fun startServer(name: String, pin: Int) {
        currentName = name
        currentPin = pin
        isStopping = false

        if (isRunning) return

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    buildNotification(name, pin),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(NOTIFICATION_ID, buildNotification(name, pin))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to startForeground", e)
        }

        // Acquire MulticastLock to allow Bonjour mDNS discovery on Android TV Wi-Fi
        if (multicastLock == null || !multicastLock!!.isHeld) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wm?.createMulticastLock("FakeAtvMulticastLock")?.apply {
                setReferenceCounted(true)
                acquire()
            }
        }
        val mcHeld = multicastLock?.isHeld == true
        Log.i(TAG, "MulticastLock acquired=$mcHeld (mDNS discovery requires this)")
        broadcast("Diag", "MulticastLock=$mcHeld")

        // Acquire WakeLock to keep networking responsive (indefinite for TV)
        if (wakeLock == null || !wakeLock!!.isHeld) {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FakeAtv:WakeLock")?.apply {
                acquire()
            }
        }

        val deviceId = DeviceInfo.getDeviceId(this)
        val serverId = DeviceInfo.getServerIdentifier(this, deviceId)
        Log.i(TAG, "Identity: name=$name deviceId=$deviceId serverId=$serverId")
        broadcast("Diag", "name=$name id=$deviceId")

        if (startThread?.isAlive == true) {
            return
        }

        startThread = Thread {
            // mitv4a: if the native library failed to load (e.g. a missing
            // bionic symbol on API 23), do NOT call into it — that would throw
            // UnsatisfiedLinkError on this thread and kill the whole process.
            if (!AtvNative.isLibraryLoaded) {
                Log.e(TAG, "Native library not loaded, cannot start server: ${AtvNative.loadError}")
                broadcast("ServerStatus", "native_load_failed")
                return@Thread
            }

            var attempts = 0
            val maxAttempts = 60 // 60 attempts * 2.5s = 150 seconds (handles boot Wi-Fi delay)
            while (!isRunning && !isStopping && attempts < maxAttempts) {
                attempts++
                val localIp = DeviceInfo.getLocalIpAddress(this)
                val hasValidIp = !localIp.isNullOrBlank()

                if (hasValidIp) {
                    Log.i(TAG, "Attempt $attempts: starting native server with IP $localIp (Name: $name, PIN: $pin)")
                    broadcast("Diag", "启动 mDNS 广播 @ $localIp (尝试 $attempts)")
                    val started = try {
                        AtvNative.nativeStartServer(name, pin, deviceId, serverId, localIp!!, this)
                    } catch (e: Throwable) {
                        // Defensive: never let a native error crash the process.
                        Log.e(TAG, "nativeStartServer threw: ${e.message}", e)
                        broadcast("Diag", "native 异常: ${e.message}")
                        false
                    }
                    if (started) {
                        isRunning = true
                        broadcast("ServerStatus", "running")
                        broadcast("Diag", "mDNS 服务注册完成，等待 iPhone 发现…")
                        Log.i(TAG, "Native server started successfully on attempt $attempts with IP $localIp (see FakeAtvNative for mDNS details)")
                        break
                    } else {
                        Log.w(TAG, "nativeStartServer returned false on attempt $attempts, will retry in 2.5s")
                        broadcast("Diag", "native 启动返回 false（详见 FakeAtvNative 日志），重试中…")
                    }
                } else {
                    Log.i(TAG, "Waiting for network IP before starting server (attempt $attempts/$maxAttempts)...")
                    broadcast("Diag", "等待网络 IP（$attempts/$maxAttempts）…")
                }

                try {
                    Thread.sleep(2500)
                } catch (_: InterruptedException) {
                    break
                }
            }

            if (!isRunning && !isStopping) {
                Log.e(TAG, "Failed to start native server after $attempts attempts")
                broadcast("ServerStatus", "failed")
            }
        }.apply {
            this.name = "AtvServerStartThread"
            start()
        }
    }

    @Synchronized
    private fun stopServer() {
        isStopping = true
        startThread?.interrupt()
        startThread = null

        if (!isRunning) return
        Log.i(TAG, "Stopping native server")
        AtvNative.nativeStopServer()
        isRunning = false

        multicastLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        broadcast("ServerStatus", "stopped")
    }

    override fun onButton(name: String) {
        // v1.5.2: log at method entry so a blocked/failed dispatch is visible.
        // Native `on_button` alone is not enough to prove Java received it.
        Log.i(TAG, "onButton enter: $name")
        val lowerName = name.lowercase().trim()

        // v1.5.17: double-tap HOME opens the SystemUI RecentsPanel. Consumed
        // here (no HTTP code=3) only when the accessibility action succeeds;
        // otherwise fall through to the unchanged single-press behaviour.
        if (lowerName == "home" && GestureController.onHomeUp()) {
            broadcast("Button", "home 双击 [后台面板]")
            return
        }

        // v1.5.19: long-press SELECT already fired Android MENU (82) and popped
        // the context menu on the DOWN edge. The trailing UP still produces an
        // on_button("select"); consume it here so it does not activate the
        // focused menu item (e.g. "Move"). Short taps are never consumed.
        if (lowerName == "select" && GestureController.consumeSelectPress()) {
            broadcast("Button", "select 长按 [菜单已弹出]")
            return
        }

        val isMapped = KeyDispatcher.menuBindingButton.isNotBlank() &&
                KeyDispatcher.menuBindingButton != "none" &&
                KeyDispatcher.menuBindingButton.equals(lowerName, ignoreCase = true)

        val display = if (isMapped) "$name -> MENU" else name
        val engine = KeyDispatcher.dispatchButton(name)
        Log.i(TAG, "onButton: $display via [$engine]")
        broadcast("Button", "$display [$engine]")
    }

    override fun onTouch(dx: Double, dy: Double, phase: Int) {
        AtvAccessibilityService.instance?.handleTouch(dx, dy, phase)
    }

    override fun onAudio(volume: Double, muted: Boolean) {
        // v1.5.7: STATE ECHO ONLY -- never inject here.
        //
        // v1.5.6 injected HTTP /key (24/25/164) from this callback on every
        // mute/volume delta. But the physical remote buttons ALSO arrive as
        // _hidC -> onButton() -> KeyDispatcher -> HTTP /key. So a single mute
        // press produced TWO 164 presses: onButton muted the TV, the resulting
        // system state change echoed back via onAudio(), which injected 164 a
        // second time and immediately unmuted it. Net effect: no visible
        // change -- exactly the "no response" symptom. Same for volume.
        //
        // Fix: all mute/volume injection now happens ONLY in onButton().
        // onAudio() just records the state for the companion/UI echo.
        lastAudioVolume = volume
        lastAudioMuted = muted
        Log.i(TAG, "onAudio: state vol=$volume muted=$muted (no injection)")
        broadcast("Audio", "vol=$volume muted=$muted")
    }

    override fun onEvent(kind: String, detail: String) {
        Log.i(TAG, "onEvent: $kind $detail")
        if (kind == "MouseClick") {
            AtvAccessibilityService.instance?.handleMouseClick()
        }
        // v1.5.17: raw _hidC messages carry the DOWN edge (_hBtS:1) that the
        // Rust on_button path drops. Feed it to the IR-style repeat engine.
        if (kind == "ControlMessage") {
            GestureController.onControlMessage(detail)
        }
        broadcast("Event", "$kind: $detail")
    }

    private fun broadcast(type: String, detail: String) {
        val intent = Intent(BROADCAST_EVENT).apply {
            putExtra(EXTRA_EVENT_TYPE, type)
            putExtra(EXTRA_EVENT_DETAIL, detail)
            setPackage(packageName)
        }
        sendBroadcast(intent)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Apple TV Remote Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Runs the fake Apple TV receiver on Android TV"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(name: String, pin: Int): Notification {
        // mitv4a: FLAG_IMMUTABLE is API 31+; on API 23 a plain flag 0 is sufficient.
        val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            piFlags
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Apple TV Remote Receiver")
            .setContentText("Listening as \"$name\" (PIN: $pin)")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        GestureController.cancelAll()
        stopServer()

        networkCallback?.let {
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(it)
            } catch (_: Exception) {}
            networkCallback = null
        }

        screenReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Exception) {}
            screenReceiver = null
        }
    }
}
