> **[历史流水]** 记录当时做了什么，可查证；开工依据见主账本与文档权威图。

## 12. 交接流水（归档：12.1–12.12）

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

