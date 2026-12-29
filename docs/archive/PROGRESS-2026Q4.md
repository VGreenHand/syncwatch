> **[历史流水]** 记录当时做了什么，可查证；开工依据见主账本与文档权威图。

## 12. 交接流水（归档：12.1–12.43）

### 12.21 — 2026-11-11 停服演练通过，T1 仅剩告警

- 类型：演练
- 状态：🚧 实现中（等待告警设置）
- 内容：执行 `docker compose stop` 停掉 LiveKit 后，`docker ps` 仅剩 `syncwatch`（`Up 5 days (healthy)`），`8995` 仍在 `0.0.0.0` 与 `[::]` 监听；随后 `docker compose start` 恢复，`deploy.sh --check` 重新出现容器运行、三端口监听、HTTP 200、`.env` 完整的 PASS。
- 证据：`docker compose stop` 输出 `syncwatch-livekit Stopped`；`docker ps` 仅剩 `syncwatch`；`ss -lnt` 显示 8995；恢复后 `--check` 全 PASS（镜像 digest `sha256:0e20c255…`，服务端 `1.13.11`）。
- 遗留：停服窗口内未用客户端实测播放同步（容器与端口隔离已验证，播放同步留 T4）；临时告警未设置；手机型号/系统/浏览器待补。
- 决策：告警设置完成后 T1 置 🔶 待验收。

### 12.22 — 2026-11-11 T1 收尾并验收通过（告警豁免）

- 类型：收尾
- 状态：✅ 已验收（维护者 2026-11-11）
- 内容：T1 部署、公网 TCP、440 Hz 音频验收、停服隔离与恢复自检均通过；维护者明确决定暂不设置临时流量/费用告警，按已接受风险记录，不阻塞 T1 收尾。T1 置 🔶 待验收。
- 证据：流水 12.18–12.21；`PROGRESS.md` §9 告警豁免条目；未记录公网 IP、密钥或 token。提交 `37a6234`（`feat(v0.6): T1 LiveKit 部署与音频验收`），已推送 `fork/feat/android-voice`（`32ff2fe..37a6234`）。
- 遗留：UDP 7882 与 TCP 7881 的实际选中路径未单独确认；停服窗口内未用客户端实测播放同步（留 T4）；手机型号/系统/浏览器待补。
- 决策：维护者验收通过 T1，告警豁免维持；下一任务 T2 服务端下发 token。阶段检查点 commit + push 到 `fork/feat/android-voice`，维护者已授权。

### 12.23 — 2026-11-11 T2 服务端下发 token 本地实现完成

- 类型：实现
- 状态：✅ 已验收
- 内容：`server/main.go` 在成员成功加入后签发 6 小时 LiveKit HS256 JWT，随 `hello` 下发 `voiceUrl` / `voiceToken`；三项 `LIVEKIT_*` 完整且 URL 为 `ws://` 或 `wss://` 才启用，缺任一项或 URL 非法时两个字段都不下发，普通入房不受影响。token 权限固定为指定房间、麦克风发布与订阅，`canPublishData`、管理员、建房、录制均为 false。`server/docker-compose.yml` 接入三项环境变量，`server/.env.example` 与 fork 文档补充注入和验收口径；`tools/sim` 增加 claims 解码、长度输出与本地 HS256 校验，不输出 token 本体。
- 证据：临时 Go 1.22.12 工具链下 `go build` 服务端、`tools/sim`、`tools/ctl` 通过，`gofmt` 与 `git diff --check` 通过。本地完整配置启动日志 `[voice] token issuance enabled`；`hello` 输出 `voiceUrl=ws://127.0.0.1:7880 tokenLen=476 sig=ok alg=HS256 sub=Alice#99cc name=Alice room=TEST01 ttl=6h0m0s join=true publish=true sources=[microphone] subscribe=true data=false admin=false create=false record=false recorder=false`。逐项缺少 `LIVEKIT_URL` / `LIVEKIT_API_KEY` / `LIVEKIT_API_SECRET` 及非法 URL 时均为 `voice=off` 且入房正常；`tools/ctl` 作为不解析语音字段的客户端成功入房并发送 `play`；同一昵称两次 join 得到不同后缀 `Alice#6731` / `Alice#545e`。并发复测：Alice 15:36:14 入房、Bob 15:36:15 加入后 `members=2`，A 收到 `play` / `pause` / `seek` 的 `sync` 广播；`hello` 继承既有房间 `pos=200.0 created=false`，token 为 `Alice#e2ee`、`sig=ok`、`ttl=6h0m0s`。2026-11-11 17:00–17:01 在服务器创建隔离副本，镜像 `syncwatch:t2-test`、容器 `syncwatch-t2-test`、仅绑定 `127.0.0.1:18995`；日志 `[voice] token issuance enabled`，容器环境变量名计数 3，健康检查 200。经临时 SSH 隧道跑 A/B：`voiceUrl` 存在，`tokenLen=509`、`sig=ok`、`alg=HS256`、`room=T2TEST`、`ttl=6h0m0s`，权限矩阵全通过；Bob 的 `play` / `pause` / `seek` 均广播给 Alice。测试期间生产 `syncwatch` 保持 healthy、8995 仍监听、健康接口 200；测试容器、镜像和目录已清理。提交 `0c146b6` 已 push 至 `fork/feat/android-voice`。
- 遗留：T2 尚未更新生产部署；Windows 控制台/GUI/Android 旧客户端未实际入房（仅源码与 `tools/ctl` 兼容验证）；签发失败路径未强制触发；token 被 LiveKit 实际接受留给 T3/T4。
- 决策：维护者 2026-11-11 确认 T2 验收通过，状态翻为 ✅，并批准提交/推送；T2 不依赖生产部署。下一步先做 T3.0 最小客户端验卡，再进入 T3 Android 接入；生产部署仍待维护者决定。

### 12.24 — 2026-11-12 T3 Android 语音接入实现完成

- 类型：实现
- 状态：🔶 待验收
- 内容：Android 依赖固定 `io.livekit:livekit-android:2.30.0` 与 `kotlinx-coroutines-android:1.8.1`；`settings.gradle` 增加 JitPack（LiveKit 的 `audioswitch` 依赖只发布在 JitPack）。新增 `VoiceClient.kt` 封装连接/断开、麦克风开关与远端音轨事件，旧连接取消后不再回调，避免重连串扰。`SyncEngine` 在 `hello` 同时含 `voiceUrl`/`voiceToken` 时回调语音配置；新增 `syncSuspended`：后台本地暂停与回前台待对齐期间不应用远端 `play`/`seek`/`forceSeek`、停止位置心跳，并抑制本地 play/pause/倍速/缓冲广播。`MainActivity` 实现 `NORMAL → BACKGROUND_LOCAL_PAUSE → FOREGROUND_PENDING_ALIGN → NORMAL` 三态：`onStop` 本地暂停、断开 LiveKit、保留信令并只发一次 `memberState=paused`；`onStart` 保持暂停并重连语音；手动 seek 后解除待对齐并恢复心跳；API 29+ 用 `onTopResumedActivityChanged`、API 24–28 用 `onPause` + `isInMultiWindowMode()` 兜底关麦；`AudioDeviceCallback` 检测有线/蓝牙/USB 耳机，拔耳机立即关麦；无耳机、权限拒绝或麦克风占用只禁用发言并提示，仍可收听。控制层底部新增麦克风按钮与开/关图标。Manifest 只新增 `RECORD_AUDIO`，并移除 LiveKit 合并的 `CAMERA`/`FOREGROUND_SERVICE*`，保留 `camera required=false` 特性声明。
- 证据：`android/build-apk.bat` 构建成功，产物 `dist/一起看-android-v0.5.2-ui.apk` 63,787,395 字节；`aapt dump permissions` 显示 `INTERNET`、`ACCESS_NETWORK_STATE`、`WAKE_LOCK`、`RECORD_AUDIO`、`BLUETOOTH`（maxSdk 30）、`MODIFY_AUDIO_SETTINGS`，无 `CAMERA`/`FOREGROUND_SERVICE*`。`testDebugUnitTest` 与 `lintDebug` 均 BUILD SUCCESSFUL；Lint 仅剩既有警告（方向锁定、SetTextI18n、旧 API 等）。`adb devices` 为空，未做真机安装或运行。LiveKit 2.30.0 于 2026-11-02 发布，AAR `minSdkVersion=21`、`minCompileSdk=1`，运行时 Kotlin 1.9.25，与现用 minSdk 24 / compileSdk 34 / Gradle 8.7 / JDK 17 兼容。
- 遗留：所有真机行为未验证——进房听远端、切后台不广播、回前台待对齐、分屏关麦、拔耳机关麦、无语音配置回归、蓝牙/USB 耳机路由、权限拒绝与麦克风占用路径；token 被 LiveKit 实际接受、LiveKit SDK 2.30.0 与服务器 `v1.13.11` 的实际兼容性也待 T4。窄竞态：若在 `hello` 到达前立即切后台，仍会走旧逻辑广播一次 `pause`，未处理。T3 改动尚未提交。
- 决策：无新增决策；等待维护者用真机按 T3 完成标准验收，通过后再进入 T4。

### 12.25 — 2026-11-12 T3 真机部分验收（单机）

