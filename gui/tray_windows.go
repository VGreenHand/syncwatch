//go:build windows

package main

import (
	"os"
	"sync"
	"syscall"
	"unsafe"
)

// 本文件实现 issue #10（后台常驻）需要的系统托盘。
//
// 为什么要自己写：
//   - Wails v2.17 的托盘 API（menu.TrayMenu）只在 macOS 生效，Windows 上没有；
//   - 只引入 "关窗就 Hide 窗口" 而不做托盘，用户会丢恢复入口（窗口藏起来后只剩
//     任务管理器能杀进程），所以托盘是后台常驻的前提而不是装饰。
//
// 实现方式沿用 win32.go 的思路：所有窗口操作串到那条专用 OS 线程上执行，
// 这里额外注册一个窗口类、建一个不可见的消息窗口，用 Shell_NotifyIcon 挂图标：
//   托盘图标气泡/右键菜单 → 系统把消息发到该窗口 → 我们在 WndProc 里处理。
//   - 右键：弹菜单（显示主窗口 / 退出程序），用 TPM_RETURNCMD 取回选择，不依赖 WM_COMMAND；
//   - 左键双击：恢复主窗口。
//
// 可靠性约定：托盘起不来只记日志、不影响播放；beforeClose 会先看 trayAvailable()，
// 图标没挂上就**不**隐藏窗口（宁可关掉进程，也不留一个看不见的进程）。

var (
	shell32 = syscall.NewLazyDLL("shell32.dll")

	pShellNotifyIconW = shell32.NewProc("Shell_NotifyIconW")
	pExtractIconExW   = shell32.NewProc("ExtractIconExW")

	pRegisterClassExW       = user32.NewProc("RegisterClassExW")
	pDefWindowProcW         = user32.NewProc("DefWindowProcW")
	pRegisterWindowMessageW = user32.NewProc("RegisterWindowMessageW")
	pCreatePopupMenu        = user32.NewProc("CreatePopupMenu")
	pAppendMenuW            = user32.NewProc("AppendMenuW")
	pTrackPopupMenu         = user32.NewProc("TrackPopupMenu")
	pDestroyMenu            = user32.NewProc("DestroyMenu")
	pGetCursorPos           = user32.NewProc("GetCursorPos")
	pPostMessageW           = user32.NewProc("PostMessageW")
	pLoadIconW              = user32.NewProc("LoadIconW")
)

const (
	trayClassName     = "SyncWatchTrayWindow"
	trayWindowTitle   = "SyncWatchTray"
	trayTooltip       = "一起看 · SyncWatch"
	menuTextShowWin   = "显示主窗口"
	menuTextQuit      = "退出程序"
	trayIconID        = 1
	trayCmdShow       = 1001
	trayCmdQuit       = 1002
	wmTray            = 0x8000 + 1 // WM_APP + 1：Shell_NotifyIcon 的回调消息
	wmRButtonUp       = 0x0205
	wmLButtonDblClk   = 0x0203
	nimAdd            = 0x00000000
	nimModify         = 0x00000001
	nimDelete         = 0x00000002
	nifMessage        = 0x00000001
	nifIcon           = 0x00000002
	nifTip            = 0x00000004
	nifInfo           = 0x00000010
	niifInfo          = 0x00000001
	mfString          = 0x00000000
	mfSeparator       = 0x00000800
	tpmRightButton    = 0x00000002
	tpmBottomAlign    = 0x00000020
	tpmReturnCmd      = 0x00000100
	idiApplication    = 32512
	trayMsgWmNull     = 0x0000
	trayTipBufferLen  = 128
	trayInfoBufferLen = 256
	trayTitleBufLen   = 64

	// trayTaskbarCreatedName 是 explorer 重启后广播的注册消息名（字符串不能改，改了收不到）。
	trayTaskbarCreatedName = "TaskbarCreated"
)

// notifyIconData 对应 Win32 的 NOTIFYICONDATAW（x64 下 976 字节）。
// 中间用 `_ uint32` 显式补齐 8 字节对齐，字段偏移必须与系统头文件一致，
// 否则 Shell_NotifyIcon 会失败（cbSize 不匹配）或读到垃圾数据。
type notifyIconData struct {
	cbSize           uint32
	_                uint32
	hWnd             uintptr
	uID              uint32
	uFlags           uint32
	uCallbackMessage uint32
	_                uint32
	hIcon            uintptr
	szTip            [trayTipBufferLen]uint16
	dwState          uint32
	dwStateMask      uint32
	szInfo           [trayInfoBufferLen]uint16
	uVersion         uint32
	szInfoTitle      [trayTitleBufLen]uint16
	dwInfoFlags      uint32
	guidItem         [16]byte
	hBalloonIcon     uintptr
}

