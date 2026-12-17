//go:build windows

package main

import (
	"encoding/json"
	"syscall"
	"testing"
)

// 本文件覆盖 issue #9（窗口置顶）与 #10（关窗最小化到托盘）里"不靠手测也能验"的部分：
//   1) 新配置字段的缺省值 / 零值语义（旧 config.json 读进来仍能跑）；
//   2) 局部保存不会把置顶、托盘开关打回默认；
//   3) 关窗判定：默认隐藏、用户点了退出才放行、显式关掉开关就退出；
//   4) 托盘定长缓冲区拷贝不越界、不丢结尾 0。

func TestConfigWindowFlagsDefaults(t *testing.T) {
	// 老配置文件没有这两个字段
	legacy := []byte(`{"server":"example.com:8995","name":"阿豆","lastVideo":"D:\\a.mp4"}`)
	var c Config
	if err := json.Unmarshal(legacy, &c); err != nil {
		t.Fatalf("旧配置应当能解析: %v", err)
	}
	normalizeConfig(&c)

	if c.alwaysOnTop() {
		t.Errorf("缺 alwaysOnTop 应为 false（默认不置顶）")
	}
	if !c.closeToTray() {
		t.Errorf("缺 closeToTray 应为 %v（issue #10：关窗默认隐藏到托盘）", DefaultCloseToTray)
	}
	if c.AlwaysOnTop == nil || c.CloseToTray == nil {
		t.Errorf("缺省值必须落成非 nil 指针，否则 GetConfig() 会返回 null")
	}
}

func TestConfigWindowFlagsZeroValuesAreLegal(t *testing.T) {
	off := false
	on := true
	c := Config{AlwaysOnTop: &on, CloseToTray: &off}
	normalizeConfig(&c)
	if !c.alwaysOnTop() {
		t.Errorf("显式置顶不应被默认值覆盖")
	}
	if c.closeToTray() {
		t.Errorf("显式关闭「关窗最小化到托盘」不应被恢复成 true")
	}
}

func TestSaveConfigPartialKeepsWindowFlags(t *testing.T) {
	t.Setenv("SYNCWATCH_AUTO_VIDEO", "1") // 调试模式：只改内存，不写用户目录
	a := NewApp()
	a.cfg = Config{Server: "example.com:8995", Name: "阿豆"}
	normalizeConfig(&a.cfg)

	// 前端点「置顶」：只提交 alwaysOnTop
	on := true
	if err := a.SaveConfig(Config{AlwaysOnTop: &on}); err != nil {
		t.Fatalf("SaveConfig 失败: %v", err)
	}
	a.mu.Lock()
	got := a.cfg
	a.mu.Unlock()
	if !got.alwaysOnTop() {
		t.Errorf("alwaysOnTop 应为 true，got %v", got.alwaysOnTop())
	}
	if !got.closeToTray() {
		t.Errorf("只改置顶不应把 closeToTray 打回默认之外的零值")
	}
	if got.Server != "example.com:8995" || got.Name != "阿豆" {
		t.Errorf("局部保存打掉了其它字段: %+v", got)
	}

	// 前端关掉「关窗最小化到托盘」：只提交 closeToTray
	off := false
	if err := a.SaveConfig(Config{CloseToTray: &off}); err != nil {
		t.Fatalf("SaveConfig 失败: %v", err)
	}
	a.mu.Lock()
	got = a.cfg
	a.mu.Unlock()
	if got.closeToTray() {
		t.Errorf("closeToTray 应为 false，got %v", got.closeToTray())
	}
	if !got.alwaysOnTop() {
		t.Errorf("只改托盘开关不应把置顶状态清掉")
	}
}

func TestCloseDecisionHidesUntilQuitRequested(t *testing.T) {
	a := NewApp()
	normalizeConfig(&a.cfg)
	if !a.shouldHideOnClose() {
		t.Fatalf("默认配置下关窗应隐藏到托盘，而不是退出进程")
	}

	// 用户点了「退出程序」：这一次必须放行，否则托盘里退不掉
	a.RequestQuit() // a.ctx 为 nil 时只置标志，正好可以单测
	if a.shouldHideOnClose() {
		t.Fatalf("RequestQuit 之后关窗必须放行（prevent=false）")
	}
	if !a.isQuitting() {
		t.Errorf("RequestQuit 应把 quitting 置为 true")
	}
}

func TestCloseDecisionRespectsUserSetting(t *testing.T) {
	a := NewApp()
	off := false
	a.cfg.CloseToTray = &off
	normalizeConfig(&a.cfg)
	if a.shouldHideOnClose() {
		t.Fatalf("用户关掉「最小化到托盘」后，关窗应直接退出")
	}
}

func TestTrayNotStartedInUnitTests(t *testing.T) {
	// 单测里没有真正的窗口线程/托盘，beforeClose 必须因此拒绝隐藏窗口，
	// 否则窗口藏起来却没有恢复入口。
	if trayAvailable() {
		t.Fatalf("未调用 startTray 前 trayAvailable() 必须为 false")
	}
	// stopTray / trayBalloon 在托盘没起来时也必须可以安全调用（幂等）
	stopTray()
	stopTray()
	trayBalloon("标题", "正文")
}

func TestCopyUTF16TruncatesAndTerminates(t *testing.T) {
	// 短串：原样复制且以 0 结尾，尾部保持干净
	var buf [8]uint16
	copyUTF16(buf[:], "一起看")
	got := syscall.UTF16ToString(buf[:])
	if got != "一起看" {
		t.Errorf("短串应原样复制，got %q", got)
	}
	for _, v := range buf[3:] {
		if v != 0 {
			t.Errorf("结尾之后必须清 0，got %v", buf)
			break
		}
	}

	// 超长串：截断到缓冲区容量 - 1，绝不越界
	var small [4]uint16
	copyUTF16(small[:], "这是一段明显超过缓冲区的超长提示文本")
	if small[len(small)-1] != 0 {
		t.Errorf("超长串也必须以 0 结尾，否则 Win32 会读越界: %v", small)
	}
	if syscall.UTF16ToString(small[:]) == "" {
		t.Errorf("截断后不应变成空串: %v", small)
	}

	// 空缓冲区：直接返回，不 panic
	copyUTF16(nil, "ignored")
	copyUTF16([]uint16{}, "ignored")
}
