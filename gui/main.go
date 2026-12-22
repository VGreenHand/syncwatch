package main

import (
	"embed"
	"os"
	"strings"

	"github.com/wailsapp/wails/v2"
	"github.com/wailsapp/wails/v2/pkg/options"
	"github.com/wailsapp/wails/v2/pkg/options/assetserver"
	"github.com/wailsapp/wails/v2/pkg/options/windows"
)

//go:embed all:frontend/dist
var assets embed.FS

// webview2MediaPermissionArgs 是 issue #5（语音设备列表只显示「默认设备」）用到的 WebView2 参数。
//
// 为什么需要它：WebView2（Chromium）在页面**还没拿到媒体权限**时，
// enumerateDevices() 返回的 deviceId / label 全是空串，前端过滤后设备下拉就只剩
// 首项「系统默认」——表现为"只显示默认设备，选不到真实麦克风/扬声器"。
// WebView2 默认弹一个原生权限框，弹框时机不受控；这个参数让媒体权限自动通过
// （注意：`--use-fake-ui-for-media-stream` 是"自动同意权限"，不是假设备，
// 假设备是另一个 `--use-fake-device-for-media-stream`，不要混）。
const webview2MediaPermissionArgs = "--use-fake-ui-for-media-stream"

// ensureWebview2BrowserArgs 把上面的参数补进 WebView2 启动参数。
// 用户自己设了 WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS 时一律不动（尊重用户的排障设置）。
func ensureWebview2BrowserArgs() string {
	cur := strings.TrimSpace(os.Getenv("WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS"))
	if cur != "" {
		return cur
	}
	_ = os.Setenv("WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS", webview2MediaPermissionArgs)
	return webview2MediaPermissionArgs
}

func main() {
	// 必须赶在 wails.Run 之前：WebView2 环境在那一步创建
	ensureWebview2BrowserArgs()

	app := NewApp()

	err := wails.Run(&options.App{
		Title:     "一起看 · SyncWatch",
		Width:     1120,
		Height:    720,
		MinWidth:  900,
		MinHeight: 600,
		AssetServer: &assetserver.Options{
			Assets: assets,
		},
		BackgroundColour: &options.RGBA{R: 16, G: 18, B: 22, A: 1},
		OnStartup:        app.startup,
		OnDomReady:       app.domReady,
		// issue #10：关窗默认不退出，隐藏到系统托盘继续后台运行（见 app.go beforeClose）。
		OnBeforeClose: app.beforeClose,
		// 真正退出时释放 mpv / 同步连接 / 托盘图标，避免残留进程。
		OnShutdown: app.shutdown,
		Bind: []interface{}{
			app,
		},
		Windows: &windows.Options{
			// WebView2 背景设为透明，才能把 HTML 控制条叠在 mpv 画面上。
			// 窗口本身保持不透明（WindowIsTranslucent=false），避免整窗 layered 带来的
			// 命中测试与性能问题。
			WebviewIsTransparent: true,
			WindowIsTranslucent:  false,
			DisableWindowIcon:    false,
		},
	})

	if err != nil {
		println("Error:", err.Error())
	}
}
