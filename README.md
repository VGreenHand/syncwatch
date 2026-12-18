# 一起看 · SyncWatch

> 2~5 人异地同步观看**各自本地已有**的视频：播放、暂停、拖动进度实时对齐，谁操作的会立刻提示。
> **视频数据一字节都不上传**，服务器只转发几十字节的同步指令。

<p>
<a href="https://github.com/yangnicejin/syncwatch/actions/workflows/build.yml"><img alt="build" src="https://github.com/yangnicejin/syncwatch/actions/workflows/build.yml/badge.svg"></a>
<img alt="server" src="https://img.shields.io/badge/server-Go%201.21-00ADD8">
<img alt="windows" src="https://img.shields.io/badge/Windows-mpv%20IPC-0078D4">
<img alt="android" src="https://img.shields.io/badge/Android-Kotlin%20%2B%20Media3-3DDC84">
<img alt="license" src="https://img.shields.io/badge/license-MIT-green">
</p>

**当前版本：[v1.0.3](https://github.com/yangnicejin/syncwatch/releases/tag/v1.0.3)** · [下载最新版](https://github.com/yangnicejin/syncwatch/releases) · [更新日志](CHANGELOG.md) · [全部文档](docs/)

## 一句话

每个人电脑 / 手机里本来就有同一个片子，网络上只同步「播放 / 暂停 / 拖到 12:34」这几条指令。没有视频流量、没有 PCDN 风险，1 核 1G 云主机就够；Windows 与 Android 可以混在同一个房间里。

| 特性 | 说明 |
|---|---|
| 零视频流量 | 只有 JSON 信令，单房间实测 < 2 KB/s；看两个小时全房间总流量不到 1 MB |
| 无 PCDN 风险 | 架构上不存在家庭宽带上行分发视频的形态 |
| 全格式播放 | Windows 用 mpv（ffmpeg 系），RMVB / MKV / HEVC / 外挂字幕都能放 |
| 跨端互通 | Windows 与 Android 同一套协议，可同房 |
| 服务端权威 | 暂停竞态、进度漂移由服务器裁决，不靠客户端互相同步 |
| 成员可见 | 谁在线、谁在缓冲、谁暂停了，界面实时显示并标出操作者 |
| 极轻部署 | 服务端是单文件 Go 程序，Docker 或裸二进制都能跑 |

## 架构

```
        ┌──────────────────────────────────────────────┐
        │         ECS / 任意云主机（1 核 1G 够用）           │
        │  syncwatch-server（Go）：房间 · 权威状态 · 漂移纠偏  │
        └───────▲───────────────────────▲──────────────┘
                │ ws:// 信令 < 2KB/s      │
        ┌───────┴────────┐      ┌────────┴─────────┐
        │ Windows 客户端   │      │ Android 客户端    │
        │ mpv + JSON IPC  │      │ Media3 ExoPlayer │
        └───────┬────────┘      └────────┬─────────┘
                │                        │
          本地视频文件               本地视频文件
        （不传输、不上传、不外发、不互传）
```

> **红线**：永远不要加入客户端之间传视频、或服务器分发文件的逻辑。详见 [docs/01-方案设计.md](docs/01-方案设计.md)。

## 快速开始

**1. 起服务端**（有公网 IP 的服务器，安全组放行 TCP 8995）

```bash
cd server
cp .env.example .env
docker compose up -d --build     # 不想用 Docker：go build -o syncwatch-server . && PORT=8995 ./syncwatch-server
curl http://127.0.0.1:8995/health   # {"status":"ok","rooms":0}
```

部署细节（镜像源、systemd、升级、迁移、加固）→ [docs/03-服务端部署.md](docs/03-服务端部署.md)

**2. 下载客户端**（[Releases](https://github.com/yangnicejin/syncwatch/releases)）

| 平台 | 下载 | 说明 |
|---|---|---|
| Windows 推荐 | `syncwatch-windows-gui-v1.0.3.zip` | 图形版，含 mpv + WebView2 安装程序，解压双击「开始一起看.bat」 |
| Windows 排障 | `syncwatch-windows-portable.zip` | 控制台版，日志直白 |
| Android | `syncwatch-android-v1.0.3-release.apk` | Android 7.0+，正式签名（v2+v3），versionCode 14 |

> 公开包**不含服务器地址**：首次运行自己填（exe 同目录放 `server.txt` 写 `你的IP:8995`，或 Android 表单里填）。图形版需要 WebView2 运行时（Win10/11 一般自带，包内安装器兜底）。私用包（含地址、解压即用）由维护者另外点对点分发。

**3. 一起看**

1. 一个人「创建房间」，把页面顶部 6 位房间码发给朋友；
2. 朋友「加入房间」填同一个房间码，选**同一份片源**（时长必须一致）；
3. 谁按播放 / 暂停 / 拖动，另一端立刻同步，并标出是谁操作的。

> 两边的服务器地址必须完全一致；填了不存在的房间码时服务器会新建同码房间，界面会醒目提示。

语音配置、自己从源码构建、控制台版参数、手势说明与常见问题 → [docs/13-使用与构建详解.md](docs/13-使用与构建详解.md)

## 文档导航

| 想知道什么 | 看这里 |
|---|---|
| 完整上手、自己构建、语音、FAQ、已知限制 | [docs/13-使用与构建详解.md](docs/13-使用与构建详解.md) |
| 版本演进、计划中版本 | [CHANGELOG.md](CHANGELOG.md) |
| 为什么这么设计 / PCDN 风险分析 | [docs/01-方案设计.md](docs/01-方案设计.md) |
| 同步协议（改协议必看） | [docs/02-同步协议.md](docs/02-同步协议.md) |
| 服务端部署 / 加固 / 迁移 | [docs/03-服务端部署.md](docs/03-服务端部署.md) |
| Windows 图形版 / Android 设计与实施 | [docs/06-Windows客户端GUI设计.md](docs/06-Windows客户端GUI设计.md) · [docs/07-Android客户端现代化UI设计.md](docs/07-Android客户端现代化UI设计.md) · [docs/08-Android客户端现代化UI实施.md](docs/08-Android客户端现代化UI实施.md) |
| Android 安装误报排查与申诉 | [docs/12-Android安装误报排查与缓解.md](docs/12-Android安装误报排查与缓解.md) |
| 目录结构、仓库边界、同步原理、协议速查、配置、技术栈、构建发布、联调测试 | [docs/14-开发与架构.md](docs/14-开发与架构.md) |

## 关于国产手机厂商与腾讯 / 360 的「报毒」拦截（作者吐槽，不吐不快）

先摆事实：**这个项目没有病毒、没有木马、没有后门，全部源码公开**。但装到国产手机上，照样可能被按头教育：

- 腾讯手机管家：`Android.Virus.Gray.BulimiaTGen.F.EYXW.Malware`，风险等级「高」、标签「恶意行为」——名字唬人得像下一秒就要盗你银行卡；
- 应用宝 / 各家自带「手机管家」：轮番弹「风险应用」「建议前往应用商店下载」「未经备案」；
- 360 等安全软件跟着复读一遍「发现病毒」；
- 严重时直接拦截安装，甚至把包删掉。

**为什么？跟你 App 里写了什么基本无关：**

1. **没上架、没备案、没有厂商信誉背书**——国产 ROM 把「应用商店之外的应用」默认当贼防，系统级安装拦截一层接一层，本质是把用户往自家应用商店赶；
2. **自签名证书没有「云端信誉分」**——`CN=SyncWatch` 这种个人开发者的自签证书，在腾讯的云端判定里属于「无法确认开发者身份」，观察期一过，同一类包统一打上 `BulimiaTGen` 这种「gray」灰产检测名。Flutter、uni-app、H5 套壳、原生独立 App 全中过招，代码再干净也没用；
3. **标准玄学、申诉不透明**——同一个包换个签名、换一天上传、换一台手机，结论都可能不一样；按它的「建议」上架，还要软著、备案、隐私合规一条龙。个人开发者想做个小工具，门槛比写代码本身高十倍。

**我们已经把能改的都改了，然后发现这根本不是代码问题：**

- v2 + v3 签名、非 debuggable、删掉冗余的 `usesCleartextTraffic`，连 LiveKit 合进来但从未调用的录屏服务组件 `ScreenCaptureService` 都移除了；
- 结果：**v1.0.3 实测装上去照样报毒**。对，代码层面已经没招了。

所以结论很简单，也很讽刺：**问题出在国产手机厂商与腾讯 / 360 这套「未知来源 = 有罪推定」的侧载拦截和误报机制上，不在这个项目的代码里。** 一边喊开放、一边把「安装非商店应用」做成十层劝退；一边讲创新，一边连用户装个朋友写的看片小工具都要过五关斩六将。国内移动生态对独立开发者的那点苛刻，在这个安装拦截上体现得淋漓尽致。更荒唐的是，被误报的开发者连个说理的地方都难找，只能低声下气去填「误报申诉」，等对方心情好了给个「已去除风险提示」。

**你要装，怎么办：**

- 安装时选「仍要安装 / 允许本次安装 / 解除管控」；被删包就关掉对应安全软件的「实时防护 / 安装监控」再装；
- 去腾讯手机管家「误报申诉」、各厂商「未知来源应用申诉 / 白名单」通道上报（附源码仓库、无恶意行为说明、证书指纹；模板与流程见 [docs/12](docs/12-Android安装误报排查与缓解.md)）——这属于「写申请上报」，不是改代码能解决的；
- 想确认包没被替换：核对证书 SHA-256 指纹 `e04423570b94f7dea7070b2fdbbb7eebf359ff68b32c88211b11604a5325fb71`，或直接照源码自己编；
- 实在受不了国产 ROM 的骚扰，换台能自由装包的手机，或者去厂商社区开骂、去反馈——别冲作者来，作者也是受害者，连自己写的 App 都装不上。

## 已知限制（速览）

- 不做视频分发，所有人须自备同一片源（时长一致）
- Windows 一台机器只能跑一个实例（mpv 命名管道固定）；图形版依赖 WebView2 运行时
- 服务端无持久化：进程重启房间清空，空房间 15 分钟回收；明文 `ws://`，信令只含进度和昵称
- 语音是可选组件（需另部署 LiveKit 容器），断了只影响说话、不影响播放同步；未配置时语音入口全部不渲染
- 「说话时压低影片音量」按麦克风电平自适应触发，只降到约 30%，最低保留 8%
- Android 切后台会暂停、回前台不自动播放；平板固定横屏，没有竖屏入口
- Android 安装包自签名 + 侧载，手机管家可能提示「未知来源 / 风险应用」甚至报毒（见上一节）

完整版（含逐条说明）→ [docs/13-使用与构建详解.md](docs/13-使用与构建详解.md#已知限制)

## 许可与免责

MIT License，见 [LICENSE](LICENSE)。

本项目仅同步播放控制指令，不提供、不分发任何视频内容。请确保你观看的片源来源合法。
