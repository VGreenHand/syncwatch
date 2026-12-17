# Android 安装被提示「恶意软件」的排查与缓解（issue #8）

> 结论先说：**这个提示不能 100% 消除**。它是「自签名 + 未知来源侧载」的必然结果，
> 不是包里有恶意行为。本文把能消除的诱因逐条改掉，并给出用户侧的验证与申诉办法，
> 免得下次再从头查一遍。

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
3. 被整包拦截时，把 APK 的 SHA-256 + 上述证书指纹提交给安全厂商申诉加白
   （腾讯手机管家「误报申诉」、360、华为均提供在线申诉入口）。
4. 想彻底摆脱这类提示只有两条路：上架应用商店（需要软著/资质），或走企业/内部签名
   分发（MDM 受信证书）。两者都超出本轮范围，属于后续动作。

## 4. 还没做（留给后续）

- `versionCode` 已在 v1.0.2 抬到 13（`versionName "1.0.2"`），`android/build-apk.bat` 的 `VER` 也同步为 `v1.0.2`。
- 没有在真机上复测"安装是否还提示风险"（本机无 Android 设备，模拟器不产生这类提示）。
