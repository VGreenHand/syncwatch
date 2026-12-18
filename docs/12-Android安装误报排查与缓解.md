# Android 安装被提示「恶意软件」的排查与缓解（issue #8）

> 结论先说：**这个提示不能 100% 消除**。它是「自签名 + 未知来源侧载」的必然结果，
> 不是包里有恶意行为。本文把能消除的诱因逐条改掉，并给出用户侧的自证与绕行办法。
> 实测记录：v1.0.3 清完代码侧特征后**依然报毒**；已知为**华为、OPPO 系统**误报（其安全检测有
> 腾讯、360 提供支持，厂商自身也在纵容）。**误报申诉 / 上报没有实际意义，本文不再把它当解决方案。**

## 1. 先查了什么（都是实测，不是猜）

工具：`apksigner verify --print-certs --verbose` 与 `aapt2 dump badging / dump xmltree`。

| 项 | 修复前实测 | 说明 |
|---|---|---|
| v2 / v3 签名 | ✅ 都有（`Verified using v2/v3 scheme: true`） | 签名方案本身没问题 |
| v1（JAR）签名 | ❌ 无（`v1 scheme: false`） | minSdk 24 时 AGP 会忽略 v1，实测也确实没有。但 `build.gradle` 里写的是 `enableV1Signing true`——**代码与实际产物不一致**，已改成显式 `false` |
| 证书 | `CN=SyncWatch, OU=Mobile, O=SyncWatch, L=Chengdu, ST=Sichuan, C=CN`，RSA 2048，自签名 | 自签名是"非商店应用"的客观事实，改不了 |
| `debuggable` | ❌ 无（清单里没有该标记 = false） | 已确认 release 不是 debug 包 |
| v2 之后的 `android:usesCleartextTraffic="true"` | 存在 | **冗余**：有 `networkSecurityConfig` 时该属性本来就被忽略。静态扫描器却会把它记成"允许明文"的加分项，已删除（行为不变，明文放行规则仍由 NSC 决定） |
| 权限 | `INTERNET` / `ACCESS_NETWORK_STATE` / `WAKE_LOCK` / `RECORD_AUDIO` + livekit 合并进来的 `BLUETOOTH`(≤30)、`MODIFY_AUDIO_SETTINGS`、`DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | 见下文：`ACCESS_NETWORK_STATE` **不能去** |
| 明文流量 | `base-config cleartextTrafficPermitted="true"` | **必须保留**：服务器地址由用户自己填，写死域名白名单会让"换成朋友的服务器"直接连不上（见 `network_security_config.xml` 里的注释） |

### 为什么 `ACCESS_NETWORK_STATE` 不能删

合并清单报告（`app/build/outputs/logs/manifest-merger-debug-report.txt`）显示这一条**由
`io.livekit:livekit-android:2.30.0` 自己声明并依赖**：

```
uses-permission#android.permission.ACCESS_NETWORK_STATE
  MERGED from [io.livekit:livekit-android:2.30.0] .../livekit-android-2.30.0/AndroidManifest.xml:22
