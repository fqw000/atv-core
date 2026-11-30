package com.corvofeng.fakeatv

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log

/**
 * Keep-alive wake bridge for third-party launchers such as Starter.
 *
 * Starter only calls startService() on components that are exported and require
 * no permission. AtvService is exported=false and AtvAccessibilityService
 * requires BIND_ACCESSIBILITY_SERVICE, so neither is discoverable. This service
 * exposes no control surface: its only action is to start AtvService in this
 * same process with the same parameters BootReceiver uses.
 */
class StarterWakeService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "onStartCommand action=${intent?.action ?: "none"}")
        startAtvService(this)
        // Bridge only: do not leave a second running service behind.
        stopSelf(startId)
        return START_STICKY
    }

    companion object {
        private const val TAG = "StarterWakeService"

        /** Starts AtvService using the same contract as BootReceiver. */
        fun startAtvService(context: Context) {
            val serviceIntent = Intent(context, AtvService::class.java).apply {
                action = AtvService.ACTION_START
                putExtra(AtvService.EXTRA_NAME, DeviceInfo.getDeviceName(context))
                putExtra(AtvService.EXTRA_PIN, 1111)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(serviceIntent)
                } else {
                    context.startService(serviceIntent)
                }
                Log.i(TAG, "AtvService start requested")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start AtvService", e)
            }
        }
    }
}
