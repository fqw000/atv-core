package com.corvofeng.fakeatv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class BootReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "BootReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Log.i(TAG, "onReceive broadcast: $action")

        if (action == AtvService.ACTION_SET_MENU_BINDING) {
            val btn = intent.getStringExtra(AtvService.EXTRA_BUTTON)
                ?: intent.getStringExtra("button")
                ?: "none"
            val lower = btn.lowercase().trim()
            DeviceInfo.setMenuButtonBinding(context, lower)
            RemoteController.menuBindingButton = lower
            AtvAccessibilityService.instance?.menuBindingButton = lower
            Log.i(TAG, "Menu binding updated via BootReceiver: $lower")
            return
        }

        StarterWakeService.startAtvService(context)
        Log.i(TAG, "AtvService start requested from boot broadcast: $action")
    }
}