- 类型：验证
- 状态：🔶 待验收
- 内容：生产 `syncwatch` 更新到 T2 代码并注入 `LIVEKIT_*`（回滚镜像 `syncwatch:pre-t3`，源码备份 `server.bak-20261112`）；`tools/sim` 探针确认 `hello` 下发 `voiceUrl=ws://<公网IP>:7880`、token 500 字符、TTL `6h0m0s`、仅麦克风发布/音频订阅。真机 `nubia NX799J`（Android 16 / API 36）安装 T3 APK：语音按钮出现且可开/关；切后台再回前台提示「已回到前台，拖动进度条对齐后再继续播放」；断开耳机后点麦克风提示「请先连接耳机再开麦，避免回声」。LiveKit 日志显示 `Tester#a5e6` 以 Android SDK 2.30.0 / Android 16 / NX799J 入房并发布音频轨，会话 2m4.7s，以 `CLIENT_REQUEST_LEAVE` 正常结束，证明 token 被服务端接受、麦克风发布链路打通。
- 证据：服务器 `syncwatch` 日志 11:39:48 `[voice] token issuance enabled`，11:56–11:59 `Tester` 入房与 `seek`/`play`/`pause`；LiveKit 日志 11:59:21–12:01:25 音频轨统计与 participant closing（`sdk=ANDROID version=2.30.0 osVersion=16 deviceModel=nubia NX799J`）；用户 2026-11-12 实机回报。提交 `f240827` 于 2026-11-13 push 至 `fork/feat/android-voice`。
- 遗留：未验证远端 440Hz 接收、开麦时拔耳机自动关麦、回前台后播放拦截、后台不广播 `pause` 的时间点对照；分屏会退出房间（疑为多窗口配置变更导致 Activity 重建），维护者决定接受现状并搁置；LiveKit 日志出现 clock skew / jitter 警告，T4 需复测；无语音配置回归已在更新生产前验证通过。
- 决策：分屏检测搁置，不作为 T3 阻塞项；T3 仍为 🔶 待验收，核心「听到远端」与后台广播行为补验后转 ✅。

### 12.1 — 2026-11-10 建立会话交接账本

- 类型：流程 / 文档
- 状态：✅ 已验收（维护者，2026-11-10）
- 内容：新增 §0 入口节、§7 任务状态总表、§12 流水；安装 `session-handover` 与 `ledger-rotation`；新增仓库级 `AGENTS.md`，并按 `karpathy-guidelines` 补「代码变更纪律」。
- 证据：本条所在收尾 commit（`git log -1 -- PROGRESS.md`）；ADR、`AGENTS.md`、`.agents/skills` 一并入库。
- 决策：账本固定为 `PROGRESS.md`；流水前缀 `### 12.`；轮转阈值 40 条或 60 KB，保留最近约 20 条。

### 12.2 — 2026-11-10 明确 fork 边界与上游合并策略

- 类型：范围 / 流程
- 状态：✅ 已验收（维护者，2026-11-10）
- 内容：语音仅作为 fork 扩展；不改变上游 README 红线、`docs/01` 范围与版本路线图；未配置 LiveKit 时行为与上游一致；ADR 保持 `Proposed`，上游合并前由主项目维护者确认。
- 证据：`docs/adr/0001-android-voice-chat.md` 标题/状态/适用范围/决策 1；`PROGRESS.md` §0、§1、§3。
- 决策：T1–T4 在 fork 验证；验证后从 fork 向 `origin/main` 提 PR；当前无上游写权限，合并由主项目维护者执行；PR 只带语音代码与必要文档，不带 `AGENTS.md`、`.agents/`、`PROGRESS.md`。

### 12.3 — 2026-11-10 建立 fork 语音文档目录

- 类型：文档
- 状态：✅ 已验收（维护者，2026-11-10）
- 内容：新增 `GLOSSARY.md` 术语表与 `docs/branches/android-voice/README.md`；语音文档只写 fork 目录；上游 `README.md`、`docs/01`、`docs/02`、`docs/03`、`docs/05` 原文不动；T5 改为补 fork 文档。
- 证据：`GLOSSARY.md`；`docs/branches/android-voice/README.md`；`PROGRESS.md` §0、§7、§11。
- 决策：PR 被上游接受前不回填上游文档。

### 12.4 — 2026-11-10 明确 hello 下发 voiceUrl 与 voiceToken

- 类型：设计 / 协议
- 状态：✅ 已验收（维护者，2026-11-10）
- 内容：`hello` 同时下发 `voiceUrl` 与 `voiceToken`；两者仅在 LiveKit 三个环境变量齐全时出现，缺一不下发；URL 非秘密，token 为 bearer 凭证。
- 证据：`docs/adr/0001-android-voice-chat.md` 决策 4；`docs/branches/android-voice/02-voice-protocol.md`；`PROGRESS.md` §3、§7、§8。
- 决策：客户端用 `voiceUrl` 连接 LiveKit，不再从信令地址硬编码推导。

### 12.5 — 2026-11-10 语音 identity 改为昵称 + 会话后缀

- 类型：设计
- 状态：✅ 已验收（维护者，2026-11-10）
- 内容：LiveKit identity 不再直接使用昵称，改为「昵称 + 每次 join 生成的短后缀」；界面仍显示昵称。避免断线重连或昵称释放后与旧 LiveKit 连接冲突。
- 证据：`docs/adr/0001-android-voice-chat.md` 决策 3；`docs/branches/android-voice/02-voice-protocol.md` token 约束；`PROGRESS.md` §3、T2 完成标准。
- 决策：后缀只影响 LiveKit 内部身份，不改变用户可见昵称；每次 join 重新生成。

### 12.6 — 2026-11-10 确认仅两人私有使用与 6 小时 token

- 类型：范围 / 安全
- 状态：✅ 已验收（维护者，2026-11-10）
- 内容：暂不对外服务，仅两人私有使用；6 小时 token 覆盖一两集电视剧或一部电影；接受泄露后最长 6 小时被冒用的风险。
- 证据：`docs/adr/0001-android-voice-chat.md` 产品约束、决策 4、风险表；`docs/branches/android-voice/02-voice-protocol.md` 安全边界；`PROGRESS.md` §3、§9。
- 决策：对外服务前必须加 TLS，并重新评估 TTL、房间码复用与独立 token 接口。

### 12.7 — 2026-11-10 确定 T1 同机公网最小端口方案

- 类型：部署
- 状态：✅ 已验收（维护者，2026-11-10）
- 内容：LiveKit 与 `syncwatch` 同机、独立容器；只开 7880/tcp、7881/tcp、7882/udp；TURN 3478 默认关闭；配置 `rtc.use_external_ip: true`；安全组尽量限制来源 IP。
- 证据：`docs/adr/0001-android-voice-chat.md` 决策 5；`docs/branches/android-voice/03-voice-deploy.md`；`PROGRESS.md` T1。
- 决策：先测直连，NAT 不通再启用 TURN；不开放 50000–60000 整段 UDP。

### 12.8 — 2026-11-10 固定 LiveKit 镜像 v1.13.11

- 类型：部署
- 状态：✅ 已验收（维护者，2026-11-10）
- 内容：LiveKit 镜像固定为 `livekit/livekit-server:v1.13.11`（GitHub latest release，2026-10-25）；升级时手动改 tag，并通过 T1 回声测试与 T4 双机回归。
- 证据：GitHub releases API 查询结果；`docs/branches/android-voice/03-voice-deploy.md`；`PROGRESS.md` T1、§9。
- 决策：不使用 `latest`。

### 12.9 — 2026-11-10 确定 LiveKit 使用 host 网络

- 类型：部署
- 状态：✅ 已验收（维护者，2026-11-10）
- 内容：LiveKit 容器使用 `network_mode: host`，直接绑定 7880/7881/7882；`syncwatch` 保持现有部署方式；不使用 bridge 端口映射。
- 证据：`docs/adr/0001-android-voice-chat.md` 决策 5；`docs/branches/android-voice/03-voice-deploy.md`；`PROGRESS.md` T1、§9。
- 决策：减少 WebRTC UDP 的 NAT 层，接受 host 网络隔离较弱的代价。

### 12.10 — 2026-11-10 确定 Android 分屏/后台生命周期

- 类型：Android / 设计
- 状态：✅ 已验收（维护者，2026-11-10）
- 内容：第一版不做后台语音；`onPause` 关闭麦克风但保持视频与远端音频，`onStop` 暂停视频并断开 LiveKit；回前台恢复视频并重连语音。分屏用 `isInMultiWindowMode()` 区分。
- 证据：`docs/adr/0001-android-voice-chat.md` 产品约束、决策 6、验收标准；`docs/branches/android-voice/05-android-voice.md`；`PROGRESS.md` T3、§9。
- 决策：后续若做后台语音，再把语音会话抽成独立控制器并包进前台 Service；协议与服务端无需改动。

### 12.11 — 2026-11-10 切后台只做本地暂停

- 类型：Android / 协议行为
- 状态：✅ 已验收（维护者，2026-11-10）
- 内容：Android 切后台自动暂停只影响本机，不发送 `pause`；用户主动暂停仍广播全房间。回前台按最近 `hello` / `sync` 的 `position`、`anchorMs`、`rate` 计算房间进度并 seek 后恢复。
- 证据：`docs/adr/0001-android-voice-chat.md` 决策 6、验收标准；`docs/branches/android-voice/05-android-voice.md`；`PROGRESS.md` T3。
- 决策：不新增协议；复用现有房间快照字段。

### 12.12 — 2026-11-10 回前台改为手动跳转

