//go:build windows

package main

import (
	"testing"
)

// QA P2-2：explorer.exe 崩溃/重启后系统会广播 TaskbarCreated，托盘图标会消失。
// 窗口若正隐藏在托盘，进程还活着却没有任何可见入口 —— 所以必须在收到这条消息时
// 重新 Shell_NotifyIcon(NIM_ADD)。
//
// WndProc 本身依赖真实窗口过程，单测没法直接喂消息，因此把「消息号注册」与
// 「收到 TaskbarCreated → 重挂图标」拆成 registerTrayTaskbarMessage / trayHandleMessage 两个函数，
// 并让 trayReAddIcon 可注入替身，这里逐个钉住。

func TestRegisterTrayTaskbarMessageIsStable(t *testing.T) {
	if trayTaskbarCreatedName != "TaskbarCreated" {
		t.Fatalf("消息名写错就永远收不到广播: %q", trayTaskbarCreatedName)
	}
	first := registerTrayTaskbarMessage()
	if first == 0 {
		t.Fatal("RegisterWindowMessageW(\"TaskbarCreated\") 应返回非 0 消息号")
	}
	if second := registerTrayTaskbarMessage(); second != first {
		t.Errorf("重复注册应返回同一个消息号（幂等），got %d / %d", first, second)
	}
}

func TestTrayHandleMessageIgnoresUnrelatedMessages(t *testing.T) {
	if msg := registerTrayTaskbarMessage(); msg == 0 {
		t.Skip("当前环境注册不到 TaskbarCreated 消息号")
	}
	// 普通窗口消息必须原样交给 DefWindowProc，不能当成 TaskbarCreated 处理
	for _, msg := range []uint32{0, wmTray, 0x0001, 0x0010} {
		if trayHandleMessage(msg) {
			t.Errorf("消息 %#x 不该被托盘当作 TaskbarCreated 处理", msg)
		}
	}
}

func TestTrayHandleMessageReAddsIconOnTaskbarCreated(t *testing.T) {
	msg := registerTrayTaskbarMessage()
	if msg == 0 {
		t.Skip("当前环境注册不到 TaskbarCreated 消息号")
	}

	calls := 0
	orig := trayReAddIcon
	trayReAddIcon = func() bool {
		calls++
		return true
	}
	t.Cleanup(func() { trayReAddIcon = orig })

	if !trayHandleMessage(msg) {
		t.Fatal("TaskbarCreated 必须被识别并处理（WndProc 据此返回 0）")
	}
	if calls != 1 {
		t.Errorf("收到 TaskbarCreated 应恰好重挂一次图标，实际 %d 次", calls)
	}

	// 重挂失败也不能 panic / 不能重复调用
	trayReAddIcon = func() bool {
		calls++
		return false
	}
	if !trayHandleMessage(msg) {
		t.Errorf("即使重挂失败，这条消息也算已处理，避免掉进 DefWindowProc")
	}
	if calls != 2 {
		t.Errorf("失败分支应只尝试一次，累计 %d 次", calls)
	}
}

func TestReAddTrayIconWithoutTrayDoesNothing(t *testing.T) {
	// 单测里没起托盘：重挂必须安全地返回 false（不去碰 Shell_NotifyIcon）
	if reAddTrayIcon() {
		t.Fatal("托盘未创建时 reAddTrayIcon 必须返回 false")
	}
}