```

它是 WebRTC 网络监视器（切网/断网后重连语音）的前置条件，用
`tools:node="remove"` 硬删会在语音链路里抛 `SecurityException`。保留，但在这里留档，
免得下一个人看到"多余的权限"又去删一遍。

## 2. 本轮改了哪些（能消除的诱因）

1. `AndroidManifest.xml`
   - 删除冗余的 `android:usesCleartextTraffic="true"`（行为不变，NSC 生效）；
   - 为 `ACCESS_NETWORK_STATE` 补上"来自 livekit，不可删"的注释。
2. `res/xml/network_security_config.xml`
   - 补充"为什么必须放开明文、以及做了哪些补偿"的注释。
3. `app/build.gradle`（`signingConfigs.release`）
   - `enableV1Signing false`（显式）：让配置与产物一致，也不再给"老旧签名"留口实；
   - v2 / v3 保持开启，`debuggable false` 保持。

> ⚠️ **改动不会自动生效**：`dist/` 里现成的 `*-v1.0.1.apk` 是修复前打的包，
> 需要重新执行 `android\build-apk.bat` 才会带上这些改动。按要求我没有动 `dist/`。

## 3. 用户侧怎么绕过 / 怎么自证清白

1. **装之前核对指纹**（最关键的一步）：用 `apksigner verify --print-certs <apk>` 看
   certificate SHA-256 是否与发布页里登记的一致——
   `e04423570b94f7dea7070b2fdbbb7eebf359ff68b32c88211b11604a5325fb71`。
   指纹对得上，说明包没被替换。
2. 系统提示"恶意软件/风险应用"时选「仍要安装」；国产管家类（腾讯手机管家 / 应用宝 /
   华为应用市场）会给一个"未知来源应用"的二次确认，属正常行为。
3. **误报申诉 / 上报基本没用**：目前已知是**华为、OPPO 系统**误报（这两家的安全检测背后有腾讯、360 提供支持），厂商自己也在纵容「非商店应用先按风险处理」；个人开发者的申诉 / 上报石沉大海或只收到模板回复，删不删检测名不可控，不必在这上面浪费时间。
4. 想彻底摆脱这类提示只有两条路：上架应用商店（需要软著/资质、备案），或走企业/内部签名分发（MDM 受信证书）；对个人自用/朋友分发来说，现实做法就是「仍要安装 / 解除管控」或换台限制少的手机。两者都超出本轮范围，属于后续动作。

## 3.1 v1.0.3 补充排查：被漏掉的录屏服务组件（2026-12-18）

v1.0.2 装机后仍被腾讯手机管家报 `Android.Virus.Gray.BulimiaTGen.F.EYXW.Malware`（风险等级高、标签「恶意行为」）。对 v1.0.2 正式包做二次审计后发现：

- **合并清单里仍有一个录屏前台服务**：`io.livekit.android.room.track.screencapture.ScreenCaptureService`（`foregroundServiceType=mediaProjection`，`enabled=true`、`stopWithTask=true`），随 `io.livekit:livekit-android:2.30.0` 的 AAR 清单一并合并进包。
- **根因**：上一轮只对 `CAMERA` / `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PROJECTION` 三条 **uses-permission** 做了 `tools:node="remove"`，而 `<service>` **组件本身**没有移除——权限删了组件还在。
- **它完全没用**：全仓无 `MediaProjection` / 录屏调用，`VoiceClient` 连接参数 `audio=false, video=false`，只走麦克风语音；组件从未被启动。但静态扫描器会把「语音/视频类 App 携带录屏服务」当作高危特征。
- **修复（v1.0.3）**：在 `AndroidManifest.xml` 的 `<application>` 内新增

  ```xml
  <service
      android:name="io.livekit.android.room.track.screencapture.ScreenCaptureService"
      tools:node="remove" />
  ```

- **实测验证**（临时目录完整 Gradle `assembleRelease`）：
  - 修复前基线包合并清单含 `ScreenCaptureService`，修复后**不存在**（全清单无任何 `<service>`）；
  - `uses-permission` 列表仍为 7 条，逐条与修复前一致（`INTERNET` / `ACCESS_NETWORK_STATE` / `WAKE_LOCK` / `RECORD_AUDIO` / livekit 的 `BLUETOOTH`(≤30)、`MODIFY_AUDIO_SETTINGS`、`DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`）；
  - 正式包仍为 v2+v3 签名、非 debuggable、无 `usesCleartextTraffic`；证书指纹不变（同密钥可覆盖升级）。
- **如实说明**：本项目当前 `minifyEnabled false`（未开 R8），LiveKit SDK 的 `ScreenCapture*` 类仍留在 dex 中，只是没有任何清单声明与调用入口；要连 dex 死类一起删需开启混淆并做真机语音回归，本轮未做。
- **仍然不能保证根治**：`BulimiaTGen` 是腾讯病毒库对自签名/未知来源包的已知误报家族（云端证书信誉机制），甚至存在「头两天正常、之后统一打标」的案例。源码侧可消除的高危特征已清完；申诉 / 上报实测没有实际意义，不再列为解决方案。
- **v1.0.3 实测结果（用户反馈）**：装到手机上**依然报毒**。移除 `ScreenCaptureService` 后腾讯云端判定没有变化，说明代码侧特征已不是决定因素；**目前已知为华为、OPPO 系统误报**（其安全能力由腾讯、360 等提供支持，厂商自身也在纵容），纯改代码的路到此为止；现实只有「仍要安装 / 解除管控」、换机，或上架商店获得信誉背书。

## 4. 还没做 / 已放弃（留给后续）

- `versionCode` 已在 v1.0.3 抬到 14（`versionName "1.0.3"`），`android/build-apk.bat` 的 `VER` 也同步为 `v1.0.3`。
- 已由用户真机复测：v1.0.3 安装后仍被提示风险/报毒（v1.0.2 同），已知华为、OPPO 系统误报。
- **已放弃：误报申诉 / 上报**——流程不透明、结果不可控，华为/OPPO 的拦截背后是腾讯、360 的安全能力且厂商自身纵容，对个人开发者没有实际意义。
- 未开启 R8/混淆（dex 中仍保留未使用的 LiveKit 录屏类，见 §3.1）。