- 类型：Android / 交互
- 状态：✅ 已验收（维护者，2026-11-10）
- 内容：回前台不自动 seek；保持本机暂停并重连语音，两人商量后手动 seek，现有 `seek` 同步全房间。手动静止期间暂停心跳位置上报，避免服务端 `forceSeek` 自动跳转。
- 证据：`docs/adr/0001-android-voice-chat.md` 决策 6、验收标准；`docs/branches/android-voice/05-android-voice.md`；`PROGRESS.md` T3、§9。
- 决策：不新增协议；手动 seek 后恢复心跳。

### 12.13 — 2026-11-10 回前台待对齐状态禁止直接播放

- 类型：Android / 交互
- 状态：✅ 已验收（维护者，2026-11-10）
- 内容：回前台后处于「待对齐」状态时先禁用直接播放；用户 seek 到商定位置后再允许播放，避免把全房间拉回旧进度。
- 证据：`docs/adr/0001-android-voice-chat.md` 决策 6；`docs/branches/android-voice/05-android-voice.md`；`PROGRESS.md` T3。
- 决策：T3 用待对齐状态保护播放按钮，不改协议。

### 12.14 — 2026-11-10 开工前设计口径收尾

- 类型：流程 / 设计收尾
- 状态：✅ 已验收（维护者，2026-11-10）
- 内容：开工前设计与文档口径已收尾；开发计划保存于 ADR、`docs/branches/android-voice/` 的 README/02/03/05 与 §7 任务表；T1–T5 未开始。
- 证据：`git ls-files` 确认 ADR、`GLOSSARY.md`、`docs/branches/android-voice/` 四份文档、`AGENTS.md`、`PROGRESS.md` 均已入库；工作区干净；本地领先 `fork/feat/android-voice`，未 push。
- 决策：下一步 T1；未编译、未上真机、未部署 LiveKit。

### 12.15 — 2026-11-10 按评审补齐语音计划执行口径

- 类型：计划 / 文档
- 状态：✅ 已验收（维护者指示按此计划开始 T1，2026-11-10）
- 内容：T1 改为可执行的音频发布/订阅验收，并加入临时流量告警与停服演练；T2 明确 token 权限矩阵、异常路径与旧客户端兼容验证；T3 增加语音启用判定、`NORMAL` / `BACKGROUND_LOCAL_PAUSE` / `FOREGROUND_PENDING_ALIGN` 状态机、分屏多 resume 检测、耳机路由、SDK 兼容性先行与 Manifest 权限核减；T4 固定延迟、丢包、切换、30 分钟与告警的测量口径；ADR 与会话交接 skill 区分上游 `Proposed` 与 fork 实施授权。
- 证据：本文件 §0/§3/§7/§9；`docs/adr/0001-android-voice-chat.md` 状态与 §4/§6/§7/验收；`docs/branches/android-voice/02-voice-protocol.md`、`03-voice-deploy.md`、`05-android-voice.md`、`README.md` 索引；`.agents/skills/session-handover/SKILL.md`；工作区修改未提交。
- 决策：按 T1 → T2 → T3 → T4 → T5 施工；T1 本地配置完成后等待 SSH 授权。未编译、未上真机、未部署、未 push。

### 12.16 — 2026-11-10 T1 本地配置完成，等待服务器 SSH 授权

- 类型：部署 / 阻塞
- 状态：⏸ 阻塞（等待维护者提供可用 SSH 账号，或将本机公钥加入服务器 `authorized_keys`）
- 内容：新增 `voice/docker-compose.yml`、`voice/livekit.yaml`、`voice/.env.example`，并将 `voice/.env` 加入 `.gitignore`；镜像固定 `livekit/livekit-server:v1.13.11`，使用 host 网络、7880/tcp、7881/tcp、7882/udp 与 `rtc.use_external_ip: true`。
- 证据：本地文件已创建；目标服务器 SSH 可达，但 `deploy` / `root` / `ecs-user` / `ubuntu` 等账号的公钥认证均被拒；本机无 `~/.ssh/config`、`server/deploy.env` 或 `private/` 配置。未部署、未生成 token、未跑音频验收、未设置告警。
- 决策：获得 SSH 授权后继续；真实服务器地址、密钥与 token 不写入仓库。

### 12.17 — 2026-11-11 T1 改由服务器宿主执行，部署脚本自包含

- 类型：部署
- 状态：🚧 实现中（等待服务器宿主执行输出）
- 内容：服务器侧 agent 运行在 bwrap 沙箱内，只映射单一 gid，无法访问 docker socket；改为维护者在宿主执行 `su - dsh` 命令。`voice/deploy.sh` 改为自包含：生成 Compose、LiveKit 配置与 `.env`，探测公网 IPv4 写入 `rtc.node_ip`（避开境内常不可达的 Google STUN），启动后输出容器、端口、HTTP、日志与错误扫描；`--check` 可重复自检。
- 证据：`voice/deploy.sh`（压缩还原字节一致）、`voice/docker-compose.yml`、`voice/livekit.yaml`、`voice/.env.example`、`docs/branches/android-voice/03-voice-deploy.md`；工作区修改未提交。未执行部署、未生成 token、未跑音频验收。
- 决策：T1 不依赖 SSH；服务器 agent 只做写文件与日志分析，Docker 操作由宿主执行。阶段验收后 push 到 `fork/feat/android-voice`。

### 12.18 — 2026-11-11 T1 LiveKit 容器部署通过

- 类型：部署
- 状态：🚧 实现中（部署与自检通过，等待公网与音频验收）
- 内容：宿主以 `dsh` 执行 `~/syncwatch-voice/deploy.sh`；Docker Hub 直连超时，改用 `docker.m.daocloud.io` 拉取同一镜像并重打 `livekit/livekit-server:v1.13.11` 标签；容器 `syncwatch-livekit` 启动，使用 host 网络与显式 `node_ip`。
- 证据：`docker images` 显示镜像 `0e20c255a2c1`、89.9 MB；服务端 `livekit-server version 1.13.11`；镜像 digest `sha256:0e20c255a2c17000c52d0631b79737a4216c06bc51df13878768df01261c8dfd`；`7880/7881 tcp` 与 `7882 udp` 有监听；本机 `127.0.0.1:7880` 返回 200；日志确认 `using explicit node IP for NAT1To1Ips`；错误扫描未发现明显错误。
- 遗留：日志 WARN `UDP receive buffer 425984 < 5000000`，T4 前评估 `net.core.rmem_max`；公网可达性、音频验收、流量告警与停服演练未做。
- 决策：T1 保持 🚧；先在阿里云防火墙放行 7880/tcp、7881/tcp、7882/udp，再从公网验证并做音频验收。

### 12.19 — 2026-11-11 公网 TCP 验收通过，准备音频验收

- 类型：验收 / 测试工具
- 状态：🚧 实现中（等待音频实走）
- 内容：从 Windows 开发机对公网验证 `7880/tcp`、`7881/tcp` 均可达，`http://<服务器>:7880/` 返回 200；新增 `voice/test/index.html`，用官方 LiveKit JS SDK（CDN，UMD）做 440 Hz 单音发布/收听测试，仅用于 T1 验收，不属于 Android 客户端实现。
- 证据：`Test-NetConnection` 两次 `TcpTestSucceeded : True`；`curl.exe` 返回 `200`；测试页文件已创建，未在浏览器实跑。未记录真实公网 IP。
- 遗留：网关防火墙已放行三端口；UDP 7882 尚未由 WebRTC 客户端实走；音频、告警、停服演练未完成。
- 决策：下一步在服务器生成 6 小时 publisher/listener token，Windows 发布 440 Hz，手机订阅确认听到；记录两端浏览器/机型与时间。

### 12.20 — 2026-11-11 T1 音频验收通过

- 类型：验收
- 状态：🚧 实现中（等待告警与停服演练）
- 内容：Windows Chrome 通过 `voice/test/index.html` 用 publisher token 发布 440 Hz 单音；Android 手机在同一 Wi-Fi 打开同一测试页，用 listener token 订阅，维护者确认正常听到。SDK 改为本地 `livekit-client.umd.min.js`（610592 字节）后，订阅端不再依赖 CDN。
- 证据：发布端日志 `connected as publisher room 123456`、`publishing 440Hz`；订阅端日志 `connected as listener room 123456`、`subscribed audio`；维护者确认听到声音。token 与公网 IP 未记录。
- 遗留：手机型号/系统/浏览器版本待补；UDP 7882 与 TCP 7881 的实际选中路径未单独确认；流量告警与停服演练未做。
- 决策：继续完成 T1 剩余两项（临时告警、停 LiveKit 不影响 `syncwatch`），然后 T1 收尾置 🔶 待验收。

### 12.26 — 2026-11-13 T3 验收通过

- 类型：验收
- 状态：✅ 已验收
- 内容：维护者 2026-11-13 在 `nubia NX799J`（Android 16 / API 36）完成 T3 补齐验证：浏览器发布端 `t3pub#56ea` 向 `TEST01` 发布 440Hz 后，手机耳机听到持续单音；开麦状态拔耳机后麦克风图标关闭；后台 5–10 秒本地暂停，回前台提示待对齐，直接播放被拦截，seek 后恢复正常。服务器日志在后台窗口无 `[msg] pause`，且 11:06:47–11:07:12 持续 drift/forceSeek，表明房间仍保持 playing，即后台未广播 `pause`。多出的「耳机已连接」提示经 APK 字符串扫描确认不在应用内（UTF-8/UTF-16 均无），判定为系统音频路由提示，麦克风仍保持关闭，不构成 T3 问题。分屏退出房间作为维护者接受的已知偏差。
- 证据：用户 2026-11-13 实机回报；`syncwatch` 日志 11:06:30 后无 `[msg] pause`，11:06:47–11:07:12 drift/forceSeek；APK 内无「耳机已连接」字符串。
- 遗留：分屏退出房间（搁置）；LiveKit clock skew / jitter 待 T4；UDP/TCP 实际路径待 T4。
- 决策：维护者确认 T3 验收通过，T3 转 ✅；下一阶段 T4 双机联调，模拟机仅作功能预演，真机对真机为验收口径。

