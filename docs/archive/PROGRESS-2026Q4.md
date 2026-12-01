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