// wndClassExW 对应 WNDCLASSEXW。
type wndClassExW struct {
	cbSize        uint32
	style         uint32
	lpfnWndProc   uintptr
	cbClsExtra    int32
	cbWndExtra    int32
	hInstance     uintptr
	hIcon         uintptr
	hCursor       uintptr
	hbrBackground uintptr
	lpszMenuName  *uint16
	lpszClassName *uint16
	hIconSm       uintptr
}

type trayPoint struct {
	X, Y int32
}

var (
	trayMu       sync.Mutex
	trayHWND     uintptr
	trayIconData notifyIconData
	trayReady    bool
	trayMenuOpen bool
	trayOnShow   func()
	trayOnQuit   func()

	// trayTaskbarCreatedMsg 是 RegisterWindowMessageW("TaskbarCreated") 的消息号（0 = 还没注册/注册失败）。
	trayTaskbarCreatedMsg uint32

	// trayReAddIcon 是"重挂托盘图标"的实现，抽成变量是为了让单测能注入替身
	// （真实实现要调 Shell_NotifyIcon，单测里没有 explorer，只能验调用时机）。
	trayReAddIcon = reAddTrayIcon
)

// registerTrayTaskbarMessage 注册 explorer 的 "TaskbarCreated" 广播消息，返回消息号（0 = 失败）。
// 幂等：同一个字符串拿到的号是固定的，注册过就直接返回缓存值。
func registerTrayTaskbarMessage() uint32 {
	trayMu.Lock()
	defer trayMu.Unlock()
	if trayTaskbarCreatedMsg != 0 {
		return trayTaskbarCreatedMsg
	}
	name, _ := syscall.UTF16PtrFromString(trayTaskbarCreatedName)
	r, _, _ := pRegisterWindowMessageW.Call(uintptr(unsafe.Pointer(name)))
	if r != 0 {
		trayTaskbarCreatedMsg = uint32(r)
	}
	return uint32(r)
}

// trayHandleMessage 处理消息窗口收到的"非托盘回调"消息，返回 true 表示已处理（WndProc 应返回 0）。
//
// 单独抽成函数是为了能单测：WndProc 依赖真实窗口过程，没法在单测里直接喂消息。
// 目前只认一条：explorer.exe 崩溃/重启后系统广播的 TaskbarCreated ——
// 此时托盘图标已经没了，必须自己重新 Shell_NotifyIcon(NIM_ADD)；
// 否则窗口若正隐藏在托盘，进程还活着却没有任何可见入口（issue #10 / QA P2-2）。
func trayHandleMessage(msg uint32) bool {
	trayMu.Lock()
	taskbarCreated := trayTaskbarCreatedMsg
	reAdd := trayReAddIcon
	trayMu.Unlock()
	if taskbarCreated == 0 || msg != taskbarCreated {
		return false
	}
	// 就地重挂，不另起 goroutine：NIM_ADD 是一次很快的调用，也不会再回调我们自己的窗口过程，
	// 所以不会阻塞/递归消息循环（阻塞只会发生在弹菜单那种模态循环里）。
	if reAdd != nil && reAdd() {
		logf("托盘: explorer 重启后已恢复托盘图标")
	} else {
		logf("托盘: explorer 重启后重挂托盘图标失败")
	}
	return true
}

// reAddTrayIcon 重新 Shell_NotifyIcon(NIM_ADD)：explorer 重启后把图标挂回去。
// 复用建图标时存下的那份数据（hWnd/uID/uCallbackMessage/hIcon/szTip 都在里面），
// 只把 uFlags 重置回"NIM_ADD 需要的那三项"，避免 NIM_MODIFY（气泡）留下的 flags 干扰。
func reAddTrayIcon() bool {
	trayMu.Lock()
	ready, nid := trayReady, trayIconData
	trayMu.Unlock()
	if !ready || nid.hWnd == 0 {
		return false
	}
	nid.uFlags = nifMessage | nifIcon | nifTip
	nid.cbSize = uint32(unsafe.Sizeof(nid))
	r, _, _ := pShellNotifyIconW.Call(nimAdd, uintptr(unsafe.Pointer(&nid)))
	return r != 0
}