### 12.27 — 2026-11-13 T4 手动双机联调阶段结果

- 类型：验证 / 修复
- 状态：🚧 实现中（双向语音与主要生命周期场景已通过；第二端为电脑浏览器测试页；两台 Android 真机对测、固定延迟采样、丢包、网络切换及 30 分钟 soak 未完成）
- 内容：维护者在 `nubia NX799J`（Android 16 / API 36）和电脑端手动验证：手机听到电脑发布的 440Hz；开麦无说话时电脑端听到环境底噪，轻声说话可听到人声；拔耳机后有短暂声音闪烁，随后麦克风关闭且 440Hz 完全消失，插回耳机可恢复；重复断开/恢复 3 次均成功；飞行模式断网后恢复于第 3 次重连成功；切出 App 再切回仍在房间，手动跳转后继续播放正常。排查发现 App 多个 `MainActivity` 实例造成多个语音连接互相接管并让旧连接继续播放；Android `MainActivity` 配置 `singleTask`，且 `onNewIntent` 只对带 `video` 的调试 Intent 执行片源重载。服务端生产部署同名 stale 接管：15 秒无心跳后允许接管；本地 harness 验证 2 秒同名连接仍拒绝、17 秒后允许接管。APK 构建成功并安装，维护者复测切出/切回和手动 seek 播放通过。
- 证据：`android/build-apk.bat` 构建成功，产物 `dist/一起看-android-v0.5.2-ui.apk`；服务端容器重建后 health 返回 `{"status":"ok","rooms":1}`，启动日志确认语音 token 配置启用；用户于 2026-11-13 回报语音、耳机、飞行模式重连与切后台复测结果；修复提交 `c5e8a77` 已 push 至 `fork/feat/android-voice`。
- 遗留：第二端为电脑浏览器测试页，ADR 要求的两台 Android 真机对测未执行；每次耳机断开/恢复仍有瞬态声音闪烁；T4 3 轮延迟样本、5% 丢包、Wi-Fi 到蜂窝切换、30 分钟 soak、码率/成本阈值、clock skew/jitter 与 UDP/TCP 实际路径未验证。
- 决策：维护者 2026-11-13 决定暂不做长时间测试，直接投入使用并边用边测；T4 保持 🚧，长时/丢包/延迟项不阻塞当前试用。

### 12.28 — 2026-11-16 建立干净公开分支并开 Draft PR

- 类型：协作 / 交付
- 状态：✅ 已完成（PR 审查与合并待上游维护者）
- 内容：按维护者要求新建 `pr/android-voice`，以 `origin/main` 为基线，只取语音代码与必要文档；排除 `AGENTS.md`、`.agents/`、`PROGRESS.md`、`GLOSSARY.md`。公开分支按文档、服务端、Android、LiveKit 部署拆为 4 个提交，并去掉公开文档中指向内部账本的两处引用。上游 `main` 期间前进到 `4e0ba3e`（Android release 正式签名），已合并进 PR 分支；语音权限仍只新增 `RECORD_AUDIO`，`singleTask` 保留。已向 `yangnicejin/syncwatch:main` 创建 Draft PR `#1`，head 为 `VGreenHand:pr/android-voice`。
- 证据：PR `https://github.com/yangnicejin/syncwatch/pull/1`，`draft=true`；分支 `fork/pr/android-voice` 基于 `4e0ba3e`；`git grep` 确认公开分支无真实服务器地址；25 个公开文件、变更 `+1543/-34`；合并上游后临时目录 `assembleDebug` 构建成功（`BUILD SUCCESSFUL in 34s`）；此前 release 构建在本机因缺 `android/keystore.properties`/`android/keystore/syncwatch-release.jks` 未通过，属预期的不入库签名材料。
- 遗留：T4 未验收项不变（两台 Android 真机、延迟、丢包、网络切换、soak）；本机 PATH 无 Go，服务端与 Windows/GUI 构建未复跑。
- 决策：维护者 2026-11-16 同意先建 PR 版本，未验收部分不阻塞试用；PR 先保持 Draft，由上游维护者审查后合并；内部施工继续在 `feat/android-voice`，公开分支手动同步。地址隐藏采用「仓库只放 `.example` 模板、真实值留在 git-ignored 的 `android/local.properties` / `server/.env` / `server/deploy.env` / `voice/.env`」；Android 构建读取 `syncwatch.server`，服务端与 LiveKit 读取环境变量。另在本地补齐 `android/local.properties`（模板值），未改动真实服务器配置。维护者当天确认只有本机在推送，授权重写 `feat/android-voice` 历史；已把旧账本中的公网地址替换为 `<公网IP>`，备份分支 `backup/feat-android-voice-pre-scrub` 保留在本机，force-push 后远端历史扫描 0 命中。

### 12.29 — 2026-11-17 诊断日志设计确认

- 类型：设计 / 规划
- 状态：🚧 设计已确认，尚未实现
- 内容：为两台真机在物理距离下排障，确认 Android 诊断日志方案：自动记录 + 显式导出，release 与 debug 均可用；按天写入应用私有目录，保留 7 天、总量 2 MB；成员抽屉与首页高级设置各提供「导出诊断日志」，导出单个 `.txt` 并通过系统分享面板转发，新增组件仅 `FileProvider`。记录连接、入房、播放控制、前后台与分屏、语音重连、远端音频订阅、麦克风与耳机、权限失败、`forceSeek` 与异常；心跳每 30 秒一条摘要。`join` 保留事件但密码替换为 `***`，token 只记录长度；不记录 token 正文、密码、API Key/Secret 或设备唯一标识。房间在最后一人离开约 15 分钟后由服务端回收，日志保留独立于房间；退出房间后继续记录应用级事件，语音与播放连接按既有行为断开。另记录 `ROOM_IDLE_TTL` 常量当前未被使用，属相邻发现，本次不改。
- 证据：`docs/branches/android-voice/05-android-voice.md` 新增「诊断日志」一节（规划与验收口径）；`server/main.go` 中 `EMPTY_ROOM_TTL = 15 * time.Minute`、`reaper` 每分钟回收；`ROOM_IDLE_TTL` 无引用。当前无实现代码、无构建产物。
- 遗留：实现、构建、模拟器导出验证与真机验证均未开始；`FileProvider`、日志文件格式与脱敏实现细节待编码。
- 决策：维护者 2026-11-17 逐项确认日志设计；先完成文档记录，再按此实现；双机测试不强制 30 分钟，但应尽可能延长，异常时另一台手机补导出。

### 12.30 — 2026-11-17 Android 诊断日志实现

- 类型：Android / 诊断
- 状态：🔶 待验收（模拟器验证通过，真机双机待验证）
- 内容：新增 `DiagnosticLog`，事件按天写入应用私有 `files/diagnostics/`，保留 7 天、总量上限 2 MB、单文件超过 512 KB 自动分卷；应用启动即清理过期文件。接入信令连接/重连/`hello`/`sync`/`forceSeek`/`join`/`leave`、播放与暂停/seek/倍速/缓冲、语音连接与重连/远端音频订阅/麦克风、耳机插拔、前后台与分屏、播放器错误与导出结果。心跳每 30 秒记录一次摘要，不逐条记录。`join` 保留事件但密码替换为 `***`，`voiceToken` 只记录长度；`send()` 的 `logcat` 输出也走同一脱敏路径。首页高级设置与成员抽屉各新增「导出诊断日志」，导出单个 `.txt`（含机型、系统、APK 版本、时间、昵称、房间码与服务器地址），通过 `FileProvider` 拉起系统分享面板，不申请存储权限。退出房间时语音与播放连接按既有行为断开，应用级日志继续记录。
- 证据：`android/app/src/main/java/com/syncwatch/app/DiagnosticLog.kt`；`SyncEngine.kt`、`VoiceClient.kt`、`MainActivity.kt` 接入；`AndroidManifest.xml` 新增 `FileProvider`，`res/xml/file_paths.xml` 限定仅暴露 `cache/diagnostics-export/`；`activity_main.xml` 新增两个导出入口；最终 `assembleDebug testDebugUnitTest` 通过（`BUILD SUCCESSFUL in 15s`），产物 `android/app/build/outputs/apk/debug/app-debug.apk`，大小 63,890,714 字节，SHA256 `A7879B6C17CD1A20A22CDF2C83FC278FC3C536089AB12D971A82D2E043026C4D`；模拟器 `f04_test`（Android 16 / API 36）启动后生成 `files/diagnostics/diag-2026-11-17.log`，首页导出生成 `cache/diagnostics-export/syncwatch-diagnostics-20261117-074403.txt`（570 字节）并确认 `topResumedActivity` 为 `com.android.intentresolver/.ChooserActivityLauncher`；本机临时 WebSocket 服务实测日志含 `[send] join room=ABC123 name=Tester password=***` 与 `voiceTokenLen=21`，`logcat` 仅含 `tokenLen=21`，无 token 正文或密码。
- 遗留：成员抽屉导出按钮、7 天清理与 2 MB 上限未在模拟器实测；真机双机使用后的日志转发未验证；release APK 因本机缺签名材料未构建。
- 决策：日志仅本地保存、用户显式导出，不自动上传；文档 `docs/branches/android-voice/05-android-voice.md` 的「诊断日志」状态改为已实现。

