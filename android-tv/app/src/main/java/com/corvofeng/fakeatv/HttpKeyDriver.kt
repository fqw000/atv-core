package com.corvofeng.fakeatv

import android.content.Context
import android.util.Log
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

/**
 * HTTP key-injection driver (mitv4a port).
 *
 * Replaces the local-ADB channel. The TV runs TVRemoteIME (or any compatible
 * HTTP remote service) exposing POST /key with an Android keycode in `code`.
 * Since the receiver App lives on the TV itself, the default target is the
 * loopback address 127.0.0.1:9978 - no network ADB, no reboot re-enable.
 *
 * Only the buttons the native iOS Apple TV Remote actually emits are mapped.
 */
object HttpKeyDriver {
    private const val TAG = "HttpKeyDriver"
    const val DEFAULT_HOST = "127.0.0.1"
    const val DEFAULT_PORT = 9978
    private const val PATH_KEY = "/key"

    /** iPhone Apple TV Remote button name -> Android keycode (TVRemoteIME /key). */
    private val KEY_MAP = mapOf(
        "up" to 19,             // DPAD_UP
        "down" to 20,           // DPAD_DOWN
        "left" to 21,           // DPAD_LEFT
        "right" to 22,          // DPAD_RIGHT
        "select" to 23,         // DPAD_CENTER
        // v1.5.7: back button (_hidC 5) -> BACK, restored per user report that
        // 82 made it behave as menu. The top-center menu button (_hidC 17) now
        // carries MENU/82 below, so the two physical buttons are distinct.
        "menu" to 4,            // BACK (was 82 in v1.5.6 - user reported wrong)
        "home" to 3,            // HOME
        "volume_up" to 24,      // VOLUME_UP
        "volume_down" to 25,    // VOLUME_DOWN
        "mute" to 164,          // VOLUME_MUTE
        "play_pause" to 85,     // MEDIA_PLAY_PAUSE
        // v1.5.7: MiTV4A remote UI has no dedicated volume +/- buttons. The
        // unused CH▲/CH▼ buttons (_hidC 15/16 -> channel_up/down) are rebound
        // to volume. 166/167 produced "Unhandled key" on MiTV; 24/25 are the
        // curl-verified working volume keycodes.
        "channel_up" to 24,     // CH▲ -> VOLUME_UP   (was 166, unhandled)
        "channel_down" to 25,   // CH▼ -> VOLUME_DOWN (was 167, unhandled)
        "siri" to 84,           // SEARCH / VOICE_ASSIST
        // v1.5.7: the remote's top-center "menu" button arrives as _hidC 17
        // (named "guide" in session.rs). Verified working code is 82 (MENU);
        // 172 was Unhandled on MiTV4A.
        "guide" to 82,          // top-center menu (_hidC 17) -> MENU
        "power" to 26           // POWER
    )

    /** Keycode used when the user rebinds a button to Android MENU. */
    private const val CODE_MENU = 82

    @Volatile
    var host: String = DEFAULT_HOST

    @Volatile
    var port: Int = DEFAULT_PORT

    val lastOk = AtomicBoolean(false)

    /** True when the loopback HTTP/IME endpoint is listening (active probe). */
    @Volatile
    var available: Boolean = false
        private set

    @Volatile
    var lastError: String = ""
        private set

    fun init(context: Context) {
        host = DeviceInfo.getHttpHost(context)
        port = DeviceInfo.getHttpPort(context)
        Log.i(TAG, "HttpKeyDriver initialized -> http://$host:$port$PATH_KEY")
    }

    fun reconfigure(context: Context, newHost: String, newPort: Int) {
        host = newHost.ifBlank { DEFAULT_HOST }
        port = if (newPort in 1..65535) newPort else DEFAULT_PORT
        DeviceInfo.setHttpTarget(context, host, port)
        Log.i(TAG, "HttpKeyDriver reconfigured -> http://$host:$port$PATH_KEY")
    }

    /**
     * Send one key press. [isMappedToMenu] comes from KeyDispatcher's menu-binding rule.
     * Synchronous with a short timeout: loopback replies are typically <10 ms.
     */
    fun sendKey(name: String, isMappedToMenu: Boolean = false): Boolean {
        val code = keyCodeFor(name, isMappedToMenu)
        if (code == null) {
            Log.d(TAG, "No HTTP mapping for '${name.lowercase().trim()}', skip")
            return false
        }
        return postKey(code)
    }

    /**
     * Expose the same keycode mapping used by POST /key so other injection
     * drivers (e.g. local ADB) can send an identical code on SystemUI surfaces
     * where InputConnection-based IME events are not delivered.
     */
    fun keyCodeFor(name: String, isMappedToMenu: Boolean = false): Int? {
        val lower = name.lowercase().trim()
        return if (isMappedToMenu) CODE_MENU else KEY_MAP[lower]
    }

    /**
     * v1.5.19: send a raw Android keycode through the verified TVRemoteIME
     * /key channel. Used by GestureController for the long-press select ->
     * context-menu action, where the button-name mapping and the optional
     * menu rebinding must be bypassed (the target code is fixed at 82).
     */
    fun sendRawCode(code: Int): Boolean = postKey(code)

    /**
     * Non-invasive liveness probe of the TVRemoteIME HTTP endpoint.
     * A TCP connect is enough: it injects no key and makes no assumption about
     * the server's GET behaviour, so the UI can show the real HTTP/IME state
     * on launch instead of a stale "未测试" before the first button press.
     */
    fun probe(): Boolean {
        var sock: Socket? = null
        return try {
            sock = Socket()
            sock.connect(InetSocketAddress(host, port), 500)
            available = true
            lastError = ""
            true
        } catch (e: Exception) {
            available = false
            lastError = e.message ?: e.javaClass.simpleName
            false
        } finally {
            try { sock?.close() } catch (_: Exception) { }
        }
    }

    private fun postKey(code: Int): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("http://$host:$port$PATH_KEY")
            conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 700
            conn.readTimeout = 700
            conn.doOutput = true
            conn.useCaches = false
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            val payload = "code=$code".toByteArray(StandardCharsets.UTF_8)
            conn.outputStream.use { it.write(payload) }
            val rc = conn.responseCode
            val ok = rc in 200..299
            available = true
            lastOk.set(ok)
            lastError = if (ok) "" else "HTTP $rc"
            if (!ok) Log.w(TAG, "POST /key code=$code -> HTTP $rc")
            ok
        } catch (e: Exception) {
            available = false
            lastOk.set(false)
            lastError = e.message ?: e.javaClass.simpleName
            Log.w(TAG, "POST /key code=$code failed: $lastError")
            false
        } finally {
            conn?.disconnect()
        }
    }

    fun describe(): String =
        if (lastOk.get()) "HTTP[●已连]" else "HTTP[○未检测到:${lastError.ifBlank { "TVRemoteIME 未运行" }}]"
}
