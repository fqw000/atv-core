package com.corvofeng.fakeatv

import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * v1.5.18: IR-style gesture layer for MiTV4A.
 *
 * Two gestures, both derived from data that already reaches the Java layer:
 *  1. Auto-repeat for held VOLUME keys only. Measured on MiTV4A (2026-12-01):
 *     the Apple remote keeps `_hBtS:1` asserted for the whole hold on CH+/CH-
 *     and volume keys (2.76 s hold => 15 repeats), so a timer driven by that
 *     edge works. D-pad keys are deliberately EXCLUDED: the same remote emits
 *     only a single down+up pair (4-9 ms apart) even when "held", so the source
 *     data contains no long-press signal for them to detect.
 *  2. Double-tap HOME: two HOME UPs inside [DOUBLE_TAP_WINDOW_MS] open the
 *     SystemUI RecentsPanel via the already-verified accessibility action.
 *     Requires the accessibility service to be enabled; MiTV4A's ROM can turn
 *     it off, and when disabled the action returns false and the press falls
 *     through to the unchanged single-press path.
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

    // IR handset timing: ~400 ms before the first repeat, then ~160 ms. Slower
    // than a D-pad on purpose so a long hold steps through volume gradually.
    private const val REPEAT_DELAY_MS = 400L
    private const val REPEAT_INTERVAL_MS = 160L
    private const val MAX_REPEAT_COUNT = 100
    private const val DOUBLE_TAP_WINDOW_MS = 320L

    // hidC -> button name, limited to keys with a measured sustained DOWN edge.
    // Mirrors hid_command_name() in session.rs (1..19). D-pad hidC 1..4 are
    // intentionally absent — see the class docs for the hardware evidence.
    private val HID_TO_NAME = mapOf(
        8 to "volume_up",
        9 to "volume_down",
        15 to "channel_up",    // rebound to volume on MiTV4A
        16 to "channel_down"   // rebound to volume on MiTV4A
    )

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
                runnable, REPEAT_DELAY_MS, REPEAT_INTERVAL_MS, TimeUnit.MILLISECONDS
            )
            Log.i(TAG, "repeat START: $name (delay=$REPEAT_DELAY_MS interval=$REPEAT_INTERVAL_MS)")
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