### 12.31 — 2026-11-17 账本收尾补齐 §7 与分支基线

- 类型：文档 / 交接
- 状态：✅ 已完成（账本一致性修复）
- 内容：核对 §0、§7 与最新流水 12.30，发现入口「分支 / 基线」仍指向 12.28，且诊断日志只存在于 §12 与 §0，未登记到 §7 任务表。补入「诊断日志」任务行（🔶 待验收），刷新分支基线为 `feat/android-voice` HEAD `8f1e4bf`、公开 PR 分支 `5c81d6c`，并明确 PR 分支未含本次诊断日志。
- 证据：`git ls-remote fork` 返回 `feat/android-voice = 8f1e4bf0a3a56a674b4089c3352436bf21174487`、`pr/android-voice = 5c81d6c90fce39b3bc728d704ca6fd2e7b803cf8`；`git status -sb` 显示 `feat/android-voice...fork/feat/android-voice`；§0 与 §7 文本已对齐 12.30 的验证证据。
- 遗留：诊断日志仍未进入公开 PR；成员抽屉导出、7 天/2 MB 清理与真机双机转发待验证。
- 决策：账本保持单写者收尾，12.30 的实现证据不重复搬运；本次只补任务登记与分支基线。

### 12.32 — 2026-11-30 后台回前台自动对齐、取消耳机开麦门控

- 类型：实现 / 文档
- 状态：🔶 待验收
- 内容：依据 2026-11-30 设计确认实现两项行为变更。
  - 自动对齐：`SyncEngine` 缓存最近一次 `hello`/`sync` 快照，后台期间只缓存不应用；`MainActivity.onStart` 解除挂起后调用 `applySnapshotNow()`，房间 `playing` 则 seek 后播放、`paused` 则保持暂停。快照位置按“收到快照后经过的本机时间 × rate”推算，不拿设备时钟减服务端 `anchorMs`，避免时钟偏差算错。服务端 `omitempty` 导致 `position=0` 时客户端读到 `NaN`，统一清洗为 0；明显异常的 0 且本地已在 5 秒之后时不回跳片头。目标位置超出本地片长时保持暂停并提示核对片源。
  - 耳机门控：麦克风默认关闭且不再要求耳机；无耳机开麦只提示「回声效果取决于设备；建议戴耳机」。拔耳机只断开当前麦克风，不切断语音和远端音频；插回耳机只提示。删除 `voicePausedForHeadset` 与 `FOREGROUND_PENDING_ALIGN` 状态，状态机收敛为 `NORMAL` / `BACKGROUND_LOCAL_PAUSE`。
  - 诊断：语音连接、麦克风请求、耳机插拔时记录 `AudioManager` 实际输出设备、`communicationDevice`、`mode` 与 `speakerphoneOn`，用于定位 kk 鸿蒙平板「戴耳机仍外放」的路由问题；不改变路由。
  - 降噪去回声沿用 LiveKit 自带能力：SDK v2.30.0 在 API 29+ 启用硬件 AEC/NS，音频源固定 `VOICE_COMMUNICATION`（`livekit-android-sdk/.../dagger/RTCModule.kt:253-264`），未自写算法。
  - 已知边界：AEC 的参考信号只覆盖语音输出，影片音轨由 ExoPlayer 独立播放、不在参考内，因此外放时对方仍可能听到影片声；这是推荐耳机而非强制的原因，本轮不合并播放器音频通路。
