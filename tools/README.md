# 联调工具（不是产品代码）

> 自动推送的 hook 模板在 `.agents/git/`，安装方法见文末「自动推送」；模板只存在于 `main`，不进功能分支。

改完服务端或协议，用这两个小程序做回归，比开播放器快得多。

## sim —— 模拟成员

```bash
cd tools/sim
go run . -role a -room TEST01          # 成员 A：建房间 + 待在房里打印收到的广播
go run . -role b -room TEST01          # 成员 B：依次发 play/pause/seek
```

| 参数 | 默认 | 说明 |
|------|------|------|
| `-role` | b | `a`=创建者等待并打印；`b`=加入并发指令 |
| `-addr` | 127.0.0.1:8995 | 服务器地址 |
| `-room` | TEST01 | 房间码 |

## ctl —— 单条指令遥控器

```bash
cd tools/ctl
go run . -room TEST01 -name remote -cmd play  -pos 30
go run . -room TEST01 -name remote -cmd pause -pos 45
go run . -room TEST01 -name remote -cmd seek  -pos 120
```

| 参数 | 默认 | 说明 |
|------|------|------|
| `-room` | 必填 | 房间码 |
| `-name` | remote | 以什么昵称加入 |
| `-cmd` | play | `play` / `pause` / `seek` |
| `-pos` | 0 | 目标进度（秒） |
| `-addr` | 127.0.0.1:8995 | 服务器地址 |

典型用法：手机上开着 App 进房，然后用 `ctl` 在电脑上发指令，观察手机是否跟随。

## 自动推送（本机 Git hook）

仓库内只保留 hook 模板；安装后，每次 `git commit` 会把当前分支推到 `origin` 的同名分支，不再需要打开 GitHub Desktop。

```powershell
powershell -ExecutionPolicy Bypass -File .agents\git\install.ps1
```

- 只推 `origin`，不推 `upstream`，也不 force。
- 只处理 `main`、`feat/*`、`fix/*`、`docs/*`、`chore/*`、`codex/*`；其他分支不动。
- 需要临时跳过时：`$env:SKIP_AUTO_PUSH='1'; git commit ...`。
- 推送失败不会回滚本地提交，会在终端报错；网络或凭据恢复后执行一次 `git push` 即可。
