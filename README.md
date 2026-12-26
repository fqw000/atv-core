# Fake Apple TV (atv-core) 📺

> **English Version** | [中文版本](README_zh.md)

> 🍴 **This is the MiTV4A fork.** Upstream: [corvofeng/atv-core](https://github.com/corvofeng/atv-core). Maintained on branch `mitv4a-stable`; the Android receiver is retargeted to Xiaomi MiTV 4A (Android 6.0 / API 23). See [MiTV4A fork changes](#mitv4a-fork-changes).

**Turn the Apple TV Remote that's already built into your iPhone into a controller for Android TV and Mac.** Pull down Control Center, pick your device, and start navigating — no jailbreak, no third-party app, no extra hardware.

<!-- TODO: replace the image below with a 15–30s screen recording:
     Control Center → Apple TV Remote → select device → navigate the TV / Mac.
     Save it as docs/images/en/demo.gif and swap the <img> src. -->

### iPhone: Find the Remote and Start Using

Swipe down from the top-right corner to open Control Center, tap "Apple TV Remote", select the device running the receiver, pair it, and you're ready to swipe and click.

| **Find the Remote** | **Use the Remote** |
| :---: | :---: |
| <img src="docs/images/en/ios_tv_control.jpg" width="220" alt="Apple TV Remote in Control Center" /> | <img src="docs/images/en/ios_apple_tv_remote.png" width="220" alt="Native Apple TV Remote Interface" /> |
| **Swipe down from top-right** to open Control Center, tap the circled remote icon<br>*(If missing, go to **Settings → Control Center** to add it)* | Touchpad on top for swipes / cursor navigation<br>Buttons below for Select, Back, Play/Pause, Volume, etc. |

📖 Full walkthrough & demo: [Blog Post](https://corvo.myseu.cn/2026/09/27/2026-09-27-%E7%94%A8iPhone%E9%81%A5%E6%8E%A7%E5%99%A8%E6%8E%A7%E5%88%B6%E4%BD%A0%E7%9A%84Android-TV%E5%92%8CMac/)

---

## Download

Prebuilt binaries are attached to the [latest release](https://github.com/corvofeng/atv-core/releases/latest):

| Platform | Download |
| :--- | :--- |
| macOS (Apple Silicon) | [`AppleTVRemote-arm64.dmg`](https://github.com/corvofeng/atv-core/releases/latest/download/AppleTVRemote-arm64.dmg) |
| macOS (Intel) | [`AppleTVRemote-x86_64.dmg`](https://github.com/corvofeng/atv-core/releases/latest/download/AppleTVRemote-x86_64.dmg) |
| Windows (x86_64) | [`AppleTVRemote-windows-x86_64.zip`](https://github.com/corvofeng/atv-core/releases/latest/download/AppleTVRemote-windows-x86_64.zip) / [`.exe`](https://github.com/corvofeng/atv-core/releases/latest/download/AppleTVRemote-windows-x86_64.exe) |
| Android TV / Google TV | [`FakeAtv-release.apk`](https://github.com/corvofeng/atv-core/releases/latest/download/FakeAtv-release.apk) |

Prefer to build it yourself? See [Build from source](#build-from-source).

> **MiTV4A fork users:** the upstream table above points to upstream releases. This fork automatically publishes signed APKs to the [mitv4a-stable Release](https://github.com/fqw000/atv-core/releases/tag/mitv4a-stable) on every CI build, in addition to the `FakeAtv-mitv4a-APK` Actions artifact — see [Build & download (fork)](#build--download-fork).

---

## MiTV4A fork changes

This fork is a device-specific port of the Android receiver for **Xiaomi MiTV 4A** (MiTV4A, Android 6.0.1 / API 23, arm64-v8a + armeabi-v7a). The macOS and Windows controller code is unchanged from upstream. The `mitv4a-stable` branch carries **34 commits** on top of upstream `main`; current receiver version is **1.5.23** (versionCode 28).

### Build & download (fork)

| | |
| :--- | :--- |
| Branch | `mitv4a-stable` |
| CI workflow | `.github/workflows/build-mitv4a.yml` — triggers on push to `mitv4a` / `mitv4a-stable` |
| Artifact | `FakeAtv-mitv4a-APK` → `FakeAtv-release-<version>-mitv4a.apk`, auto-published to the `mitv4a-stable` Release |
| Signing | In-Actions `zipalign` + `apksigner` (v1/v2/v3), certificate `CN=mitv4a-port` |
| Required secrets | `KEYSTORE_B64`, `KEYSTORE_PASS`, `KEY_ALIAS` |
| Target ABI | API 23; `arm64-v8a`, `armeabi-v7a` |

The signing key is **not** in the repository; CI decodes it from `KEYSTORE_B64`. After a successful build, `softprops/action-gh-release` publishes the signed APK to the `mitv4a-stable` GitHub Release (`make_latest: true`); the workflow artifact remains available as well.

### What changed

**1. Android 6.0 / API 23 compatibility**
- Removed `getifaddrs` native symbol and `java.util.Base64` usage (API 26+) that crashed on API 23.
- Fixed mDNS discovery (`ifreq` ABI size), iPhone pairing (stable key + Apple OPACK integer encoding), and dropped Aliyun Maven mirrors that caused CI 502 errors.
- Dropped `android:process=":atv"` in v1.5.9: the split never prevented MiTV's "remove task" from killing the app, while breaking in-process access to `AtvAccessibilityService.instance` (static fields do not cross processes).

**2. Button dispatch: HTTP-first, single process**
- Primary channel is now `TVRemoteIME` at `127.0.0.1:9978/key` (`code=<Android keycode>`), tried before ADB. The earlier ADB probe ran synchronously on the JNI callback thread and could block all button dispatch while a `adb logcat` stream was active.
- ADB path retained for cursor gestures and as fallback; handshake ANR fixed with bounded timeouts and keypair read from `/data/local/tmp/fakeatv-adb/`.
- v1.5.11: when a local ADB session is already connected, navigation keys (D-pad, Select, Back/Menu, Home, top-center Menu) are sent as real system key events via `input keyevent <code>` **before** the HTTP path. This makes those keys work inside SystemUI's RecentsPanel, where IME `InputConnection` events are not delivered. The numeric code is the same as `HttpKeyDriver.KEY_MAP`, so behavior in normal apps is unchanged. If ADB is not connected, routing stays HTTP-first as before.
- All components share one process; configuration sheets are embedded views inside `MainActivity` instead of separate windows (fixes focus loss where only Home could dismiss them).

**3. Key map (MiTV4A-measured)**

Every key follows one path: `_hidC → on_button → KeyDispatcher → HttpKeyDriver.KEY_MAP → POST /key code=<code>`. Final mapping:

| Physical control | `_hidC` | Internal name | Code sent | Note |
| :--- | :--- | :--- | :--- | :--- |
| D-pad ↑ ↓ ← → | 1–4 | up/down/left/right | 19/20/21/22 | Verified |
| Back | 5 | menu | 4 | Restored from 82 in v1.5.7 |
| Select / touchpad tap | 6 | select | 23 | Verified |
| TV / Home | 7 | home | 3 | Verified |
| Siri | 10 | siri | 84 | No physical key on this remote |
| Play/Pause | 14 | play_pause | 85 | Often overridden by the `menuBindingButton` config |
| CH▲ / CH▼ (mapped to volume +/−) | 15 / 16 | channel_up/down | 24 / 25 | Original 166/167 are Unhandled on MiTV |
| Top-center Menu | 17 | guide | 82 | Original 172 is Unhandled on MiTV |
| Mute | 18 | mute | 164 | Verified |
| Power | 19 | power | 26 | v1.5.13: opens RecentsPanel via Accessibility Service when enabled; otherwise HTTP `code=26` (no visible effect) |

- **v1.5.7 mute fix:** `onAudio()` is a state echo, not an input. v1.5.6 re-injected `164` from the `onAudio` callback after `on_button` had already sent it, toggling mute on then immediately off. All injection was removed from `onAudio()`.

**4. Known limitations (measured, not inferred)**
- TVRemoteIME injects via `InputConnection.sendKeyEvent()`, which bypasses `PhoneWindowManager.interceptKeyTq`. It cannot open SystemUI's RecentsPanel or produce HOME long-press; only real system input can. A temporary power→RECENTS mapping (v1.5.8–v1.5.9) was removed in v1.5.10. v1.5.11 does not change how the panel is opened — it only makes navigation keys work once the panel is already open (and only while local ADB is connected).
- On MiTV4A, `input keyevent 187` and `input keyevent 3 3` (two HOME presses in one shell command) both open RecentsPanel; two separate HTTP `/key?code=3` calls do not, because the gap exceeds the system double-tap window.
- System-level `repeatCount` cannot be produced through the IME channel, so curl + timing cannot emulate long-press gestures.
- Base keys deliberately do **not** depend on the Accessibility Service — it is unreliable and does not reliably auto-start at boot.

**5. Keep-alive wake bridge (v1.5.12)**
- On MiTV4A the package can be left in `stopped=true` state, so `BOOT_COMPLETED` never reaches its static receiver. Starter's fallback broadcast (`ACTION_USER_PRESENT`) is rejected by the ROM (`Permission Denial: not allowed to send broadcast`), while Starter's `findStartableServices()` skips `AtvService` (`exported=false`) and `AtvAccessibilityService` (requires `BIND_ACCESSIBILITY_SERVICE`).
- v1.5.12 adds `StarterWakeService`: `exported=true`, no permission, no intent filter. Starter discovers it through `PackageManager.GET_SERVICES`, starts it by explicit `ComponentName`; the service then starts `AtvService` with the same intent contract as `BootReceiver` and stops itself. `BootReceiver` now uses the same shared helper, so the two wake paths cannot drift. No Activity is launched and no accessibility dependency is introduced.

**6. Power → RecentsPanel restored (v1.5.13)**
- The dadb session used by `LocalAdbDriver` cannot complete AUTH on MiTV4A (2500 ms handshake timeout), and TVRemoteIME's IME channel cannot reach the system window; neither can deliver `input keyevent 187`. v1.5.13 restores the v1.5.9 approach: in AUTO mode, `power` calls `AtvAccessibilityService.openRecents()` (`GLOBAL_ACTION_RECENTS`) when the service is enabled, falling back to HTTP `code=26` otherwise. The accessibility dependency applies **only to the power key**; base keys remain HTTP-first.

**7. Conditional in-panel navigation (v1.5.14)**
- Inside the RecentsPanel, HTTP `/key` events never reach the SystemUI window and the local ADB session is unusable. v1.5.14 adds a **conditional branch only**: when the panel is detected in the foreground, navigation keys (up/down/left/right/select/guide/menu/home) are routed to `AtvAccessibilityService.navigateRecents()` using `focusSearch` + `ACTION_FOCUS` / `ACTION_CLICK`, `GLOBAL_ACTION_BACK` for menu, and `GLOBAL_ACTION_HOME` for home. v1.5.15 relaxes detection to accept either a recents node or a `systemui`/`recents` package match in any root, because MiTV4A exposes the panel focus to accessibility differently across ROM states. Outside the panel, the HTTP-first chain is byte-for-byte unchanged; the global injection mode is never switched, so the earlier "A11Y mode swallows every key" regression cannot recur. A failed focus move returns false and falls through to the original chain. No `input keyevent` retry is used in this branch, because the app UID lacks `INJECT_EVENTS`. Measured on MiTV4A (v1.5.15): direction/select/back/power inside the panel all work; home initially still used HTTP `code=3` (which cannot dismiss the SystemUI overlay), fixed in v1.5.16.

**8. IR-style volume auto-repeat and HOME double-tap (v1.5.18)**
- Volume auto-repeat: holding a volume key (`volume_up`/`volume_down`, plus `channel_up`/`channel_down` which are rebound to volume) repeats that command at an IR-handset cadence — first repeat after 400 ms, then every 160 ms. The DOWN edge is read from the raw `_hidC` ControlMessage (`_hBtS:1`) already delivered to `AtvService.onEvent`; UP (`_hBtS:2`) cancels the timer, and the normal `on_button` -> HTTP dispatch still emits exactly one press. Short taps are therefore unchanged. Measured on MiTV4A: a 2.76 s hold produced 15 repeats. Repeats go through the same `KeyDispatcher.dispatchButton()` path, so menu rebinding still applies. `/dev/input` is `root:input 660` and the app UID is not in the `input` group, so a true system-level `repeatCount` via raw HID is impossible — timed re-dispatch is the only channel available without root.
- **D-pad keys are intentionally excluded from auto-repeat.** Measured on MiTV4A (2026-12-01): the Apple remote emits only a single down+up pair 4–9 ms apart for `up`/`down`/`left`/`right` even when physically held. There is no sustained DOWN edge in the source data, so no software in the receiver can distinguish a D-pad long-press from a tap. This is a remote firmware limitation, not a receiver bug. Volume keys behave differently and do assert DOWN for the full hold.
- HOME double-tap: two HOME UPs within 320 ms call `AtvAccessibilityService.openRecents()` (`GLOBAL_ACTION_RECENTS`) and consume the second press; single HOME still sends HTTP `code=3`. Verified on MiTV4A after re-enabling the accessibility service (which the ROM can disable on its own). If the service is off, the action returns false and the press falls through to the unchanged single-press path. This uses the same verified path as the power key; base keys remain HTTP-first and no global injection mode is switched.
- Both gestures live entirely in Kotlin (`GestureController.kt`); no Rust / `.so` change, so the CI-built native library is unchanged.

**9. Long-press SELECT opens the MiTV context menu (v1.5.19)**
- Holding the SELECT / DPAD_CENTER / OK key (`_hidC:6`) for 400 ms fires Android MENU (`code=82`) through TVRemoteIME, opening the identical context menu that a system-level long-press produces on MiTV4A (Move / Move to folder / Hide from home / App info / Open on boot / Uninstall). The DOWN edge comes from the raw `_hidC` ControlMessage (`_hBtS:1`) already delivered to `AtvService.onEvent`. Because `handle_control` emits `ControlMessage` before `handle_hid_command` emits `on_button`, the UP edge arms a one-shot suppression: the trailing `on_button("select")` is consumed in `AtvService.onButton` so it cannot activate the focused menu item. Short taps never reach the 400 ms threshold, are never suppressed, and dispatch as DPAD_CENTER (`code=23`) exactly as before.
- Why not a true system long-press: decompiling `com.android.tvremoteime` shows the HTTP server exposes `/key` (down+up), `/keydown` (ACTION_DOWN only), and `/keyup` (ACTION_UP only). All three inject through `InputConnection.sendKeyEvent()`, which never reaches the WindowManager long-press recognizer — holding `/keydown` for 1.2 s or repeating it 12x did not open the menu. A plain `POST /key?code=82`, however, reproduces the menu exactly (three runs, identical screenshots). No ADB, accessibility, or root is involved.
- Scope: SELECT only. The play/pause key (`_hidC:14`, `play_pause`) retains its standard `KEYCODE_MEDIA_PLAY_PAUSE` (85) mapping and is unaffected; it is only rewritten to MENU if the user explicitly configures `menuBindingButton=play_pause`. D-pad long-press remains impossible (firmware emits no sustained DOWN, see section 8).
- Play/pause key: the default binding is `none`, so it performs its native play/pause (85) out of the box. Any remap to MENU is purely opt-in through the in-app "设置 Menu 键" chooser.
- Fork identity in UI: the main page shows the muted label "MiTV4A 移植版 <version> by wangqifei.eu.org" inline next to the title (small gray text, no background block), so the port is distinguishable from upstream without costing an extra row.

**10. Fit the UI on one 1920x1080 screen (v1.5.20)**
- The fork label was a standalone brown badge (12dp padding + 12dp top margin ≈ 30dp tall) that pushed the bottom button row off-screen and forced vertical scrolling on MiTV4A. It is now inline with the title as small muted gray text (`#8E7C6E`, 13sp), removing the extra row entirely.
- Compressed vertical rhythm to fit the whole page in one screen at 1920x1080 / density 320: outer padding 28→22dp, card padding 20→18dp, card top margin 18→14dp, text-row margins 8–10→6–8dp. Both button rows and all status text are now visible without scrolling.
- Scaled type up slightly for TV viewing distance (title 28→30sp, PIN 24→26sp, status lines 14–16→15–17sp, buttons 15sp) so the page reads comfortably on a TV while still fitting the 540dp viewport.

**11. Remote control inside the system "安装确认" dialog (v1.5.21)**
- MiTV4A's adb-install confirmation is a `system_server` TYPE_PHONE window (`package=android`, uid 1000) with `FLAG_ALT_FOCUSABLE_IM | FLAG_LOCAL_FOCUS_MODE`. TVRemoteIME's IME channel cannot bind to it, so HTTP `/key` is silently ignored (measured).
- When the dialog is detected, AUTO mode routes direction / SELECT / MENU through accessibility `focusSearch` + `ACTION_CLICK` (with local ADB `input keyevent` as fallback): D-pad moves focus among 确定 / 取消 / 应用到全部, SELECT clicks the focused button, MENU clicks 取消. Only explicit user presses are translated — no automatic approval.

### Version history (fork)

| Version | commit | Summary |
| :--- | :--- | :--- |
| v1.4.0 | `8c0d921` | mDNS discovery + logcat diagnostics |
| v1.5.0 | `f63242c` | Pairing fix: stable key, Apple OPACK ints |
| v1.5.1 | `d73eb46` | Clean 1.5 base + static mappings for 5 keys |
| v1.5.2 | `83f8c10` | HTTP-first dispatch to avoid ADB probe blocking JNI callback |
| v1.5.3 | `23f7386` | ADB handshake ANR fix; PC-authorized keypair |
| v1.5.4 | `b2ab935` | Read ADB keypair from `/data/local/tmp` |
| v1.5.5 | `1b6a9a7` | Isolated `:atv` process + in-activity config sheet (process split later reverted) |
| — | `59782cb` | Sign APK inside CI with release keystore |
| v1.5.6 | `f73b22e` | Inject volume/mute from `onAudio` (superseded) |
| v1.5.7 | `d571898`, `87fedaf` | Fix mute double-injection; CH±→24/25; top-center Menu→82, Back→4 |
| v1.5.8 | `2d264b9` | Power→RECENTS (removed in v1.5.10) |
| v1.5.9 | `fa05fda` | Merge AtvService back into main process |
| v1.5.10 | `2f2c9e1` | Remove power→RECENTS; stable build |
| v1.5.11 | `8a441cd` | Route SystemUI navigation keys through local ADB so RecentsPanel responds |
| v1.5.12 | `caa65fa` | Add exported wake service so Starter can keep AtvService alive |
| v1.5.13 | `fae8014` | Restore power→RecentsPanel via accessibility |
| v1.5.14 | `88c7688` | Conditional a11y focus navigation inside RecentsPanel |
| v1.5.15 | `376d9c4` | Relax panel detection to accept either recents node or package match |
| v1.5.16 | `fc5dfb7` | Route panel HOME via `GLOBAL_ACTION_HOME` so the SystemUI overlay is dismissed |
| v1.5.17 | `afcbb1f` | IR-style auto-repeat for direction/volume keys; double-tap HOME opens RecentsPanel |
| v1.5.18 | `ffa2c58` | Restrict auto-repeat to volume keys (D-pad lacks sustained DOWN); document double-tap HOME |
| v1.5.19 | `50e845e` | Long-press SELECT fires MENU(82) context menu; short tap unchanged |
| v1.5.20 | `20da223` | Mute fork label inline with title; compress layout to fit one 1920x1080 screen |
| v1.5.21 | — | Accessibility navigation inside system "安装确认" dialog (FLAG_ALT_FOCUSABLE_IM blocks IME) |
| v1.5.22 | — | Redesign MainActivity in light Google TV style: 4 icon buttons with focus labels, channel status cards, D-pad focusable event log |
| v1.5.23 | — | Active TCP probe on port 9978 for HTTP/IME status with install hint; Google TV 10-foot typography and trimmed copy; transparent icons with red focus tint, 5th Help & About button/overlay; OK in log opens full-log sheet, hardware remote ready by default; ADB status probe & first-key replay; one-shot probe on launch/resume to cut idle resource use; auto-publish signed APK to GitHub Release |

---

## Compatibility

| | Supported | Notes |
| :--- | :--- | :--- |
| **Controller** | iPhone / iPad with the native **Apple TV Remote** in Control Center | No app install needed on the phone |
| **macOS targets** | Apple Silicon & Intel Macs (menu bar app + CLI) | Requires Accessibility permission |
| **Android targets** | Android TV, Google TV, TV boxes, emulators | Requires network ADB; see [limitations](#limitations) |
| **Network** | Controller and target on the same LAN | AP isolation / guest Wi-Fi must be off |

**Tested on** <!-- TODO: fill in your actual test matrix, e.g. iOS 17.x / macOS 14 (Apple Silicon) / Sony Bravia Google TV, Xiaomi Box, emulator API 30 -->:

- iOS / iPadOS: _to be listed_
- macOS: _to be listed_
- Android TV devices: _to be listed_

### Limitations

- **Android TV needs network ADB.** Android blocks ordinary apps from injecting D-pad / Select keys into other apps, so key injection relies on a local ADB channel. The Accessibility Service is only a fallback and handles global actions (Back / Home). Full setup: [Android TV prerequisites](#android-tv).
- **Pairing uses a fixed PIN.** When the iPhone asks for a pairing code, enter **`1111`**.
- The macOS app is signed with a self-signed certificate, so Gatekeeper will warn on first launch. See [macOS prerequisites](#macos).

---

## Quick start

1. **Install** the DMG (Mac) or APK (Android TV) from [Download](#download).
2. **Put your iPhone and the target on the same Wi-Fi** (AP isolation off).
3. **Grant permissions** — Accessibility on macOS; network ADB + the on-screen "Always allow" prompt on Android TV. Details below.
4. **Open Control Center to find the Remote**:
   - Swipe down from the top-right corner of your screen to open **Control Center**, then tap the circled **Apple TV Remote** icon.
   - *(If the icon is not in Control Center, go to iOS **Settings → Control Center** and add "Apple TV Remote" from "More Controls")*.
   - Select your target device from the top dropdown, and enter PIN **`1111`** when prompted.

### macOS

After installing, macOS Gatekeeper will flag the self-signed app. Clear it once:

```bash
# Option A (recommended): trust the bundled certificate
./scripts/import_certificate.sh Corvo_Development.p12

# Option B: strip the quarantine attribute
xattr -dr com.apple.quarantine /Applications/AppleTVRemote.app
```

Then grant **System Settings → Privacy & Security → Accessibility → AppleTVRemote** (or your terminal if running the CLI). Launch the app and use the menu bar icon.

### Windows

Download and extract `AppleTVRemote-windows-x86_64.zip` (or run `AppleTVRemote-windows-x86_64.exe` directly). It runs silently in the background with a system tray icon (no terminal window needed). The web console (`http://127.0.0.1:8765`) opens automatically on first launch for switching trackpad mode and adjusting sensitivity. On first launch, **allow private-network access** in the Windows Firewall prompt so your iPhone can discover the device.

> Supported: System tray icon with right-click menu (start/stop service, switch trackpad mode, launch at startup, view logs, quit), D-pad / select / back (Esc), mouse cursor & click, play/pause (double-click = next, triple-click = previous), volume / mute, power button turns the monitor off/on.

### Android TV

1. **Enable developer options**: Settings → About → tap **Build Number** 7 times.
2. **Enable USB Debugging and Network Debugging**: Settings → System → Developer Options.
3. Install and launch the APK. On first run, an Android security dialog appears — with the TV remote, check **"Always allow from this computer"** and tap **Allow**. (Rejecting it causes an `Unauthorized` error and no input.)
4. *(Optional fallback)* Enable the Accessibility Service: main dashboard → **ACCESSIBILITY SETTINGS** → find **Apple TV Remote Receiver** → turn it On.

> **Why ADB?** Android prevents regular apps from injecting global D-pad / Select keys into third-party streaming apps. The bundled `dadb` driver connects to `127.0.0.1:5555` and dispatches Linux keycodes directly (measured <8 ms over local loopback). The Accessibility Service can't do this on its own — it only serves as a fallback and for global Back / Home actions.

---

## Key & gesture mapping

| Apple TV Remote action | Android TV | macOS |
| :--- | :--- | :--- |
| **Swipe (D-pad mode)** | `KEYCODE_DPAD_UP/DOWN/LEFT/RIGHT` | Arrow keys `↑ ↓ ← →` |
| **Swipe (cursor mode)** | Touch drag / cursor | Smooth cursor via `CGEvent` |
| **Tap / SELECT** | `KEYCODE_DPAD_CENTER` | Enter / left click |
| **Back (`<`)** | `GLOBAL_ACTION_BACK` | `Escape` |
| **TV / Home** | `GLOBAL_ACTION_HOME` | Desktop / configurable |
| **Single click ⏯** | `KEYCODE_MEDIA_PLAY_PAUSE` | Play / Pause (`NX_KEYTYPE_PLAY`) |
| **Double click ⏯** | Next / fast-forward | Next track (⏭) |
| **Triple click ⏯** | Previous / rewind | Previous track (⏮) |
| **Volume +/-** | `KEYCODE_VOLUME_UP/DOWN` | Master volume + native HUD |
| **Mute** | `KEYCODE_VOLUME_MUTE` | System mute |
| **Side Siri key** | Voice search (`KEYCODE_SEARCH`) | Toggle cursor ⇄ D-pad / Siri |
| **Power** | `GLOBAL_ACTION_POWER_DIALOG` | Display sleep / wake |

---

## Build from source

```bash
# macOS — build the standalone DMG
./scripts/build_dmg.sh
# → build/AppleTVRemote-arm64.dmg ; drag to /Applications

# Android TV — build and install the APK
./scripts/build_android.sh
adb install -r android-tv/app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.corvofeng.fakeatv/.MainActivity
```

---

<details>
<summary><h2 style="display:inline">Developer docs & internals</h2></summary>

### Android emulator bridge

For testing in an Android Studio Android TV AVD (physical devices can't discover the emulator's isolated NAT subnet, `10.0.2.15`):

```bash
# 1. Launch an Android TV AVD (API 30+), verify with: adb devices
# 2. Install the receiver
./scripts/build_android.sh
adb -s emulator-5554 install -r android-tv/app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 shell am start -n com.corvofeng.fakeatv/.MainActivity

# 3. Start the bridge daemon
python3 scripts/bridge_emulator.py start        # or: start -f (foreground, live logs)
python3 scripts/bridge_emulator.py status       # port-forward & mDNS state
python3 scripts/bridge_emulator.py logs -f      # tail logs
python3 scripts/bridge_emulator.py stop         # stop daemon
```

Then pair from iPhone → Control Center → Apple TV Remote → **`Android TV Emulator`** → PIN `1111`.

The bridge forwards ports `49152/49153/49154` via `adb forward` and proxies the Bonjour records (`_mediaremotetv._tcp`, `_companion-link._tcp`) onto the physical Wi-Fi, so the iPhone connects to the host and is transparently routed to the emulator.

![Emulator bridge workflow](docs/images/en/emulator_operation_flow.svg)

### macOS Web Inspector (port 8765)

With the daemon or menu bar app running, open **`http://127.0.0.1:8765`**:

![macOS Web Inspector](docs/images/en/mac_browser_inspector.png)

- Live touch-vector canvas: finger coordinates, gesture phases (`Began`/`Moved`/`Ended`), velocity vectors, direction detection.
- On-page virtual remote to trigger Mac/TV responses without holding the phone.
- Ballistics presets: `0.5x Precise`, `1.0x Standard`, `1.5x Fast`, `2.2x Ultra-Wide`.
- Connected-device metadata and live volume telemetry.

### macOS host diagnostics (port 8766)

Open **`http://127.0.0.1:8766`** to inspect process health, port bindings, and live protocol handshakes:

![macOS host diagnostics](docs/images/en/mac_debug_web_page.png)

- Session tracing: Companion client connections, SRP auth, MRP encrypted channel init.
- Process telemetry: Core API (`8765`), Web debug (`8766`), MediaRemote (`49152`), background PID, log filter, restart controls.

### Touchpad gestures & focus accumulation

The Companion Link protocol streams high-frequency delta coordinates. `atv-core` turns them into grid focus shifts (Android TV) or accelerated cursor motion (macOS):

![Remote swipe & navigation flow](docs/images/en/page_navigation_movement.svg)

1. **Delta accumulator** — aggregates micro-displacements to suppress jitter and accidental touches.
2. **Direction deadzone** — resolves horizontal vs. vertical intent and filters diagonal noise.
3. **Platform dispatch** — Android TV emits `KEYCODE_DPAD_*`; macOS computes velocity-based ballistics and emits `CGEvent` motion.

### Driver dispatch hierarchy

![Driver hierarchy & permissions](docs/images/en/prerequisites_and_permissions.svg)

- **Android** — Primary: `dadb` loopback to `127.0.0.1:5555` for direct keycode dispatch. Fallback: Accessibility Service for global window actions.
- **macOS** — Accessibility API (`CGEvent`) for cursor/keystrokes; CoreAudio / MediaRemote for hardware volume and media HUD.

### Android TV dashboard & configuration

| Main dashboard | Input injection mode | Menu key binding |
| :---: | :---: | :---: |
| ![Main dashboard](docs/images/en/android_tv_main_screen_ready.png) | ![Injection mode](docs/images/en/android_tv_injection_mode_dialog.png) | ![Menu key binding](docs/images/en/android_tv_menu_binding_dialog.png) |

- **Driver health** for `/dev/input/event*`, local `dadb` (`127.0.0.1:5555`), and `AtvAccessibilityService`.
- **Injection strategy**: *Local ADB Only*, *Accessibility Only*, *ADB Preferred (Accessibility fallback)*, or *Hardware Preferred*.
- **Menu key rebinding**: remap Play/Pause, Home, or Mute to `KEYCODE_MENU` for legacy TV apps.

**Accessibility setup screens:**

| Service list | Confirmation dialog | Ready |
| :---: | :---: | :---: |
| ![Service list](docs/images/en/android_tv_accessibility_service_list.png) | ![Permission dialog](docs/images/en/android_tv_permission_dialog.png) | ![Ready](docs/images/en/android_tv_main_screen_ready.png) |

</details>

---

## Troubleshooting & FAQ

**Device doesn't appear in Control Center?**
1. Confirm iPhone and target are on the same Wi-Fi subnet (disable AP isolation / guest mode).
2. On macOS, run `dns-sd -B _mediaremotetv._tcp` to verify Bonjour advertisement.
3. For the emulator, check the bridge: `python3 scripts/bridge_emulator.py status`.

**Keys don't respond on TV / ADB connection error?**
1. Verify "Network ADB" and "USB Debugging" are on in Developer Options (some MiTV4A firmwares reset this on reboot).
2. Run `adb connect <TV_IP>:5555` from a computer; when the TV shows the RSA fingerprint dialog, check **"Always allow"** and tap **Allow**. This writes the computer's public key to `/data/misc/adb/adb_keys` on the TV.
3. Push that **already-trusted** keypair to a directory the app can read (the app's self-generated key is not in the trust list, so the AUTH handshake times out):
   ```bash
   adb push ~/.android/adbkey     /data/local/tmp/fakeatv-adb/adbkey
   adb push ~/.android/adbkey.pub /data/local/tmp/fakeatv-adb/adbkey.pub
   adb shell chmod 644 /data/local/tmp/fakeatv-adb/adbkey /data/local/tmp/fakeatv-adb/adbkey.pub
   ```
   (`/data/local/tmp/fakeatv-adb` lands as `0644 shell:shell`, readable by the app UID; `/sdcard/Download` is forced to `0660 root:sdcard_rw` by FUSE, where `chmod` is a no-op and reads fail with EACCES.)
4. Relaunch the app (or switch to ADB injection mode). `Using public-directory ADB keypair ...` followed by `Successfully connected to local ADB daemon!` in logcat means the ADB channel is ready.

> **Note: iPhone remote control does not depend on ADB.** Control Center → Apple TV Remote goes through the receiver → `TVRemoteIME` `127.0.0.1:9978/key` (HTTP/IME channel); installing and enabling TVRemoteIME is enough. ADB is only used for system windows IME cannot reach (install-confirm dialog, RecentsPanel) and mouse-cursor gestures.

**Can't find Accessibility settings on Android TV?**
Some TV skins hide the menu. Use the "ACCESSIBILITY SETTINGS" dialog in the app, or run:
```bash
adb shell settings put secure enabled_accessibility_services com.corvofeng.fakeatv/.AtvAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

**macOS says the app is damaged / from an unidentified developer?**
```bash
xattr -dr com.apple.quarantine /Applications/AppleTVRemote.app
# or trust the bundled certificate:
./scripts/import_certificate.sh Corvo_Development.p12
```

---

## License

MIT. Intended for educational and local device interoperability research.
