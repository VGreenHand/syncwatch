//go:build windows

package main

import (
	"os"
	"testing"
)

// issue #5：语音设备列表只剩「默认设备」的根因是"没授权 → enumerateDevices 拿不到 deviceId/label"。
// WebView2 侧的解法是给浏览器进程补一个"媒体权限自动通过"的启动参数；这里守两件事：
//   1) 没有该参数时补上（并且真的写进了环境变量，WebView2 读的就是它）；
//   2) 用户自己设过就不动（别把排障用的参数覆盖掉）。

func TestEnsureWebview2BrowserArgs(t *testing.T) {
	t.Setenv("WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS", "")

	got := ensureWebview2BrowserArgs()
	if got != webview2MediaPermissionArgs {
		t.Fatalf("空环境应补上媒体权限参数，got %q", got)
	}
	if env := os.Getenv("WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS"); env != webview2MediaPermissionArgs {
		t.Errorf("参数必须写进环境变量（WebView2 读它），got %q", env)
	}
	if webview2MediaPermissionArgs != "--use-fake-ui-for-media-stream" {
		t.Errorf("参数名写错了会导致静默失效: %q", webview2MediaPermissionArgs)
	}
}

func TestEnsureWebview2BrowserArgsKeepsUserValue(t *testing.T) {
	t.Setenv("WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS", "--disable-gpu")

	got := ensureWebview2BrowserArgs()
	if got != "--disable-gpu" {
		t.Fatalf("用户已设置时不应改动，got %q", got)
	}
	if env := os.Getenv("WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS"); env != "--disable-gpu" {
		t.Errorf("环境变量被覆盖了，got %q", env)
	}
}
