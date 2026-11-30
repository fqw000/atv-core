package com.corvofeng.fakeatv

import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * v1.5.17: IR-style gesture layer for MiTV4A.
 *
 * Two gestures, both derived from data that already reaches the Java layer:
 *  1. Auto-repeat: a held direction / volume key repeats its own command at an
 *     IR-remote-like cadence. The receiver only emits on_button on key UP, so
 *     the DOWN edge is taken from the raw `_hidC` ControlMessage (`_hBtS:1`)
 *     delivered to AtvService.onEvent.
 *  2. Double-tap HOME: two HOME UPs inside [DOUBLE_TAP_WINDOW_MS] open the
 *     SystemUI RecentsPanel via the already-verified accessibility action.
 *
 * Design constraints:
 *  - Short taps are byte-for-byte unchanged: the repeat timer is cancelled on
 *    UP long before [REPEAT_DELAY_MS] elapses, and the normal on_button -> HTTP
 *    dispatch still produces exactly one key press.
 *  - No existing key mapping is modified. Repeats call the same
 *    KeyDispatcher.dispatchButton() path, so menu rebinding still applies.
 *  - No Rust / .so change: everything runs on data already crossing JNI.
 */
object GestureController {
    private const val TAG = "GestureController"

    // IR handset timing: ~400 ms before the first repeat, then ~9 Hz. Volume
    // repeats slower so a long hold does not jump through the whole range.
    private const val REPEAT_DELAY_MS = 400L
    private const val REPEAT_INTERVAL_MS = 110L
    private const val VOLUME_REPEAT_INTERVAL_MS = 160L
    private const val MAX_REPEAT_COUNT = 100
    private const val DOUBLE_TAP_WINDOW_MS = 320L

    // hidC -> button name, limited to keys that benefit from auto-repeat.
    // Mirrors hid_command_name() in session.rs (1..19).
    private val HID_TO_NAME = mapOf(
        1 to "up",
        2 to "down",
        3 to "left",
        4 to "right",
        8 to "volume_up",
        9 to "volume_down",
        15 to "channel_up",    // rebound to volume on MiTV4A
        16 to "channel_down"   // rebound to volume on MiTV4A
    )
    private val VOLUME_KEYS = setOf("volume_up", "volume_down", "channel_up", "channel_down")

    private val executor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "FakeAtv-GestureRepeat").apply { isDaemon = true }
    }
    private val active = ConcurrentHashMap<String, RepeatTask>()

    @Volatile
    private var lastHomeUpMs = 0L

    private class RepeatTask(val name: String) {
        @Volatile var future: ScheduledFuture<*>? = null
        @Volatile var count: Int = 0
    }

    /**
     * Feed raw ControlMessage JSON from AtvService.onEvent. Only `_hidC`
     * messages carry `_hBtS`; all others are ignored.
     */
    fun onControlMessage(detail: String) {
        val json = try {
            JSONObject(detail)
        } catch (e: Exception) {
            return
        }
        if (json.optString("_i") != "_hidC") return
        val content = json.optJSONObject("_c") ?: return
        val hid = content.optInt("_hidC", -1)
        val state = content.optInt("_hBtS", -1)
        val name = HID_TO_NAME[hid] ?: return
        when (state) {
            1 -> startRepeat(name)
            2 -> stopRepeat(name)
        }
    }

    private fun startRepeat(name: String) {
        if (active.containsKey(name)) return
        val task = RepeatTask(name)
        active[name] = task
        val interval = if (name in VOLUME_KEYS) VOLUME_REPEAT_INTERVAL_MS else REPEAT_INTERVAL_MS
        try {
            val runnable = Runnable {
                if (task.count >= MAX_REPEAT_COUNT || !active.containsKey(name)) {
                    stopRepeat(name)
                    return@Runnable
                }
                task.count++
                try {
                    KeyDispatcher.dispatchButton(name)
                } catch (e: Throwable) {
                    Log.w(TAG, "repeat dispatch failed for $name: ${e.message}")
                }
            }
            task.future = executor.scheduleAtFixedRate(
                runnable, REPEAT_DELAY_MS, interval, TimeUnit.MILLISECONDS
            )
            Log.i(TAG, "repeat START: $name (delay=$REPEAT_DELAY_MS interval=$interval)")
        } catch (e: Exception) {
            active.remove(name)
            Log.w(TAG, "repeat schedule failed for $name: ${e.message}")
        }
    }

    private fun stopRepeat(name: String) {
        val task = active.remove(name) ?: return
        task.future?.cancel(false)
        Log.i(TAG, "repeat STOP: $name (count=${task.count})")
    }

    /**
     * Called from AtvService.onButton for the HOME key only.
     * Returns true when the double-tap was consumed by opening RecentsPanel;
     * false means the caller must run the normal single-press dispatch.
     */
    fun onHomeUp(): Boolean {
        val now = SystemClock.elapsedRealtime()
        val previous = lastHomeUpMs
        lastHomeUpMs = now
        if (previous <= 0L || now - previous > DOUBLE_TAP_WINDOW_MS) return false

        // Consume the window so a third tap cannot re-trigger immediately.
        lastHomeUpMs = 0L
        val ok = AtvAccessibilityService.openRecents()
        Log.i(TAG, "HOME double-tap (gap=${now - previous}ms) -> openRecents=$ok")
        return ok
    }

    fun cancelAll() {
        active.keys.toList().forEach(::stopRepeat)
        lastHomeUpMs = 0L
    }
}