// trayWndProc 是托盘消息窗口的窗口过程，在 win32.go 的专用 UI 线程上被派发。
var trayWndProc = syscall.NewCallback(func(hwnd uintptr, msg uint32, wparam, lparam uintptr) uintptr {
	// explorer 重启的 TaskbarCreated 广播要先于托盘回调处理（它是注册消息，号不固定）
	if trayHandleMessage(msg) {
		return 0
	}
	if msg == wmTray {
		// 没有启用 NOTIFYICON_VERSION_4 时，lParam 低 16 位就是鼠标/键盘消息号
		switch uint32(lparam) & 0xFFFF {
		case wmRButtonUp:
			showTrayMenu(hwnd)
		case wmLButtonDblClk:
			callTrayHandler(false)
		}
		return 0
	}
	r, _, _ := pDefWindowProcW.Call(hwnd, uintptr(msg), wparam, lparam)
	return r
})

// callTrayHandler 在独立 goroutine 里执行托盘回调：
// WndProc 跑在窗口消息线程上，直接在里面做 WindowShow / Quit 会把这个线程占住。
func callTrayHandler(quit bool) {
	trayMu.Lock()
	f := trayOnShow
	if quit {
		f = trayOnQuit
	}
	trayMu.Unlock()
	if f == nil {
		return
	}
	go f()
}

// showTrayMenu 在鼠标处弹出托盘菜单（阻塞到用户选择或点空白处）。
func showTrayMenu(hwnd uintptr) {
	trayMu.Lock()
	if trayMenuOpen { // 菜单的模态消息循环会再次派发 WM_TRAY，别递归弹第二个
		trayMu.Unlock()
		return
	}
	trayMenuOpen = true
	trayMu.Unlock()
	defer func() {
		trayMu.Lock()
		trayMenuOpen = false
		trayMu.Unlock()
	}()

	// 不先把自己设成前台窗口，点菜单外面时菜单不会消失（Win32 的老规矩）
	pSetForegroundWindow.Call(hwnd)

	menu, _, _ := pCreatePopupMenu.Call()
	if menu == 0 {
		logf("托盘: CreatePopupMenu 失败")
		return
	}
	defer pDestroyMenu.Call(menu)

	showText, _ := syscall.UTF16PtrFromString(menuTextShowWin)
	quitText, _ := syscall.UTF16PtrFromString(menuTextQuit)
	pAppendMenuW.Call(menu, mfString, uintptr(trayCmdShow), uintptr(unsafe.Pointer(showText)))
	pAppendMenuW.Call(menu, mfSeparator, 0, 0)
	pAppendMenuW.Call(menu, mfString, uintptr(trayCmdQuit), uintptr(unsafe.Pointer(quitText)))

	var pt trayPoint
	pGetCursorPos.Call(uintptr(unsafe.Pointer(&pt)))
	// TPM_RETURNCMD：直接用返回值判断点了哪一项，不依赖 WM_COMMAND
	cmd, _, _ := pTrackPopupMenu.Call(menu,
		tpmRightButton|tpmBottomAlign|tpmReturnCmd,
		uintptr(pt.X), uintptr(pt.Y), 0, hwnd, 0)
	pPostMessageW.Call(hwnd, trayMsgWmNull, 0, 0)

	switch int(cmd) {
	case trayCmdShow:
		callTrayHandler(false)
	case trayCmdQuit:
		callTrayHandler(true)
	}
}

// trayAvailable 托盘图标是否真的挂上了。beforeClose 据此决定能不能把窗口藏起来。
func trayAvailable() bool {
	trayMu.Lock()
	defer trayMu.Unlock()
	return trayReady
}

