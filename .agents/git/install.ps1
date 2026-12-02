# 安装 .agents/git 下的 Git hooks 到当前仓库的 .git/hooks。
# 用法：
#   powershell -ExecutionPolicy Bypass -File .agents\git\install.ps1
#   powershell -ExecutionPolicy Bypass -File .agents\git\install.ps1 -Uninstall
param(
    [switch]$Uninstall
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new()

$repo = (& git -C $PSScriptRoot rev-parse --show-toplevel 2>$null)
if (-not $repo) {
    throw "找不到 Git 仓库：$PSScriptRoot"
}

$hooksDir = Join-Path $repo ".git\hooks"
$target = Join-Path $hooksDir "post-commit"
$source = Join-Path $PSScriptRoot "post-commit"

if ($Uninstall) {
    if (Test-Path $target) {
        Remove-Item -LiteralPath $target
        Write-Host "Removed $target"
    } else {
        Write-Host "Not installed: $target"
    }
    exit 0
}

New-Item -ItemType Directory -Force -Path $hooksDir | Out-Null
Copy-Item -LiteralPath $source -Destination $target -Force
Write-Host "Installed auto-push hook: $target"
Write-Host "Skip one commit: `$env:SKIP_AUTO_PUSH='1'; git commit ..."