- 证据：`cmd /c android\build-apk.bat` → `BUILD SUCCESSFUL in 13s`，产物 `dist\一起看-android-v0.5.2-ui.apk`（63,804,855 B，SHA256 `3CBDF04B30DB9B34B4F29DBF0B7CCA94264A599E6564A1324E7B0F148E8310C8`）；`gradlew testDebugUnitTest lintDebug` → `BUILD SUCCESSFUL in 24s`；`git diff --check` 无空白错误。唯一新增警告是 `isSpeakerphoneOn` deprecation（仅用于诊断读取），既有 `systemUiVisibility` 警告与本改动无关。诊断日志已归档至 `private/logs/syncwatch-diagnostics-20261129-230745-nubiaNX799J.txt`（gitignored，SHA256 `3B854308…455A52D`）。
- 遗留：以下均未真机验证——回前台自动对齐、房间暂停时保持暂停、外放开麦回声、拔插耳机不断语音、鸿蒙平板路由、目标超出片长的提示。kk 端日志未取得，鸿蒙「耳机正常但外放」仍只有推断：可能是鸿蒙把设备识别为耳机麦克风而媒体输出仍在扬声器，需新 APK 的 `audio` 路由日志确认。
- 决策：自动对齐只在同一活动会话内生效；进程被杀后仍需用户重新打开影片并加入。ADR 仍为 `Proposed`，本轮未改其状态。
- 复核：片源超出本地时长或播放器未就绪时把 `roomState` 置为 `paused`，避免本地暂停被 `onLocalPause` 广播成「暂停全房间」；播放器未就绪记 `alignPending`，READY 后由 `onPlayerReady()` 补对齐。这两处均包含在 `493b606` 与已发布 APK 中（`git show 493b606` 可见 `alignPending` 与两处 `roomState = "paused"`）。
- 交接：12.32 代码提交 `493b606`，账本后续更新随分支推送；tag `android-v0.6.0-autoalign.1` 指向本版发布时的最新提交，APK 不随源码提交变化；调试 APK 已上传 [Release android-v0.6.0-autoalign.1](https://github.com/VGreenHand/syncwatch/releases/tag/android-v0.6.0-autoalign.1)（`syncwatch-android-v0.6.0-autoalign.1-debug.apk`，63,804,855 B，SHA256 `3CBDF04B…8310C8`）。另一台机器拉取 `feat/android-voice` 后先读 §0，再按 §7 的 T3.1 真机验收执行。

### 12.33 — 2026-12-01 上游合并 PR #1，自动对齐移植为 PR #2，账本前移并轮转

- 类型：实现 / 流程 / 文档
- 状态：🔶 待验收（PR #2 已开，等待上游审查与真机验证）
- 内容：
  - 上游已合并 PR #1：`1c180dc`（合并）、`0f65d22`（合并后收敛：免耳机开麦、`RemoteAudioTrack.setVolume` 静音对方、`abiFilters` 只留 arm64-v8a/armeabi-v7a、`versionName 0.6.0`/`versionCode 8`）、`974d635`（构建产物表）。上游**保留**了 `FOREGROUND_PENDING_ALIGN` 手动 seek 方案，自动对齐没有进上游。
  - 从 `origin/main` `974d635` 新建 `feat/android-autoalign`，把 12.32 的自动对齐移植到上游代码：`SyncEngine` 缓存快照并在回前台 `applySnapshotNow()` 对齐、`alignPending` + `onPlayerReady()` 补对齐、`durationSec()` 接口；`MainActivity` 删除 `FOREGROUND_PENDING_ALIGN` 与三处 seek 拦截，回前台直接 `enterForegroundAlign()`。未改协议字段，未动 `server/main.go`。
  - 保留上游的免耳机开麦、静音对方、`audioRouteSummary` 之外的路由提示与 ABI/版本收敛，不做回退。
  - `main` 合并 `origin/main`（ADR 冲突取上游版本，因其已含 2026-11-30 修订），push 后 `fork/main` = 上游代码 + 本仓库内部文档，代码零差异。
  - 账本原文件 65,969 B 超过 `ledger-rotation` 的 60 KB 阈值，按规则把 12.1–12.12 切到 `docs/archive/PROGRESS-2026Q4.md`，主账本保留最近 20 条。
- 证据：`feat/android-autoalign` 提交 `55678d5`（2 文件 +104/−32）；`gradlew assembleDebug` → `BUILD SUCCESSFUL in 1m 29s`；`gradlew testDebugUnitTest lintDebug` → `BUILD SUCCESSFUL in 1m 7s`；`git diff --check` 干净；`fork/feat/android-autoalign` 已推送；PR [yangnicejin/syncwatch#2](https://github.com/yangnicejin/syncwatch/pull/2) `state=open`、`mergeable=True`、`mergeable_state=clean`、`commits=1`、`changed_files=2`；`fork/main` `64558a2`，`git diff origin/main HEAD --stat` 只显示 `AGENTS.md`、`.agents/skills/*`、`PROGRESS.md`、`docs/archive/`。
  - APK：[Release android-v0.6.0-autoalign.2](https://github.com/VGreenHand/syncwatch/releases/tag/android-v0.6.0-autoalign.2)（tag 指向 `55678d5`，非 pre-release），`syncwatch-android-v0.6.0-autoalign.2-debug.apk`，32,189,477 B，SHA256 `683BB6D93527D44F398F372256CC1ADECDA6030EE9A69A7D4BEF2AEB3C4E05CB`；APK 内 `lib/` 只有 `arm64-v8a` 与 `armeabi-v7a`，`versionCode 8` / `versionName 0.6.0`。
- 环境：本机缺 `android/keystore.properties` 与 `android/keystore/`，`android/build-apk.bat` 直接失败，因此 release 签名 APK 未重建，只做 `assembleDebug`；GitHub 直连可用，走 `127.0.0.1:7897` 代理反而 TLS 握手失败。
- 遗留：自动对齐、双方同时切后台、外放开麦回声、耳机拔插、鸿蒙平板路由均未真机验证；诊断日志仍在旧分支，未进上游；T5 文档回填未做。
- 决策：旧分支 `feat/android-voice`、`pr/android-voice` 归档只读，不再作为施工分支；后续改动都从 `main` 起短分支走 PR。上一版 Release `android-v0.6.0-autoalign.1` 的 APK 基于合并前的旧基线，不含上游静音/ABI 收敛，不再作为验收产物。

### 12.34 — 2026-12-01 回前台改为「复位 / 跟随」二选一，禁止自动播放

- 类型：实现 / 交互 / 文档
- 状态：🔶 待验收（代码与构建通过，真机未验证）
- 内容：
  - 维护者指出 12.33 的实现把 seek 与 play 捆在一起，超出了原决策：原决策只要求对齐位置，未要求自动起播。本轮按「禁止自动播放」重构。
  - `applySnapshot()` 改为只 `seekTo` + `pause`，不再 `play`；`hello` 入房分支同样只对齐、不起播，并提示当前进度。
  - 新增两个入口：`resetRoomTo(pos)` 走房间级 `pause`，改写房间锚点，双方一起回到切出点并暂停；`followRoomNow()` 只做本地 seek（`suppress(600)`），对齐并播放，对方无感。
  - `MainActivity.enterBackgroundLocalPause()` 记录切出位置到 `SharedPreferences`（`leftAtPosMs` / `leftAtRoom`），`onStart` 回前台弹「复位 / 跟随」二选一，对话里显示切出时间点。
  - 新增 `pendingStart`：对齐后未起播期间心跳上报房间推算位置，避免停在原地被服务端判漂移后 `forceSeek` 推动画面。
  - 用户在暂停状态按播放时，若明显落后房间则先本地跳到房间当前进度再发 `play`，避免把对方拽回切出点。
  - ADR 第 6 节改为「自动对齐位置 + 用户主动播放」，删除 `FOREGROUND_PENDING_ALIGN` 与「不自动 seek」口径。
- 证据：`feat/android-autoalign` 提交 `94ebc5a`（3 文件 +146/−13）；`gradlew assembleDebug testDebugUnitTest lintDebug` → `BUILD SUCCESSFUL in 26s`；`git diff --check` 干净；PR #2 已更新为 `commits=2`、`changed_files=3`（`MainActivity.kt` +53/−24、`SyncEngine.kt` +184/−12、ADR +8/−4）。
- 产物：[Release android-v0.6.0-autoalign.3](https://github.com/VGreenHand/syncwatch/releases/tag/android-v0.6.0-autoalign.3)（tag 指向 `94ebc5a`），`syncwatch-android-v0.6.0-autoalign.3-debug.apk`，32,265,735 B，SHA256 `00D2E42853F510AB081AF3CF34822498DE2800741BDD30ADFE06C3FDF4315954`；dex 校验含 `followRoomNow`、`resetRoomTo`、`promptResumeChoice`、`pendingStart`。
- 遗留：两个按钮、切出位置提示、按播放不拽对方、入房不起播均未真机验证；`versionCode` 仍为 8，与上游正式版相同，同一台机器只能靠覆盖安装区分版本。

### 12.35 — 2026-12-01 播放器内「复位 / 跟随」按钮改版与交接技能落地

- 类型：Android 实现 / 文档 / 交接
- 状态：🔶 待验收
- 功能改动（`feat/android-autoalign`，提交 `2aba0d7`，已 push 至 `fork/feat/android-autoalign`）：
  - 回前台的选择从系统弹窗改为播放器进度条下方的固定条：显示切出位置，提供「复位到 HH:MM」与「跟随房间」两个按钮；等待选择期间控件不自动隐藏，播放/暂停与进度条暂不可用，避免绕过选择。
  - 选择前只缓存房间快照，不应用远端播放、seek 或纠偏；房间重连期间两个按钮禁用并提示「正在连接房间」；切出记录所属房间与当前房间不一致时丢弃记录并提示。
  - 若房间仍暂停在切出位置，直接清掉待选状态并提示按播放继续，不显示二选一。
  - `onStop` 不再区分是否启用语音：都进入本地暂停；只有语音启用时才断开 LiveKit，语音关闭时也保留切出位置供下次回前台使用。
  - ADR §6 与验收标准同步改为按钮式选择与「跟随后按房间状态起播」语义；未改 8 KB JSON 信令字段，不涉及五处协议同步。
- 交接技能（`main`）：从 `https://gitee.com/VGreenHand/my-skill` 取 `session-handover` 与 `ledger-rotation`，将两份 `SKILL.md` 原样覆盖到 `.agents/skills/`。这两个文件是通用件，不含项目路径、节号、任务号或阈值；项目差异写入 `AGENTS.md` 的「会话交接配置」节，共 13 项。同步把分散的权威链与收尾步骤收敛为指向 skill 的单一条款，避免两套规则并存。
  - 工作线拆分：内部账本与技能配置在 `main`；功能施工从 `origin/main` 起短分支（当前 `feat/android-autoalign` → PR #2），功能分支不带 `AGENTS.md`、`.agents/`、`PROGRESS.md`、`GLOSSARY.md`。
  - 流水取号命令改为 `rg -n '^### 12\.' PROGRESS.md`，并按完整编号元组比较，避免把 `12.34` 截成 `12` 或按字符串误排。
  - 轮转阈值保持项目原值：流水 > 40 节或 `PROGRESS.md` > 60 KB，主账本保留最近 20 节，归档到 `docs/archive/PROGRESS-YYYYQn.md`。
- 验证：在功能分支工作树 `C:\Users\x\.codex\worktrees\android-autoalign-resume-choice\syncwatch` 执行 `gradlew.bat assembleDebug testDebugUnitTest lintDebug`（进程级 `ANDROID_HOME=C:/Users/x/AppData/Local/Android/Sdk`）→ `BUILD SUCCESSFUL in 1m 30s`，55 个任务执行；仅 Kotlin 既有弃用警告与 `SyncEngine.kt` 未使用参数警告。`git diff --check` 干净。
- 产物：`android/app/build/outputs/apk/debug/app-debug.apk`，32,189,873 B，SHA256 `434EDD164E1B0F857CD0DC2B8EB7FC4C24D2E4A153F79C5C35D4D43555CC60BD`；该 APK 只在本机工作树生成，未上传 Release。
- `main` 复验：代码已按 `2aba0d7` 的 blob 同步到 `main` 并提交 `5f79cc2`，推送后重跑 `assembleDebug testDebugUnitTest lintDebug` → `BUILD SUCCESSFUL in 35s`（23 执行 / 32 缓存）；`main` 生成的 `app-debug.apk` 为 32,267,457 B、SHA256 `1A200EEC157A0C8C678F4E8A1802B273B2A978FEAE5CD6B9F2A90A2FB4540333`。APK 与功能分支不一致来自构建时间戳/构建目录差异，源码 blob 已逐文件核对一致。
- 技能校验：`session-handover/SKILL.md` SHA256 `619449E16BC30A5C1891489508AA0C19C50F022DB86C988E4E94EB1ABD57E93B`、`ledger-rotation/SKILL.md` `D2B879398E8F4DBAD59AF66E9C250E77A7C2CCA54F2F6225F3399C7116BE2449`，与 Gitee 克隆源逐字节一致。收尾后流水最大号为 `12.35`，与 §0「最近刷新」一致。
- 遗留：按钮布局尺寸、切出位置提示、等待选择期间不受远端快照影响、对齐后按播放不拽对方、入房不起播、外放开麦回声、耳机拔插、鸿蒙平板路由，均**未做真机验证**。旧 Release `android-v0.6.0-autoalign.3`（tag 指向 `94ebc5a`）不含本次按钮改版，另一台机器应重新构建或等待新产物，不能用它验收这次改动。本次未在本机复跑服务端/Windows，未产生新 PR 提交数或 CI 结论；PR #2 的最新 head 为 `2aba0d7`，其 CI 需在 GitHub 侧确认。
- 决策：功能代码落在 `feat/android-autoalign` 并由 PR #2 承接；为让新机器从 `main` 即可构建，同一份源码 blob 也同步到 `main` `5f79cc2`。账本与技能配置只留在 `main`，不混入功能分支。此条由实现方收尾，按 `🔶 待验收` 交接，真机通过后再补 `✅`。

### 12.36 — 2026-12-02 本机独立分支与 T5 文档回填

- 类型：文档 / 交接
- 状态：🔶 待验收
- 环境对齐：远端 `fork/main` 仍为 `ce09fd1`、`fork/feat/android-autoalign` 仍为 `2aba0d7`；本机 `main` 与远端一致，工作区干净。GitHub API 在沙箱内被拒，改用 `git ls-remote` 确认；另一台电脑仍未看到新推送。
- 分支：从 `2aba0d7` 新建本机独立工作树 `D:\Study\Project\syncwatch-pc-a`，分支 `feat/android-autoalign-pc-a`，避免与另一台机器直接改同一分支。
- 构建：在 `syncwatch-pc-a/android` 执行 `gradlew.bat --offline assembleDebug testDebugUnitTest lintDebug`（进程级 `ANDROID_HOME=C:/Users/x/AppData/Local/Android/Sdk`）→ `BUILD SUCCESSFUL in 2m 32s`，55 个任务执行；仅既有 Kotlin 弃用警告与 `SyncEngine.kt` 未使用参数警告。
- 设备：本机 `adb devices` 无已连接设备，T3.1 真机验收无法在本机推进。
- 文档回填（`bbfbda1` + `6eccacc`，4 文件 +35/−10）：
  - `docs/02-同步协议.md`：`hello` 载荷补 `voiceUrl?` / `voiceToken?`，新增 §3.1 说明同生同灭、6h token、权限边界与异常路径。
  - `docs/05-Android客户端.md`：版本说明改为 v0.6.0，新增「语音（可选）」小节，写明麦克风/静音对方、切后台本地暂停、回前台「复位 / 跟随」按钮与等待选择期间只缓存快照。
  - `docs/branches/android-voice/05-android-voice.md`：删除过时的 `FOREGROUND_PENDING_ALIGN` 与「手动 seek」口径，改为当前按钮式选择语义。
  - `README.md`：仅修正「回前台拖动进度条」这句旧操作说明为当前「复位 / 跟随」按钮行为，其余措辞不动。
- 推送：`main` `ce09fd1..c0d13ad`、`feat/android-autoalign-pc-a` `bbfbda1..6eccacc` 均已成功推送到 `fork`；`git ls-remote` 与 GitHub API 均确认。
- 验证：`git diff --check` 干净；文档内容逐项对照 `MainActivity.kt`（`setResumeChoice` / `refreshResumeChoice` / `onStop`）与 `server/main.go` 的 `VoiceUrl` / `VoiceToken` 字段；未改代码、未改协议字段。
- 遗留：另一台机器的分支仍未在远端出现，无法比对；真机与 CI 未完成。T5 文档需维护者确认是否还有遗漏。
- 决策：本机后续在独立分支开发，推送后按共同基线 `2aba0d7` 与另一台机器分支比较；账本刷新只在 `main` 进行。此条为实现方收尾，T5 按 `🔶 待验收`。

### 12.37 — 2026-12-02 推送账本刷新并核对远端分支

- 类型：交接
- 状态：🔶 待验收（T5 文档仍待维护者过目；本条不改变任务状态）
- 推送：`main` `c0d13ad..854f4b9`（`docs: 刷新 12.36 推送与 README 回填状态`），已 push 至 `fork/main`。
- 远端核对：`git ls-remote --heads fork` 显示 `feat/android-autoalign` `2aba0d7`、`feat/android-autoalign-pc-a` `6eccacc`、`feat/android-voice` `06823fa`、`main` `854f4b9`、`pr/android-voice` `5c81d6c`；没有另一台机器的新分支或新 head。
- 设备复核：`adb devices -l` 输出仅 `List of devices attached`，本机仍无 Android 真机，T3.1 真机项与 T4 双机联调不可在本机执行。
- 修正：§0 「分支 / 基线」不再内嵌 `main` 自身的 commit（沿 `ce09fd1` 的「消除基线自引用」规则），改为「最新 head 以远端为准」；功能分支与 `pc-a` 仍写固定基线。
- 轮转检查：`PROGRESS.md` 约 65.0 KB，超过 60 KB 阈值；但流水仅 12.21–12.39 共 19 节，少于保留窗口 20 节，无段可切，本次不轮转。
- 决策：另一台机器推送其分支后，以共同基线 `2aba0d7` 对比两边改动；本机不主动暂停开发，先在 `pc-a` 推进不依赖第二台机器的项。

### 12.38 — 2026-12-02 模拟器 + 脚本第二端自测：修复过期快照对齐

- 类型：自测 / 修复
- 状态：🔶 待验收（仅有模拟器与脚本验证，真机未验证）
- 环境：Android Emulator `f04_test`（Android 16 / API 36 / x86_64），Debug APK（versionCode 8 / 0.6.0）；本机 `syncwatch-server.exe`（2026-11-13 构建，`voice` 未配置）监听 `127.0.0.1:8995`，模拟器经 `adb reverse tcp:8995` 接入；第二端为 `$env:TEMP\swtest\ctl.mjs`（Node 24 内置 WebSocket，临时脚本不入库）。
- 通过的项：
  - 入房不自动起播：加入房间后停在 `00:00`，房间 `paused`。
  - 远端 `play` 能带动本机：第二端 play 2s，本机 members 先 `buffering` 后 `playing`，推进到片尾后自动 `paused`。
  - 回前台不自动播放：切后台再回前台，画面停在切出位置，显示「复位到 MM:SS / 跟随房间」，`btnPlayPause` 禁用，`media_session active=false`。
  - 等待选择期间不应用远端快照：第二端 seek 6s 后，本机仍停在切出位置，未跟随。
  - 「复位」走房间级 pause：本机发 `{"type":"pause","position":6.473}`，第二端收到 `sync state=paused pos=6.473 operator=Testery`。
  - 「跟随」房间已暂停：对齐到房间位置 12s 并保持暂停，心跳报 12s，未改动房间。
- 修复（`8949262`，2 文件 +27/−5）：
  - `SyncEngine` 本地 `play/pause/seek/rate` 成功后更新本地快照。此前服务端不回显给发起者，快照会一直停在别人最后一次广播的位置；后台超过几十秒后回前台，旧快照被外推成超前位置。
  - 等待选择期间心跳改报房间推算位置，而不是本机停住的切出位置；否则服务端连续两次判漂移后下发 `forceSeek`。
  - `enterForegroundAlign()` 有切出位置时不再先 `applySnapshotNow()`，避免用旧快照外推出的位置误报“超出片长”；`onPlayerReady()` 在选择期间也不补对齐。
  - 「跟随」目标超过片长时保持暂停并提示核对片源，不再 `coerceIn` 硬拉到片尾。
- 修复前失败证据（修复前 APK）：等待 38s 后点「跟随」，日志 `follow state=playing pos=57.475`，随后在 8.1s 处反复 `onLocalSeek`/`buffering` 抖动；另一轮房间已暂停在 27.282s，回前台却 `auto align pos=53.96` 并提示超出片长。
- 修复后验证：`gradlew --offline assembleDebug testDebugUnitTest lintDebug` → `BUILD SUCCESSFUL in 2m 31s`；同一场景日志为等待期间心跳 `62.736 → 67.737`（按房间推算，未被 `forceSeek`），点「跟随」后提示超出片长并保持 `00:28`。
- 未验证：真机（本机 `adb devices` 无设备）、音频、外放回声、耳机拔插、鸿蒙路由、双机延迟/丢包/soak；8 秒片源下的行为只作逻辑参考。
- 遗留：模拟器自测只能证明按钮与快照逻辑，不构成 T3.1 验收；修复需与另一台机器分支比对后再进 PR #2。
- 决策：自测发现的问题按“实现方收尾”处理，仍为 `🔶 待验收`；账本只写模拟器结论，真机项保持未验证。

### 12.39 — 2026-12-01 T5 上游文档回填语音与复位/跟随行为

- 类型：文档 / 交接
- 状态：🔶 待验收（文档回填完成，待维护者复核；真机项不在本条）
- 内容：
  - `docs/02-同步协议.md`：`hello` 增加可选 `voiceUrl`、`voiceToken` 字段说明，补 §4.1 的配置条件、6 小时 token、房间码/身份/权限边界与 bearer 凭证禁止写日志；把“改协议必须三处同步”改为与 `AGENTS.md` 一致的五处（`server/main.go`、`windows/main.go`、`gui/syncclient.go`、`Android Protocol.kt`、本文档）。
  - `docs/05-Android客户端.md`：版本从 0.5.2-ui 更新为 v0.6.0；补语音入口、麦克风/静音对方、免耳机开麦、耳机切换、分屏与后台行为；补回前台「复位 / 跟随」语义、等待选择期间不应用远端快照、切出位置跨进程保存、超出片长保持暂停；构建产物路径改为 `dist\一起看-android-v0.6.0.apk`，并在已知限制中标注 T3.1 真机未验收。
  - `README.md`：把回前台“拖动进度条对齐”的过期说明改为「复位 / 跟随」按钮，不复制账本状态。
  - `PROGRESS.md`：按 `ledger-rotation` 把 12.21–12.24 原文移入 `docs/archive/PROGRESS-2026Q4.md`（节号不变），主账本保留 12.25–12.36 共 20 条，并补历史索引。
- 验证：服务端 `go build ./...` 编译检查（`GOCACHE`/`GOTMPDIR` 指到 `%TEMP%`）退出码 0，仅 `go telemetry` 写入警告；未在本轮保留二进制产物；`git diff --check -- README.md docs PROGRESS.md` 无空白错误；文档链接目标 `docs/branches/android-voice/02-voice-protocol.md`、`03-voice-deploy.md`、`docs/02-同步协议.md` 均存在。
- 未验证：Android `testDebugUnitTest` 在 ASCII 临时目录失败于 `Could not find com.github.davidliu:audioswitch:039a35aefab7747c557242fa216c9ea11743b604`（LiveKit 2.30.0 传递依赖，JitPack/镜像均未命中）；本轮未编译 Windows/GUI，未跑真机，文档未做渲染截图检查。
- 环境：Windows 开发机；JDK 17（`C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot`）；Android SDK 34；`adb devices` 无设备；本机缺 `android/keystore.properties` 与 `android/keystore/`。
- 遗留：T5 需维护者复核文档口径；T3.1 的按钮、切出位置提示、等待选择期间隔离、按播放不拽对方、入房不起播、外放回声、耳机拔插与鸿蒙路由仍待双机真机验证；Android 依赖解析问题需在可访问 JitPack 的环境复跑。
- 决策：本轮只回填上游文档，不改 ADR 的 `Proposed` 状态，不改协议字段与代码；T5 置 `🔶 待验收`，真机与维护者复核通过后再补 `✅`。

### 12.40 — 2026-12-02 本机与远端账本同步

- 类型：交接
- 状态：🔶 待验收（T3.1 / T5 状态不变；本条只同步账本）
- 远端核对：`git fetch origin --prune` 后 `origin/main` 为 `3ac3058`；本地 `main` 为 `902bed9`，`HEAD...origin/main` 为 `ahead 2, behind 0`，工作区干净。
- 合并：本地 `9e84fa6`（T5 文档回填）与远端 `c0d13ad..3ac3058` 以合并提交 `902bed9` 收敛；冲突按“远端 12.36–12.38 保留原号、本地 T5 记录接为 12.39”处理。
- 分支差异：`origin/feat/android-autoalign` 仍是 `2aba0d7`，`origin/feat/android-autoalign-pc-a` 是 `8949262`；`pc-a` 比 PR #2 基线多 `8949262` 的代码修复和 `bbfbda1` / `6eccacc` 文档提交。文档提交早于 `main` 的 T5 回填，整分支合并会回退文档，因此只应 cherry-pick 代码提交。
- 远端分支核对：`origin` 上未出现其他 PC 新建的 `pc-b` 等分支，当前只有 `pc-a`。
- 推送：本次收尾执行 `git push origin main`，把 `902bed9` 与本条账本提交同步到 `fork/main`。
- 验证：`git diff --check` 通过；主账本流水 12.25–12.40 连续、无重复。
- 遗留：`pc-a` 的 `8949262` 尚未进入 PR #2 基线；真机验收仍缺两台 Android 真机。
- 决策：先推送 `main` 的账本同步；功能修复按 `git cherry-pick 8949262` 接入 `feat/android-autoalign`，不直接合并整条 `pc-a` 分支。

### 12.41 — 2026-12-02 PR #2 接入快照修复并完成构建验证

- 类型：实现 / 验证
- 状态：🔶 待验收（T3.1 仍未真机验证）
- 分支：从 `origin/feat/android-autoalign` `2aba0d7` 建立本地跟踪分支，`git cherry-pick 8949262` 得到 `f39bf12`；只改 `MainActivity.kt` 与 `SyncEngine.kt`，未带入 `pc-a` 的旧文档提交。
- 一致性：`8949262` 与 `f39bf12` 的 `git patch-id --stable` 均为 `fa41d056b22543a54d018b67605e239db035b985`，补丁内容一致。
- 环境问题：用户级 `C:\Users\91423\.gradle\init.gradle` 会清空仓库并移除 JitPack，导致 `io.livekit:livekit-android:2.30.0` 的 `com.github.davidliu:audioswitch:039a35aefab7747c557242fa216c9ea11743b604` 无法解析。已备份为 `init.gradle.bak-20261202`，并在依赖仓库段补回 `https://jitpack.io`；JitPack POM 实测 HTTP 200。
- 构建：工程复制到 `C:\Users\91423\AppData\Local\Temp\syncwatch-verify`（ASCII 路径，来源为本地 `feat/android-autoalign` `f39bf12`），JDK 17、Android SDK 34，执行 `gradlew.bat assembleDebug testDebugUnitTest lintDebug --console=plain` → `BUILD SUCCESSFUL in 1m 31s`，55 个任务（54 执行 / 1 最新）。仅有既有 Kotlin 弃用警告与 `SyncEngine.kt` 未使用参数警告。
- 产物：`app/build/outputs/apk/debug/app-debug.apk`，32,189,873 B，SHA256 `D500465037BEDFE8788E0B77643777C3B504886EA2363150A15AF105960E8DA9`。本机缺 `android/keystore.properties`，只能出 debug 包，未产出正式签名 APK。
- 未验证：真机（`adb devices -l` 仅有 `emulator-5554 offline`）、T3.1 双机场景、外放回声、耳机拔插、鸿蒙路由、T4 延迟/丢包/soak。
- 遗留：`f39bf12` 尚未推送，PR #2 远端 head 仍是 `2aba0d7`；推送后再从该基线构建 APK。
- 决策：保持 `🔶 待验收`；不把测试用 debug APK 放进 `dist/`，避免与正式签名产物混淆。

### 12.42 — 2026-12-02 构建双机测试 APK（临时测试签名）

- 类型：构建 / 交接
- 状态：🔶 待验收（真机结果待维护者安装后回填）
- 基线：本地 `feat/android-autoalign` `f39bf12`，即 `8949262` 等价补丁；未改任何仓库源码。
- 构建：在 `C:\Users\91423\AppData\Local\Temp\syncwatch-release` 复制 Android 工程，用临时 PKCS12 测试密钥 `test-release.jks`（`CN=SyncWatch Test`）写入临时 `keystore.properties`，执行 `gradlew.bat assembleRelease` → `BUILD SUCCESSFUL in 1m 18s`。未使用、未生成维护者的正式签名；仓库内无签名材料变更。
- 产物：`C:\Users\91423\Desktop\syncwatch-v0.6.0-autoresume-test.apk`，30,196,463 B，SHA256 `2A0E976E6DE82A5D726C85BCA6BFE6D6F06316A615DE42C13469159D9C2A3CA2`；`versionCode=8` / `versionName=0.6.0`，ABI `arm64-v8a`、`armeabi-v7a`，`apksigner` v2/v3 通过。
- 模拟器烟测：在 `C:\Users\91423\AppData\Local\Temp\syncwatch-verify` 临时把 ABI 加 `x86_64` 后构建 debug 包，安装到 `emulator-5554`（Android 15 / x86_64），`am start` 后 `topResumedActivity=com.syncwatch.app/.MainActivity`，首页正常渲染；该 x86_64 改动只在临时目录，仓库未变。
- 未验证：两台真机安装与 T3.1 全部场景；APK 默认服务器仍是 `127.0.0.1:8995`，真机需在「高级设置 · 服务器地址」改成实际服务器地址，或由维护者提供带正确地址的构建。
- 遗留：`feat/android-autoalign` `f39bf12` 与 `main` 账本均未推送（本机无 GitHub 凭据）。
- 决策：该 APK 只用于本次双机验收，不放入 `dist/`、不替代正式签名发布包。

### 12.43 — 2026-12-02 自动推送落地并同步 main / PR 分支

- 类型：工具 / 交接
- 状态：🔶 待验收（T3.1 状态不变；本条只处理推送链路）
- 推送：`git fetch origin --prune` 后确认 `origin/main` 无分叉，执行 `git push origin main`，`bee7a1b..871fcd3` 成功；`main` 与 `origin/main` 均为 `871fcd3`。`feat/android-autoalign` 的 `f39bf12` 已推送并由 `git rev-parse origin/feat/android-autoalign` 核对一致，PR #2 远端 head 不再是 `2aba0d7`〔流水 12.41–12.42〕。
- 登录排查：GitHub 登录页与 API 从本机返回 HTTP 200；系统与 Git 代理均为 `127.0.0.1:7897`；GitHub Desktop 3.6.6 / 3.7.1 日志显示账号 `VGreenHand` 已登录且成功推送，只有统计上报 403。先前“登录失败、打不开页面”未在日志中复现；用默认浏览器 Edge 打开 `https://github.com/login` 后页面正常渲染，维护者手动登录完成。安全边界：未读取、未输出任何令牌或密钥。
- 凭据：`git credential-manager get` 返回 `host=github.com`、`username=VGreenHand` 且凭据可取；`GIT_TERMINAL_PROMPT=0 GCM_INTERACTIVE=Never git push --dry-run origin feat/android-autoalign` 退出码 0（`Everything up-to-date`），确认可免界面推送。
- 自动推送：新增 `.agents/git/post-commit` 与 `.agents/git/install.ps1`，并在本机执行安装；模板复制到 `.git/hooks/post-commit` 后 SHA256 一致，`bash -n` 退出码 0。hook 只推 `origin` 当前分支，不推 `upstream`、不 force，只处理 `main` / `feat/*` / `fix/*` / `docs/*` / `chore/*` / `codex/*`；失败保留本地提交并报错。跳过单次推送用 `SKIP_AUTO_PUSH=1`。临时裸仓库测试：自动推送后远端与本地提交一致，设置跳过变量后远端不变、本地领先。
- 说明：自动推送只在安装过 hook 的克隆中生效，GitHub Desktop 自己的推送按钮不依赖 hook；`git commit --no-verify` 同样不会触发。另一台开发机拉取 `main` 后需执行一次 `powershell -ExecutionPolicy Bypass -File .agents\git\install.ps1`。
- 验证：`git diff --check` 通过；hook 模板与安装后文件哈希一致；`tools/README.md` 已补安装与跳过说明。`PROGRESS.md` 为 71,878 B，超过 60 KB 阈值，但主账本只有 12.25–12.43 共 19 条流水，少于保留窗口 20 条，无段可切，本次不轮转。
- 遗留：本条提交由新安装的 hook 自动推送，推送结果需在提交后核对 `origin/main`；T3.1 双机真机验收仍未执行。
