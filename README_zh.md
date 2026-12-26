# Fake Apple TV (atv-core) 📺

> [English Version](README.md) | **中文版本**

> 🍴 **这是 MiTV4A 移植分支。** 上游仓库：[corvofeng/atv-core](https://github.com/corvofeng/atv-core)。本分支维护在 `mitv4a-stable`，Android 接收端已移植到小米电视 4A（MiTV4A，Android 6.0 / API 23）。改动详情见 [MiTV4A 分支改动](#mitv4a-分支改动)。

**把 iPhone 里自带的「Apple TV 遥控器」，变成 Android 电视和 Mac 的遥控器。** 下拉控制中心、选中设备，即可直接操控——无需越狱、无需在手机上装 App、无需额外硬件。

<!-- TODO: 把下面的图替换成 15–30 秒实机录屏：
     控制中心 → Apple TV 遥控器 → 选择设备 → 操控电视 / Mac。
     保存为 docs/images/zh/demo.gif 后替换 <img> 的 src。 -->

### iPhone：找到遥控器，开始使用

从屏幕右上角下滑打开控制中心，点击「Apple TV 遥控器」，选择已运行接收程序的设备并完成配对，就可以滑动和点按操作。

| **找到遥控器** | **使用遥控器** |
| :---: | :---: |
| <img src="docs/images/zh/ios_tv_control.jpg" width="220" alt="控制中心中的遥控器入口" /> | <img src="docs/images/zh/ios_apple_tv_remote.png" width="220" alt="iPhone 遥控器操作界面" /> |
| **屏幕右上角下滑**打开控制中心，点击红圈标记的遥控器图标<br>*(若未显示，前往 **设置 → 控制中心** 手动添加)* | 上方触控板滑动导航 / 移动光标<br>下方点按确认、返回、播放、音量等功能按键 |

📖 完整图文教程与演示：[博客文章](https://corvo.myseu.cn/2026/09/27/2026-09-27-%E7%94%A8iPhone%E9%81%A5%E6%8E%A7%E5%99%A8%E6%8E%A7%E5%88%B6%E4%BD%A0%E7%9A%84Android-TV%E5%92%8CMac/)

---

## 下载

预编译包已附在[最新 Release](https://github.com/corvofeng/atv-core/releases/latest)：

| 平台 | 下载 |
| :--- | :--- |
| macOS（Apple Silicon） | [`AppleTVRemote-arm64.dmg`](https://github.com/corvofeng/atv-core/releases/latest/download/AppleTVRemote-arm64.dmg) |
| macOS（Intel） | [`AppleTVRemote-x86_64.dmg`](https://github.com/corvofeng/atv-core/releases/latest/download/AppleTVRemote-x86_64.dmg) |
| Windows（x86_64） | [`AppleTVRemote-windows-x86_64.zip`](https://github.com/corvofeng/atv-core/releases/latest/download/AppleTVRemote-windows-x86_64.zip) / [`.exe`](https://github.com/corvofeng/atv-core/releases/latest/download/AppleTVRemote-windows-x86_64.exe) |
| Android TV / Google TV | [`FakeAtv-release.apk`](https://github.com/corvofeng/atv-core/releases/latest/download/FakeAtv-release.apk) |

想自己编译？见[从源码构建](#从源码构建)。

> **MiTV4A 分支用户：** 上表指向上游 Release。本分支的签名 APK 在每次 CI 构建后自动发布到 [mitv4a-stable Release](https://github.com/fqw000/atv-core/releases/tag/mitv4a-stable)，同时保留 Actions artifact（`FakeAtv-mitv4a-APK`），见[编译与下载](#编译与下载)。

---

## MiTV4A 分支改动

本分支是 Android 接收端针对**小米电视 4A**（MiTV4A，Android 6.0.1 / API 23，arm64-v8a + armeabi-v7a）的设备移植。macOS / Windows 遥控端代码与上游保持一致。`mitv4a-stable` 相对上游 `main` 共 **34 个提交**，当前接收端版本为 **1.5.23**（versionCode 28）。

### 编译与下载

| | |
| :--- | :--- |
| 分支 | `mitv4a-stable` |
| CI 工作流 | `.github/workflows/build-mitv4a.yml`，推送到 `mitv4a` / `mitv4a-stable` 时触发 |
| 产物 | `FakeAtv-mitv4a-APK` → `FakeAtv-release-<版本>-mitv4a.apk`，并自动发布到 `mitv4a-stable` Release |
| 签名 | 在 Actions 内执行 `zipalign` + `apksigner`（v1/v2/v3），证书 `CN=mitv4a-port` |
| 必需 Secrets | `KEYSTORE_B64`、`KEYSTORE_PASS`、`KEY_ALIAS` |
| 目标 ABI | API 23；`arm64-v8a`、`armeabi-v7a` |

签名密钥**不在仓库中**，CI 从 `KEYSTORE_B64` 解码。构建成功后 `softprops/action-gh-release` 将签名 APK 自动更新到 `mitv4a-stable` 标签的 GitHub Release（`make_latest: true`），也可从工作流 artifact 获取。

### 具体改动

**1. Android 6.0 / API 23 兼容**
- 移除在 API 23 上崩溃的 `getifaddrs` native 符号和 `java.util.Base64`（API 26+）调用。
- 修复 mDNS 发现（`ifreq` ABI 长度）、iPhone 配对（稳定密钥 + Apple OPACK 整数编码）；移除导致 CI 502 的阿里云 Maven 镜像。
- v1.5.9 移除 `android:process=":atv"`：进程拆分从未阻止 MiTV 的「移除任务」杀掉应用，反而导致进程内无法访问 `AtvAccessibilityService.instance`（静态变量不跨进程）。

**2. 按键分发：HTTP 优先、单进程**
- 主通道改为 `TVRemoteIME` 的 `127.0.0.1:9978/key`（`code=<Android keycode>`），优先于 ADB。早期 ADB 探测在 JNI 回调线程同步执行，当 `adb logcat` 正在推流时会阻塞全部按键分发。
- ADB 通道保留用于光标手势和兜底；握手 ANR 已修复（有界超时），密钥对改从 `/data/local/tmp/fakeatv-adb/` 读取。
- v1.5.11：当本机 ADB 会话已连接时，导航键（方向键、确认、返回/Menu、Home、顶部 Menu）会先通过 `input keyevent <code>` 作为真实系统按键发出，再走 HTTP 路径。这样即使 IME `InputConnection` 事件到不了 SystemUI 的 RecentsPanel，面板内的导航键也能生效。使用的数字 code 与 `HttpKeyDriver.KEY_MAP` 完全一致，普通应用内行为不变；ADB 未连接时仍保持原来的 HTTP 优先。
- 所有组件运行在同一进程；配置面板改为 `MainActivity` 内嵌视图而非独立窗口（修复弹窗失焦、只有 Home 键能关闭的问题）。

**3. 按键映射（MiTV4A 实测）**

所有按键走同一条路径：`_hidC → on_button → KeyDispatcher → HttpKeyDriver.KEY_MAP → POST /key code=<code>`。最终映射：

| 物理按键 | `_hidC` | 内部名称 | 发送 code | 备注 |
| :--- | :--- | :--- | :--- | :--- |
| 方向键 ↑ ↓ ← → | 1–4 | up/down/left/right | 19/20/21/22 | 已验证 |
| 返回键 | 5 | menu | 4 | v1.5.7 从 82 改回 |
| 确认 / 触控板轻点 | 6 | select | 23 | 已验证 |
| TV / Home | 7 | home | 3 | 已验证 |
| Siri | 10 | siri | 84 | 该遥控器无此实体键 |
| 播放/暂停 | 14 | play_pause | 85 | 常被 `menuBindingButton` 配置覆盖 |
| CH▲ / CH▼（借作音量 +/−） | 15 / 16 | channel_up/down | 24 / 25 | 原 166/167 在 MiTV 上 Unhandled |
| 顶部中央 Menu | 17 | guide | 82 | 原 172 在 MiTV 上 Unhandled |
| 静音 | 18 | mute | 164 | 已验证 |
| 电源 | 19 | power | 26 | v1.5.13：无障碍开启时打开后台面板；否则 HTTP `code=26`（无可见效果） |

- **v1.5.7 静音修复**：`onAudio()` 是状态回显，不是输入。v1.5.6 在 `on_button` 已发出 `164` 后又从 `onAudio` 回调二次注入，导致静音开了立刻关。现已移除 `onAudio()` 中的全部注入逻辑。

**4. 已知限制（实测结论，非推断）**
- TVRemoteIME 通过 `InputConnection.sendKeyEvent()` 注入，绕过 `PhoneWindowManager.interceptKeyTq`，无法打开 SystemUI 的 RecentsPanel，也触发不了 HOME 长按；只有真实系统输入可以。v1.5.8–v1.5.9 的 power→RECENTS 映射已在 v1.5.10 移除。v1.5.11 **不改变面板的打开方式**，只解决面板已打开后的导航键生效问题，且前提是本机 ADB 已连接。
- MiTV4A 实测：`input keyevent 187` 与 `input keyevent 3 3`（同一 shell 命令内两次 HOME）都能打开 RecentsPanel；两次独立的 HTTP `/key?code=3` 不能，因为间隔超出系统双击判定窗口。
- IME 通道无法产生系统级 `repeatCount`，所以 curl + 时间间隔模拟不出长按手势。
- 基础按键**刻意不依赖无障碍服务**——该服务不稳定，且开机无法可靠自启。

**5. 保活唤醒桥（v1.5.12）**
- MiTV4A 上应用可能处于 `stopped=true` 状态，`BOOT_COMPLETED` 因此到不了静态接收器。Starter 的兜底广播（`ACTION_USER_PRESENT`）被 ROM 拒绝（`Permission Denial: not allowed to send broadcast`）；同时 Starter 的 `findStartableServices()` 会跳过 `AtvService`（`exported=false`）和 `AtvAccessibilityService`（需要 `BIND_ACCESSIBILITY_SERVICE`）。
- v1.5.12 新增 `StarterWakeService`：`exported=true`、无权限、无 intent-filter。Starter 通过 `PackageManager.GET_SERVICES` 发现它，用显式 `ComponentName` 启动；该服务随即按 `BootReceiver` 相同的 intent 契约拉起 `AtvService`，然后自行停止。`BootReceiver` 也改用同一公共方法，两条唤醒路径无法漂移。不启动 Activity，不引入无障碍依赖。

**6. 电源键恢复打开后台面板（v1.5.13）**
- `LocalAdbDriver` 使用的 dadb 会话在 MiTV4A 上无法完成 AUTH（2500 ms 握手超时），TVRemoteIME 的 IME 通道也到不了系统窗口，两者都无法发出 `input keyevent 187`。v1.5.13 恢复 v1.5.9 的做法：AUTO 模式下 `power` 优先调用 `AtvAccessibilityService.openRecents()`（`GLOBAL_ACTION_RECENTS`），服务未开启时回退 HTTP `code=26`。无障碍依赖**仅作用于电源键**，基础键仍 HTTP 优先。

**7. 面板内条件式导航（v1.5.14）**
- 后台面板内 HTTP `/key` 到不了 SystemUI 窗口，本机 ADB 会话亦不可用。v1.5.14 增加的是**条件分支**：仅当检测到面板处于前台时，导航键（up/down/left/right/select/guide/menu/home）才改走 `AtvAccessibilityService.navigateRecents()`，用 `focusSearch` + `ACTION_FOCUS` / `ACTION_CLICK`，menu 用 `GLOBAL_ACTION_BACK`，home 用 `GLOBAL_ACTION_HOME`。v1.5.15 放宽检测：任一 root 含 recents 节点或包名匹配 `systemui`/`recents` 即命中，因为 MiTV4A 在不同 ROM 状态下向无障碍暴露面板焦点的方式不一致。面板之外 HTTP 优先链路保持不变；**全局注入模式从不切换**，因此此前"A11Y 模式吞掉所有按键"的回归不会重现。焦点移动失败时返回 false 并回退原链路。该分支不使用 `input keyevent` 重试，因为应用 UID 没有 `INJECT_EVENTS` 权限。MiTV4A 实测（v1.5.15）：面板内方向键/确定/返回/电源键均生效；home 最初仍走 HTTP `code=3`（无法收起 SystemUI 覆盖层），v1.5.16 修复。

**8. 红外式音量长按重复与 HOME 双击（v1.5.18）**
- 音量长按自动重复：按住音量键（volume_up/volume_down，以及被改作音量的 channel_up/channel_down）时，按红外遥控的节奏重复发送同一命令——首次重复延迟 400 ms，之后每 160 ms 一次。按下边沿取自已送达 `AtvService.onEvent` 的原始 `_hidC` 消息（`_hBtS:1`）；抬起（`_hBtS:2`）取消定时器，正常的 `on_button` → HTTP 分发仍只发出一次按键，因此短按行为完全不变。MiTV4A 实测：按住 2.76 秒产生 15 次重复。重复走的是同一个 `KeyDispatcher.dispatchButton()` 路径，菜单重绑定依然生效。`/dev/input` 为 `root:input 660`，应用 UID 不在 `input` 组，无法通过 raw HID 产生系统级 `repeatCount`——在无 root 条件下，定时重发是唯一可用通道。
- **方向键刻意不纳入长按重复。** MiTV4A 实测（2026-12-01）：Apple 遥控器对方向键（up/down/left/right）即使物理按住，也只发出一对间隔 4–9 ms 的 down/up，没有任何持续的按下状态。源数据里不存在可供识别的"按住"信号，因此接收端任何软件都无法区分方向键长按与单击。这是遥控器固件限制，不是接收端 bug。音量键行为不同，会在整个按住期间保持 DOWN 状态。
- HOME 双击：320 ms 内两次 HOME 抬起调用 `AtvAccessibilityService.openRecents()`（`GLOBAL_ACTION_RECENTS`）并消费第二次按键；单击 HOME 仍发 HTTP `code=3`。重新开启无障碍服务后已在 MiTV4A 上验证成功（该服务可能被 ROM 自行关闭）。服务关闭时该动作返回 false，回退到原有的单击路径。这与电源键复用同一条已验证路径，基础键仍 HTTP 优先，不切换全局注入模式。
- 两个手势全部在 Kotlin 层实现（`GestureController.kt`）；不改 Rust / `.so`，CI 产出的 native 库不受影响。

**9. 长按确定键弹出 MiTV 上下文菜单（v1.5.19）**
- 按住确定键 / DPAD_CENTER / OK（`_hidC:6`）400 ms 后，经 TVRemoteIME 发送 Android MENU（`code=82`），弹出与系统级长按完全相同的上下文菜单（移动 / 移到文件夹 / 从主屏幕隐藏 / 应用信息 / 开机时打开 / 卸载）。按下边沿取自已送达 `AtvService.onEvent` 的原始 `_hidC` 消息（`_hBtS:1`）。由于 `handle_control` 先发 `ControlMessage`、再由 `handle_hid_command` 发 `on_button`，抬起边沿会武装一个一次性抑制：紧随其后的 `on_button("select")` 在 `AtvService.onButton` 中被消费，避免误选菜单中当前高亮的项。短按不会达到 400 ms 阈值、不会被抑制，仍照常分发为 DPAD_CENTER（`code=23`），行为完全不变。
- 为何不用真正的系统长按：反编译 `com.android.tvremoteime` 发现 HTTP 服务暴露 `/key`（down+up）、`/keydown`（仅 ACTION_DOWN）、`/keyup`（仅 ACTION_UP）三个端点，但三者都经 `InputConnection.sendKeyEvent()` 注入，永远到不了 WindowManager 的长按判定器——保持 `/keydown` 1.2 秒或连续 12 次均无法弹出菜单。而普通 `POST /key?code=82` 能精确复现该菜单（三次截图哈希一致）。全程不涉及 ADB、无障碍或 root。
- 范围：仅确定键。播放/暂停键（`_hidC:14`，`play_pause`）保持标准 `KEYCODE_MEDIA_PLAY_PAUSE`（85）映射，不受影响；只有在用户显式把 `menuBindingButton=play_pause` 时才会改发 MENU。方向键长按仍不可行（固件不产生持续 DOWN，见第 8 节）。
- 播放暂停键：默认不映射（`none`），开箱即执行原生播放/暂停（85）。只有在 App 内"设置 Menu 键"中主动选择才会改映射为 MENU。
- 页面标注移植版：主界面在标题同行以小号灰色文字显示"MiTV4A 移植版 <版本号> by wangqifei.eu.org"（无背景块），与上游原版明确区分且不额外占一行。

**10. UI 适配 1920x1080 单屏显示（v1.5.20）**
- 原先移植版标识是独立棕色色块（12dp 内边距 + 12dp 上边距，约 30dp 高），把底部按钮行挤出屏幕，MiTV4A 上需要向下滑动才能看全。现改为与标题同行的小号灰色文字（`#8E7C6E`，13sp），彻底去掉额外占行。
- 压缩纵向节奏以适配 1920x1080 / density 320 的单屏：外边距 28→22dp、卡片内边距 20→18dp、卡片上边距 18→14dp、文本行间距 8–10→6–8dp。两行按钮与全部状态文字现在无需滑动即可完整显示。
- 针对电视观看距离略微放大字号（标题 28→30sp、PIN 24→26sp、状态行 14–16→15–17sp、按钮 15sp），在 540dp 可视高度内保持可读性。

**11. 系统「安装确认」弹窗遥控支持（v1.5.21）**
- MiTV4A 的 adb 安装确认弹窗是 `system_server` 的 TYPE_PHONE 窗口（`package=android`，uid 1000），带 `FLAG_ALT_FOCUSABLE_IM | FLAG_LOCAL_FOCUS_MODE`。TVRemoteIME 的 IME 通道无法绑定，HTTP `/key` 被静默忽略（已实测）。
- 检测到该弹窗时，AUTO 模式将方向 / 确定 / 菜单键改为无障碍 `focusSearch` + `ACTION_CLICK`（本地 ADB `input keyevent` 作为兜底）：方向键在「确定 / 取消 / 应用到全部」间移动焦点，确定键点击当前焦点，菜单键点击「取消」。仅转译用户显式按键，绝不自动批准安装。

### 版本历史（分支）

| 版本 | commit | 摘要 |
| :--- | :--- | :--- |
| v1.4.0 | `8c0d921` | mDNS 发现 + logcat 诊断 |
| v1.5.0 | `f63242c` | 配对修复：稳定密钥、Apple OPACK 整数 |
| v1.5.1 | `d73eb46` | 干净的 1.5 基底 + 5 个按键静态映射 |
| v1.5.2 | `83f8c10` | HTTP 优先分发，避免 ADB 探测阻塞 JNI 回调 |
| v1.5.3 | `23f7386` | ADB 握手 ANR 修复；复用 PC 已授权密钥对 |
| v1.5.4 | `b2ab935` | 从 `/data/local/tmp` 读取 ADB 密钥对 |
| v1.5.5 | `1b6a9a7` | 隔离 `:atv` 进程 + 内嵌配置面板（进程拆分后续回退） |
| — | `59782cb` | CI 内使用 release keystore 签名 |
| v1.5.6 | `f73b22e` | 从 `onAudio` 注入音量/静音（已被取代） |
| v1.5.7 | `d571898`, `87fedaf` | 修复静音双重注入；CH±→24/25；顶部 Menu→82、返回→4 |
| v1.5.8 | `2d264b9` | power→RECENTS（v1.5.10 已移除） |
| v1.5.9 | `fa05fda` | AtvService 合并回主进程 |
| v1.5.10 | `2f2c9e1` | 移除 power→RECENTS；稳定版本 |
| v1.5.11 | `8a441cd` | 导航键改走本机 ADB，使 RecentsPanel 内按键生效 |
| v1.5.12 | `caa65fa` | 新增导出唤醒服务，供 Starter 保活拉起 AtvService |
| v1.5.13 | `fae8014` | 通过无障碍恢复电源键打开后台面板 |
| v1.5.14 | `88c7688` | 后台面板内条件式无障碍焦点导航 |
| v1.5.15 | `376d9c4` | 放宽面板检测：recents 节点或包名匹配任一命中即可 |
| v1.5.16 | `fc5dfb7` | 面板内 HOME 改走 `GLOBAL_ACTION_HOME` 以收起 SystemUI 覆盖层 |
| v1.5.17 | `afcbb1f` | 方向键/音量键红外式长按重复；双击 HOME 打开后台面板 |
| v1.5.18 | `ffa2c58` | 长按重复仅限音量键（方向键无持续 DOWN）；记录双击 HOME 验证结果 |
| v1.5.19 | `50e845e` | 长按确定键弹出上下文菜单；App 页面标注移植版；播放暂停键恢复原本功能 |
| v1.5.20 | `20da223` | 弱化移植版标识并与标题同行；压缩布局适配 1920x1080 单屏 |
| v1.5.21 | — | 系统「安装确认」弹窗无障碍遥控（FLAG_ALT_FOCUSABLE_IM 屏蔽 IME） |
| v1.5.22 | — | 重写 MainActivity 为亮色 Google TV 风格：4 图标按钮（焦点浮出文字）、通道状态卡、D-pad 可聚焦事件日志 |
| v1.5.23 | — | 9978 端口主动探测 HTTP/IME 状态并显示安装提示；Google TV 10-foot 字号放大与说明精简；透明图标 + 红色焦点态、新增「帮助与关于」浮层；日志 OK 查看完整记录、硬件遥控器默认就绪；ADB 状态探测与首键重放；启动/唤醒各探测一次以降低资源占用；CI 自动发布签名 APK 到 GitHub Release |

---

## 兼容性

| | 支持范围 | 说明 |
| :--- | :--- | :--- |
| **遥控端** | 控制中心带原生 **Apple TV 遥控器**的 iPhone / iPad | 手机侧无需安装任何 App |
| **macOS 被控端** | Apple Silicon 与 Intel Mac（菜单栏 App + CLI） | 需授予「辅助功能」权限 |
| **Android 被控端** | Android TV、Google TV、电视盒子、模拟器 | 需开启网络 ADB，见[功能限制](#功能限制) |
| **网络** | 遥控端与被控端处于同一局域网 | 需关闭 AP 隔离 / 访客网络 |

**已测试机型** <!-- TODO: 补充你的真实测试矩阵，例如 iOS 17.x / macOS 14 (Apple Silicon) / 索尼 Bravia Google TV、小米盒子、模拟器 API 30 -->：

- iOS / iPadOS：_待补充_
- macOS：_待补充_
- Android TV 设备：_待补充_

### 功能限制

- **Android TV 必须开启网络 ADB。** Android 禁止普通应用向其它 App 注入方向键 / 确认键，因此按键注入依赖本地 ADB 通道；无障碍服务仅作兜底，并负责全局返回 / 主页动作。完整步骤见 [Android TV 前置要求](#android-tv)。
- **配对使用固定 PIN。** iPhone 提示输入配对码时，输入 **`1111`** 即可。
- macOS 版使用自签名证书签名，首次启动 Gatekeeper 会告警，见 [macOS 前置要求](#macos)。

---

## 快速上手

1. 从[下载](#下载)获取 DMG（Mac）或 APK（Android TV）并安装。
2. **让 iPhone 与被控端接入同一 Wi-Fi**（关闭 AP 隔离）。
3. **授予权限**——macOS 授予辅助功能；Android TV 开启网络 ADB 并在弹窗中点「始终允许」。详见下文。
4. **打开控制中心找到遥控器**：
   - 屏幕右上角向下滑动呼出**控制中心**，点击红圈标记的 **Apple TV 遥控器** 图标。
   - *(若控制中心未显示该图标，去 iOS **设置 → 控制中心**，在「更多控制」中添加「Apple TV 遥控器」即可)*。
   - 顶部选择你的目标设备，提示配对码时输入 **`1111`** 即可开始使用。

### macOS

安装后 macOS Gatekeeper 会拦截自签名应用，放行一次即可：

```bash
# 方式 A（推荐）：信任项目内置证书
./scripts/import_certificate.sh Corvo_Development.p12

# 方式 B：移除隔离属性
xattr -dr com.apple.quarantine /Applications/AppleTVRemote.app
```

然后授予 **系统设置 → 隐私与安全性 → 辅助功能 → AppleTVRemote**（用命令行调试则勾选终端）。启动应用后即可通过菜单栏图标使用。

### Windows

解压下载的 `AppleTVRemote-windows-x86_64.zip`（或直接运行 `AppleTVRemote-windows-x86_64.exe`）即可（无需额外权限）：程序直接在后台以系统托盘图标形式运行（不占用终端窗口），并自动在浏览器打开 Web 控制台（`http://127.0.0.1:8765`），可在其中切换触控板模式 / 调整速度。首次运行时请在 Windows 防火墙弹窗中**允许专用网络访问**，否则 iPhone 无法发现设备。

> 已支持：系统托盘右键菜单（启停模拟服务、切换触控板模式、开机自启、查看日志、退出）、方向键 / 确认 / 返回 (Esc)、鼠标光标与点击、播放暂停（双击下一曲、三击上一曲）、音量 / 静音、电源键关闭/唤醒显示器。

### Android TV

1. **开启开发者选项**：系统设置 → 关于 → 连续点击**内部版本号** 7 次。
2. **开启 USB 调试与网络调试**：系统设置 → 系统 → 开发者选项。
3. 安装并启动 APK。首次运行会弹出 Android 安全对话框——用电视遥控器勾选**「始终允许来自此计算机」**并点**允许**。（点拒绝会导致 `Unauthorized`，遥控失效。）
4. *（可选兜底）*开启无障碍服务：主界面 → **ACCESSIBILITY SETTINGS** → 找到 **Apple TV Remote Receiver** → 打开。

> **为什么需要 ADB？** Android 禁止普通应用向第三方影视 App 注入全局方向键 / 确认键。内置的 `dadb` 驱动连接 `127.0.0.1:5555`，直接派发 Linux keycode（本地回环实测 <8 ms）。无障碍服务无法独立完成这件事，只能作兜底与全局返回 / 主页动作。

---

## 按键与手势映射

| Apple TV 遥控器动作 | Android TV | macOS |
| :--- | :--- | :--- |
| **滑动（方向模式）** | `KEYCODE_DPAD_UP/DOWN/LEFT/RIGHT` | 方向键 `↑ ↓ ← →` |
| **滑动（鼠标模式）** | 触摸拖拽 / 光标 | `CGEvent` 平滑光标 |
| **轻触 / SELECT** | `KEYCODE_DPAD_CENTER` | 回车 / 鼠标左键 |
| **返回（`<`）** | `GLOBAL_ACTION_BACK` | `Escape` |
| **电视 / Home** | `GLOBAL_ACTION_HOME` | 桌面 / 可自定义 |
| **单击 ⏯** | `KEYCODE_MEDIA_PLAY_PAUSE` | 播放 / 暂停（`NX_KEYTYPE_PLAY`） |
| **双击 ⏯** | 下一集 / 快进 | 下一曲（⏭） |
| **三击 ⏯** | 上一集 / 快退 | 上一曲（⏮） |
| **音量 +/-** | `KEYCODE_VOLUME_UP/DOWN` | 主音量 + 原生 HUD |
| **静音** | `KEYCODE_VOLUME_MUTE` | 系统静音 |
| **侧边 Siri 键** | 语音搜索（`KEYCODE_SEARCH`） | 切换 光标 ⇄ 方向键 / Siri |
| **电源** | `GLOBAL_ACTION_POWER_DIALOG` | 屏幕睡眠 / 唤醒 |

---

## 从源码构建

```bash
# macOS —— 打包独立 DMG
./scripts/build_dmg.sh
# → build/AppleTVRemote-arm64.dmg，拖入 /Applications

# Android TV —— 编译并安装 APK
./scripts/build_android.sh
adb install -r android-tv/app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.corvofeng.fakeatv/.MainActivity
```

---

<details>
<summary><h2 style="display:inline">开发者文档与实现原理</h2></summary>

### Android 模拟器桥接

在 Android Studio 的 Android TV AVD 中测试时使用（物理设备无法发现模拟器隔离的 NAT 子网 `10.0.2.15`）：

```bash
# 1. 启动 Android TV AVD（API 30+），用 adb devices 确认
# 2. 安装接收端
./scripts/build_android.sh
adb -s emulator-5554 install -r android-tv/app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 shell am start -n com.corvofeng.fakeatv/.MainActivity

# 3. 启动桥接守护进程
python3 scripts/bridge_emulator.py start        # 或 start -f（前台实时日志）
python3 scripts/bridge_emulator.py status       # 端口转发与 mDNS 状态
python3 scripts/bridge_emulator.py logs -f      # 跟踪日志
python3 scripts/bridge_emulator.py stop         # 停止
```

随后在 iPhone → 控制中心 → Apple TV 遥控器 → 选择 **`Android TV Emulator`** → 输入 PIN `1111`。

桥接通过 `adb forward` 透传 `49152/49153/49154` 端口，并把 Bonjour 记录（`_mediaremotetv._tcp`、`_companion-link._tcp`）代理广播到物理 Wi-Fi，因此 iPhone 连接宿主机后会被透明路由到模拟器。

![模拟器桥接工作流](docs/images/zh/emulator_operation_flow.svg)

### macOS Web 控制面板（端口 8765）

启动守护进程或菜单栏 App 后，浏览器访问 **`http://127.0.0.1:8765`**：

![macOS Web Inspector](docs/images/zh/mac_browser_inspector.png)

- 实时触摸矢量画布：手指坐标、手势阶段（`Began`/`Moved`/`Ended`）、速度矢量与方向判定。
- 网页端虚拟遥控器，无需拿手机即可触发 Mac / 电视响应。
- 动力学预设：`0.5x 精准`、`1.0x 标准`、`1.5x 快速`、`2.2x 极速大屏`。
- 已连接设备信息与实时音量遥测。

### macOS 宿主诊断（端口 8766）

访问 **`http://127.0.0.1:8766`** 查看进程健康、端口绑定与实时协议握手：

![macOS 宿主诊断](docs/images/zh/mac_debug_web_page.png)

- 会话跟踪：Companion 客户端接入、SRP 认证、MRP 加密信道建立。
- 进程遥测：核心 API（`8765`）、Web 调试（`8766`）、MediaRemote（`49152`）、后台 PID、日志过滤、重启控制。

### 触摸板手势与焦点累加

Companion Link 协议以高频流式发送增量坐标。`atv-core` 将其转换为网格焦点移动（Android TV）或带加速度的光标位移（macOS）：

![手势与页面移动流程](docs/images/zh/page_navigation_movement.svg)

1. **增量累加器**——聚合微位移，抑制抖动与误触。
2. **方向死区**——判定水平 / 垂直意图，过滤对角噪声。
3. **平台分发**——Android TV 触发 `KEYCODE_DPAD_*`；macOS 按速度计算加速度曲线并通过 `CGEvent` 派发。

### 驱动调度层级

![驱动层级与权限](docs/images/zh/prerequisites_and_permissions.svg)

- **Android**——首选：`dadb` 回环连接 `127.0.0.1:5555` 直接派发 keycode；兜底：无障碍服务处理全局窗体动作。
- **macOS**——辅助功能 API（`CGEvent`）驱动光标 / 键盘；CoreAudio / MediaRemote 联动硬件音量与媒体 HUD。

### Android TV 看板与配置

| 主仪表板 | 按键注入模式 | Menu 键映射 |
| :---: | :---: | :---: |
| ![主界面](docs/images/zh/android_tv_main_screen_ready.png) | ![注入模式](docs/images/zh/android_tv_injection_mode_dialog.png) | ![Menu 键绑定](docs/images/zh/android_tv_menu_binding_dialog.png) |

- **驱动健康状态**：`/dev/input/event*`、本地 `dadb`（`127.0.0.1:5555`）、`AtvAccessibilityService`。
- **注入策略**：*仅本地 ADB*、*仅无障碍*、*ADB 优先（无障碍兜底）*、*硬件优先*。
- **Menu 键重映射**：将 播放/暂停、Home 或 静音 映射为 `KEYCODE_MENU`，适配老电视应用。

**无障碍设置界面：**

| 服务列表 | 授权确认 | 就绪状态 |
| :---: | :---: | :---: |
| ![服务列表](docs/images/zh/android_tv_accessibility_service_list.png) | ![授权确认](docs/images/zh/android_tv_permission_dialog.png) | ![就绪](docs/images/zh/android_tv_main_screen_ready.png) |

</details>

---

## 常见问题排查（FAQ）

**控制中心找不到设备？**
1. 确认 iPhone 与被控端在同一 Wi-Fi 子网（关闭 AP 隔离 / 访客模式）。
2. macOS 上运行 `dns-sd -B _mediaremotetv._tcp` 检查 Bonjour 广播。
3. 模拟器场景检查桥接：`python3 scripts/bridge_emulator.py status`。

**电视按键无反应 / ADB 连接失败？**
1. 确认开发者选项里「网络调试」与「USB 调试」已开启（MiTV4A 部分固件重启后会关闭，需重新开启）。
2. 从电脑执行 `adb connect <电视IP>:5555`，电视弹出 RSA 指纹授权框时勾选**「始终允许」**并点**允许**。这一步会把电脑的公钥写入电视 `/data/misc/adb/adb_keys`。
3. 把电脑这把**已获信任**的密钥对推送到应用可读目录（关键：应用自生成密钥不在信任列表里，AUTH 握手会超时）：
   ```bash
   adb push ~/.android/adbkey     /data/local/tmp/fakeatv-adb/adbkey
   adb push ~/.android/adbkey.pub /data/local/tmp/fakeatv-adb/adbkey.pub
   adb shell chmod 644 /data/local/tmp/fakeatv-adb/adbkey /data/local/tmp/fakeatv-adb/adbkey.pub
   ```
   （`/data/local/tmp/fakeatv-adb` 下 push 得到 `0644 shell:shell`，应用 UID 可直接读取；`/sdcard/Download` 下 FUSE 强制 `0660 root:sdcard_rw`，`chmod` 无效会 EACCES。）
4. 重启应用（或切到 ADB 注入模式），logcat 出现 `Using public-directory ADB keypair ...` 与 `Successfully connected to local ADB daemon!` 即表示 ADB 通道就绪。

> **注意：iPhone 遥控本身不依赖 ADB。** 控制中心 → Apple TV 遥控器走的是接收端 → `TVRemoteIME` 的 `127.0.0.1:9978/key`（HTTP/IME 通道），装好并开启 TVRemoteIME 即可遥控。ADB 通道只用于 IME 触达不了的系统窗口（安装确认弹窗、后台面板）与鼠标光标手势。

**Android TV 找不到无障碍设置？**
部分定制系统隐藏了该菜单。使用应用内的「ACCESSIBILITY SETTINGS」弹窗，或执行：
```bash
adb shell settings put secure enabled_accessibility_services com.corvofeng.fakeatv/.AtvAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

**macOS 提示应用损坏 / 来自不受信任的开发者？**
```bash
xattr -dr com.apple.quarantine /Applications/AppleTVRemote.app
# 或信任内置证书：
./scripts/import_certificate.sh Corvo_Development.p12
```

---

## 许可证

MIT。仅供技术学习与局域网设备互通研究使用。