// startTray 创建托盘图标。幂等；失败只记日志（托盘不是播放的必要条件）。
func startTray(onShow, onQuit func()) {
	trayMu.Lock()
	if trayReady {
		trayMu.Unlock()
		return
	}
	trayOnShow, trayOnQuit = onShow, onQuit
	trayMu.Unlock()

	// 注册 explorer 的 TaskbarCreated 广播消息（必须在建消息窗口之前，窗口过程会用到它）：
	// explorer 重启后系统广播这条消息，我们在收到时把托盘图标重新挂回去（QA P2-2）。
	if msg := registerTrayTaskbarMessage(); msg == 0 {
		logf("托盘: 注册 TaskbarCreated 消息失败，explorer 重启后图标不会自动恢复")
	} else {
		logf("托盘: TaskbarCreated 消息号=%d", msg)
	}

	var (
		hwnd uintptr
		nid  notifyIconData
		ok   bool
	)
	runOnUI(func() {
		hInst, _, _ := pGetModuleHandleW.Call(0)
		cls, _ := syscall.UTF16PtrFromString(trayClassName)
		wc := wndClassExW{
			cbSize:        uint32(unsafe.Sizeof(wndClassExW{})),
			lpfnWndProc:   trayWndProc,
			hInstance:     hInst,
			lpszClassName: cls,
		}
		// 重复注册会失败（类已存在），忽略即可，后面建窗口不受影响
		pRegisterClassExW.Call(uintptr(unsafe.Pointer(&wc)))

		title, _ := syscall.UTF16PtrFromString(trayWindowTitle)
		// 不可见、无边框的**顶层**窗口：只用来收托盘回调与系统广播。
		// 注意不能建成 HWND_MESSAGE 消息窗口 —— TaskbarCreated 是 HWND_BROADCAST 广播，
		// 只发给顶层窗口，消息窗口收不到（QA P2-2 依赖这条广播恢复图标）。
		hwnd, _, _ = pCreateWindowExW.Call(
			0,
			uintptr(unsafe.Pointer(cls)),
			uintptr(unsafe.Pointer(title)),
			0,
			0, 0, 0, 0,
			0, 0, hInst, 0,
		)
		if hwnd == 0 {
			logf("托盘: 消息窗口创建失败")
			return
		}

		nid = notifyIconData{
			hWnd:             hwnd,
			uID:              trayIconID,
			uFlags:           nifMessage | nifIcon | nifTip,
			uCallbackMessage: wmTray,
			hIcon:            trayIconHandle(),
		}
		nid.cbSize = uint32(unsafe.Sizeof(nid))
		copyUTF16(nid.szTip[:], trayTooltip)
		r, _, _ := pShellNotifyIconW.Call(nimAdd, uintptr(unsafe.Pointer(&nid)))
		if r == 0 {
			logf("托盘: Shell_NotifyIcon(NIM_ADD) 失败")
			return
		}
		ok = true
	})

	if !ok {
		if hwnd != 0 {
			runOnUI(func() { pDestroyWindow.Call(hwnd) })
		}
		return
	}

	trayMu.Lock()
	trayHWND = hwnd
	trayIconData = nid
	trayReady = true
	trayMu.Unlock()
	logf("托盘: 已创建 hwnd=%d", hwnd)
}

// stopTray 移除托盘图标并销毁消息窗口（退出流程调用，幂等）。
func stopTray() {
	trayMu.Lock()
	ready := trayReady
	hwnd := trayHWND
	nid := trayIconData
	trayReady = false
	trayHWND = 0
	trayOnShow, trayOnQuit = nil, nil
	trayMu.Unlock()

	if !ready {
		return
	}
	runOnUI(func() {
		if nid.hWnd != 0 {
			pShellNotifyIconW.Call(nimDelete, uintptr(unsafe.Pointer(&nid)))
		}
		if hwnd != 0 {
			pDestroyWindow.Call(hwnd)
		}
	})
	logf("托盘: 已移除")
}

// trayBalloon 弹一个气泡提示（隐藏到托盘时告诉用户"程序还在后台跑"）。失败静默。
func trayBalloon(title, text string) {
	trayMu.Lock()
	ready, nid := trayReady, trayIconData
	trayMu.Unlock()
	if !ready {
		return
	}
	nid.uFlags = nifInfo
	nid.dwInfoFlags = niifInfo
	copyUTF16(nid.szInfoTitle[:], title)
	copyUTF16(nid.szInfo[:], text)
	runOnUI(func() {
		pShellNotifyIconW.Call(nimModify, uintptr(unsafe.Pointer(&nid)))
	})
}

// trayIconHandle 取托盘图标：优先用 exe 自带的应用图标，取不到退回系统默认图标。
func trayIconHandle() uintptr {
	if exe, err := os.Executable(); err == nil {
		if p, convErr := syscall.UTF16PtrFromString(exe); convErr == nil {
			var large, small uintptr
			n, _, _ := pExtractIconExW.Call(
				uintptr(unsafe.Pointer(p)), 0,
				uintptr(unsafe.Pointer(&large)), uintptr(unsafe.Pointer(&small)), 1,
			)
			if n > 0 && large != 0 {
				return large
			}
		}
	}
	h, _, _ := pLoadIconW.Call(0, uintptr(idiApplication))
	return h
}

// copyUTF16 把 s 写进定长 UTF-16 缓冲区：超长截断，永远以 0 结尾。
// 定长缓冲区来自 Win32 结构体，绝不能写越界（会踩坏相邻字段）。
func copyUTF16(dst []uint16, s string) {
	if len(dst) == 0 {
		return
	}
	for i := range dst {
		dst[i] = 0
	}
	src, err := syscall.UTF16FromString(s)
	if err != nil || len(src) == 0 {
		return
	}
	n := len(src) - 1 // UTF16FromString 末尾自带 0
	if n > len(dst)-1 {
		n = len(dst) - 1
	}
	if n <= 0 {
		return
	}
	copy(dst[:n], src[:n])
	dst[n] = 0
}
