# Android 语音接入（fork）

> 描述当前实现；真机验证结果见 `PROGRESS.md` 流水，未验证项以账本为准。

## 生命周期

| 状态 | 触发 | 视频 | 麦克风 | 语音连接 | 同步行为 |
|---|---|---|---|---|---|
| `NORMAL` | 默认 | 正常 | 随时可开（耳机/外放均可） | 连接 | 现有 `hello` / `sync` |
| `BACKGROUND_LOCAL_PAUSE` | `onStop` | 本地暂停，不广播 | 关闭 | 断开 | 停发心跳位置，不发 `pause` |
| `NORMAL`（回前台待选） | `onStart` | 保持本机暂停 | 回 `NORMAL` 后可开 | 重连 | 只缓存远端快照；用户选「复位」或「跟随」前不应用播放、seek 与纠偏 |

语音模式由 `hello` 是否同时含 `voiceUrl` 与 `voiceToken` 判定；未配置语音时保持上游原有行为；配置语音后，是否启用语音都不改变「切后台本地暂停」的同步规则，只有语音连接本身随配置断开或重连。

## 检测方式

- 可见性用 `onStart` / `onStop`；焦点变化用 `onPause` / `onResume`。
- 分屏焦点在 API 29+ 用 `onTopResumedActivityChanged` 判断顶层 resumed；API 24–28 用 `onPause` / `onResume` 兜底。
- `isInMultiWindowMode()`（API 24+）只用于区分是否处于分屏；需要时监听 `onMultiWindowModeChanged()`。
- 锁屏通常触发 `onStop`；若厂商不触发，用 `ACTION_SCREEN_OFF` 兜底关闭麦克风并断开。
- 进程被系统回收时，保存服务器、房间码、昵称；回前台重新 `join` 获取新 token。
- 分屏失去焦点只关麦，保持视频和远端音频；不要仅凭 `onPause` 判断已经切到后台。

## 耳机、外放与权限

- 用 `AudioManager` 输出设备和 `AudioDeviceCallback` 判断有线/蓝牙/USB 耳机；扬声器和听筒不算耳机。
- 语音不再要求戴耳机：`LiveKit` 的 `AudioSwitch` 默认按「蓝牙 → 有线 → 外放 → 听筒」选设备，未接耳机时直接走外放；回声消除由 WebRTC 音频处理链路承担。
- 插拔耳机只在界面提示「已切换到耳机 / 外放」，**不中断语音、不重连**；需要安静时用「静音对方」按钮，而不是靠拔耳机。
- 耳机提示只用于降级说明：外放时如果对方反馈回声，建议戴耳机或把音量调低。
- 权限被拒或麦克风被其他应用占用时，仍可收听，播放同步不受影响。
- Manifest 只加 `RECORD_AUDIO`；若 SDK 明确要求再加 `MODIFY_AUDIO_SETTINGS`。第一版不做前台 Service，不加 `POST_NOTIFICATIONS` / `FOREGROUND_SERVICE_MICROPHONE`。
- T3 先固定 LiveKit Android SDK 版本，用最小连接/发布/订阅代码验证 minSdk 24 / SDK 34 / Gradle 8.7 / JDK 17 可构建，再改播放 UI。

## 静音对方语音（本机）

- 控制层新增独立按钮：麦克风键管「我说的话」，喇叭键管「我听不听对方」。
- 实现为 `RemoteAudioTrack.setVolume(0.0)`（恢复为 `1.0`），只改本机播放增益：不取消订阅、不退房、不向对方或服务器发送任何消息。
- 新订阅、重连、耳机切换后都会重新套用当前静音状态，避免恢复连接时声音突然外放。
- 静音状态在本次房间会话内保持；退房或重进房间时复位为「不静音」。

## 本地暂停与主动暂停

- 用户点暂停：仍发送 `pause`，全房间暂停；现有协议语义不变。
- 切后台自动暂停：只暂停本机，保留 SyncWatch 信令连接，不发送 `pause`；显式抑制 `onLocalPause` 广播；可发一次 `memberState=paused`，随后停发心跳位置。
- 回前台不自动播放：先按房间快照对齐本机；房间仍在切出位置且暂停时只提示按播放。
- 需要选择时，在进度条下方固定显示「复位到切出点」与「跟随房间」，直到用户选择；等待期间收到 `sync` 只更新房间状态，不自动 seek/play。
- 「复位」发送房间级 `pause` 并退回切出点；「跟随」只对齐本机，房间播放则本机播放、房间暂停则本机保持暂停，不把全房间拉回旧进度。

## 音频焦点

- 影片播放和语音都受 Android 音频焦点约束；另一个 App 播放媒体时，系统可能压低或暂停其中一个。
- T3 请求音频焦点并处理丢失/恢复；T4 记录分屏与音频焦点冲突的真机结果。

## 后续后台语音

- 当前版本不做后台语音；`onStop` 直接断开，不需要前台 Service。
- 后续若要做后台收听：把语音会话从 Activity 抽成独立控制器，再包进前台 Service；协议与服务端已支持，不需要改 `voiceUrl` / `voiceToken`。
