package main

import (
	"encoding/base64"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
	"unicode/utf8"

	"github.com/gorilla/websocket"
)

func testMember(name string) *Member {
	return &Member{
		name: name,
		send: make(chan []byte, 8),
		done: make(chan struct{}),
	}
}

func TestSeekDebounceUsesFinalPositionAndOperator(t *testing.T) {
	a := testMember("A")
	b := testMember("B")
	r := &Room{
		code:    "TEST01",
		state:   "paused",
		rate:    1,
		anchor:  time.Now(),
		members: map[*Member]bool{a: true, b: true},
	}

	r.mu.Lock()
	r.applySeekLocked(a, 100)
	r.mu.Unlock()
	time.Sleep(50 * time.Millisecond)
	r.mu.Lock()
	r.applySeekLocked(b, 200)
	r.mu.Unlock()

	select {
	case data := <-a.send:
		var msg Msg
		if err := json.Unmarshal(data, &msg); err != nil {
			t.Fatalf("sync JSON 解析失败: %v", err)
		}
		if msg.Type != "sync" || msg.Position != 200 || msg.Operator != "B" {
			t.Fatalf("最终 seek 广播不正确: %+v", msg)
		}
	case <-time.After(time.Second):
		t.Fatal("等待最终 seek 广播超时")
	}

	select {
	case data := <-b.send:
		t.Fatalf("最后操作者不应收到自己的 seek 回显: %s", data)
	case <-time.After(200 * time.Millisecond):
	}
}

func TestPlayCancelsPendingSeekBroadcast(t *testing.T) {
	a := testMember("A")
	b := testMember("B")
	r := &Room{
		code:    "TEST02",
		state:   "paused",
		rate:    1,
		anchor:  time.Now(),
		members: map[*Member]bool{a: true, b: true},
	}

	r.mu.Lock()
	r.applySeekLocked(a, 100)
	r.cancelSeekSyncLocked()
	r.mu.Unlock()

	select {
	case data := <-a.send:
		t.Fatalf("已取消的 seek 定时器仍然广播: %s", data)
	case data := <-b.send:
		t.Fatalf("已取消的 seek 定时器仍然广播: %s", data)
	case <-time.After(2 * SEEK_DEBOUNCE):
	}
}

// ---------- Issue #17：房间码规范化与校验 ----------

func TestNormalizeRoomCode(t *testing.T) {
	cases := []struct {
		name string
		in   string
		want string
	}{
		{"中文原样保留", "周末看片", "周末看片"},
		{"中文+小写英文+数字转大写", "一起看a1", "一起看A1"},
		{"全小写英文转大写", "room01", "ROOM01"},
		{"混合大小写转大写", "Room01", "ROOM01"},
		{"首尾空白被去掉", "  ab12  ", "AB12"},
		{"首尾全角空白被去掉", "\t\u3000一起看a1\u3000 ", "一起看A1"},
		{"已有大写保持不变", "已经A1", "已经A1"},
		{"空字符串", "", ""},
		{"纯空白", "   ", ""},
		{"数字不变", "123456", "123456"},
		{"非ASCII字母不转换", "ééé", "ééé"},
		{"符号原样保留", "a-b_1", "A-B_1"},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if got := normalizeRoomCode(tc.in); got != tc.want {
				t.Fatalf("normalizeRoomCode(%q) = %q, want %q", tc.in, got, tc.want)
			}
		})
	}
}

func TestValidateRoomCode(t *testing.T) {
	valid := []string{
		"周末看片",
		"一起看A1",  // 规范化后的 "一起看a1"
		"ROOM01", // 规范化后的 "Room01"
		"1",      // 1 字符下限
		"123456", // 6 字符上限
		"一二三四五六",
		"ABC123", // 已规范化的字母数字混合
		"A",
		"Z9",
	}
	for _, c := range valid {
		if err := validateRoomCode(c); err != nil {
			t.Fatalf("validateRoomCode(%q) 应通过，得到错误: %v", c, err)
		}
	}

	invalid := []string{
		"", "一二三四五六七", "1234567", "ABCDEFG",
		"abc123", // 小写字母必须先 normalize 再校验
		"周末 看片", "abc-1", "abc_1", "abc.1",
		"😀😀", "a😀b", "房间!@#",
		"a b",   // 中间空格
		"周末看片 ", // 未 normalize 的尾空格
		"ééé",   // 非 ASCII 字母
		"ＡＢＣ",   // 全角字母
		"a\tb",  // tab
	}
	for _, c := range invalid {
		err := validateRoomCode(c)
		if err == nil {
			t.Fatalf("validateRoomCode(%q) 应失败", c)
		}
		if err.Error() != invalidRoomCodeMsg {
			t.Fatalf("validateRoomCode(%q) 错误文案 = %q, want %q", c, err.Error(), invalidRoomCodeMsg)
		}
	}
}

// rune 计数边界：中文 6 字通过、7 字拒绝（按 rune 而不是 byte）。
func TestValidateRoomCodeRuneBoundary(t *testing.T) {
	six := "一二三四五六"
	if utf8.RuneCountInString(six) != 6 {
		t.Fatalf("测试数据 rune 计数错误: %d", utf8.RuneCountInString(six))
	}
	if err := validateRoomCode(six); err != nil {
		t.Fatalf("6 个汉字应通过: %v", err)
	}
	if err := validateRoomCode(six + "七"); err == nil {
		t.Fatal("7 个汉字应被拒绝")
	}
}

// ---------- Issue #17：handleJoin 端到端 WebSocket 测试 ----------

// resetRooms 清空全局 rooms，避免用例之间串味。
func resetRooms() {
	hubMu.Lock()
	rooms = map[string]*Room{}
	hubMu.Unlock()
}

// wsTestServer 起一个 httptest 服务器，暴露 /ws 与 serveWS。
func wsTestServer(t *testing.T) *httptest.Server {
	t.Helper()
	mux := http.NewServeMux()
	mux.HandleFunc("/ws", serveWS)
	srv := httptest.NewServer(mux)
	t.Cleanup(srv.Close)
	return srv
}

func wsURL(srv *httptest.Server) string {
	return "ws" + strings.TrimPrefix(srv.URL, "http") + "/ws"
}

// dialAndJoin 连接 /ws 并发送一条 join，返回连接与随后读到的消息流通道。
// 读完第一条消息（hello 或 joinError）后由调用方决定后续读取。
func dialAndJoin(t *testing.T, srv *httptest.Server, join Msg) (*websocket.Conn, Msg) {
	t.Helper()
	c, _, err := websocket.DefaultDialer.Dial(wsURL(srv), nil)
	if err != nil {
		t.Fatalf("dial /ws 失败: %v", err)
	}
	t.Cleanup(func() { c.Close() })
	if err := c.WriteJSON(join); err != nil {
		t.Fatalf("写 join 失败: %v", err)
	}
	return c, readMsg(t, c, 3*time.Second)
}

// readMsg 在超时内读一条 JSON 消息；读失败返回空 Msg 并让测试失败。
func readMsg(t *testing.T, c *websocket.Conn, timeout time.Duration) Msg {
	t.Helper()
	c.SetReadDeadline(time.Now().Add(timeout))
	var m Msg
	if err := c.ReadJSON(&m); err != nil {
		t.Fatalf("读消息失败: %v", err)
	}
	return m
}

// readUntil 读到指定 type 的消息（忽略广播过来的其它消息），超时失败。
func readUntil(t *testing.T, c *websocket.Conn, typ string, timeout time.Duration) Msg {
	t.Helper()
	deadline := time.Now().Add(timeout)
	for {
		rem := time.Until(deadline)
		if rem <= 0 {
			t.Fatalf("等待 %q 消息超时", typ)
		}
		c.SetReadDeadline(time.Now().Add(rem))
		var m Msg
		if err := c.ReadJSON(&m); err != nil {
			t.Fatalf("等待 %q 时读消息失败: %v", typ, err)
		}
		if m.Type == typ {
			return m
		}
	}
}

func TestHandleJoinActionCreateEmptyRoomGeneratesRandomCode(t *testing.T) {
	resetRooms()
	srv := wsTestServer(t)
	_, m := dialAndJoin(t, srv, Msg{Type: "join", Action: "create", Room: "", Name: "A"})
	if m.Type != "hello" {
		t.Fatalf("type=%q error=%q，期望 hello", m.Type, m.Error)
	}
	if !m.Created {
		t.Fatal("action=create 空房间应 created=true")
	}
	if utf8.RuneCountInString(m.Room) != 6 {
		t.Fatalf("随机房间码应为 6 位，得到 %q", m.Room)
	}
	if err := validateRoomCode(m.Room); err != nil {
		t.Fatalf("随机房间码应合法: %q err=%v", m.Room, err)
	}
}

func TestHandleJoinActionCreateCustomRoom(t *testing.T) {
	resetRooms()
	srv := wsTestServer(t)
	_, m := dialAndJoin(t, srv, Msg{Type: "join", Action: "create", Room: "一起看a1", Name: "A"})
	if m.Type != "hello" {
		t.Fatalf("type=%q error=%q，期望 hello", m.Type, m.Error)
	}
	if m.Room != "一起看A1" {
		t.Fatalf("房间名应规范化为 一起看A1，得到 %q", m.Room)
	}
	if !m.Created {
		t.Fatal("新建自定义房间应 created=true")
	}
}

func TestHandleJoinActionCreateExistingRoomFails(t *testing.T) {
	resetRooms()
	srv := wsTestServer(t)
	// 先建一个房间。
	if m := func() Msg {
		_, m := dialAndJoin(t, srv, Msg{Type: "join", Action: "create", Room: "周末看片", Name: "A"})
		return m
	}(); m.Type != "hello" {
		t.Fatalf("建房失败: %+v", m)
	}
	// 同名再 create 必须被拒（不能静默加入）。
	_, m := dialAndJoin(t, srv, Msg{Type: "join", Action: "create", Room: "周末看片", Name: "B"})
	if m.Type != "joinError" {
		t.Fatalf("重复 create 应返回 joinError，得到 type=%q room=%q", m.Type, m.Room)
	}
	if !strings.Contains(m.Error, "房间已存在") {
		t.Fatalf("错误文案应包含 房间已存在，得到 %q", m.Error)
	}
}

func TestHandleJoinActionCreateInvalidRoomFails(t *testing.T) {
	resetRooms()
	srv := wsTestServer(t)
	for _, bad := range []string{"1234567", "abc-1", "周末 看片", "😀"} {
		_, m := dialAndJoin(t, srv, Msg{Type: "join", Action: "create", Room: bad, Name: "A"})
		if m.Type != "joinError" {
			t.Fatalf("非法房间名 %q 应返回 joinError，得到 type=%q", bad, m.Type)
		}
		if m.Error != invalidRoomCodeMsg {
			t.Fatalf("非法房间名 %q 错误文案 = %q, want %q", bad, m.Error, invalidRoomCodeMsg)
		}
	}
}

func TestHandleJoinActionJoinExistingCaseInsensitive(t *testing.T) {
	resetRooms()
	srv := wsTestServer(t)
	if _, m := dialAndJoin(t, srv, Msg{Type: "join", Action: "create", Room: "一起看A1", Name: "A"}); m.Type != "hello" {
		t.Fatalf("建房失败: %+v", m)
	}
	// 用小写、带空白再 join，应命中同一房间且 created=false。
	_, m := dialAndJoin(t, srv, Msg{Type: "join", Action: "join", Room: " 一起看a1 ", Name: "B"})
	if m.Type != "hello" {
		t.Fatalf("join 已存在房间应成功，得到 type=%q error=%q", m.Type, m.Error)
	}
	if m.Room != "一起看A1" {
		t.Fatalf("join 返回房间应规范化，得到 %q", m.Room)
	}
	if m.Created {
		t.Fatal("加入已存在房间 created 应为 false")
	}
}

func TestHandleJoinActionJoinNonExistentRoomFails(t *testing.T) {
	resetRooms()
	srv := wsTestServer(t)
	_, m := dialAndJoin(t, srv, Msg{Type: "join", Action: "join", Room: "不存在的房", Name: "A"})
	if m.Type != "joinError" {
		t.Fatalf("加入不存在房间应返回 joinError，得到 type=%q", m.Type)
	}
	if !strings.Contains(m.Error, "房间不存在") {
		t.Fatalf("错误文案应包含 房间不存在，得到 %q", m.Error)
	}
	// 且不得偷偷建出房间。
	hubMu.Lock()
	n := len(rooms)
	hubMu.Unlock()
	if n != 0 {
		t.Fatalf("join 失败不应创建房间，rooms 数量=%d", n)
	}
}

func TestHandleJoinActionEmptyJoinsEmptyRoomFails(t *testing.T) {
	resetRooms()
	srv := wsTestServer(t)
	_, m := dialAndJoin(t, srv, Msg{Type: "join", Action: "join", Room: "", Name: "A"})
	if m.Type != "joinError" {
		t.Fatalf("action=join 空房间应返回 joinError，得到 type=%q", m.Type)
	}
	if !strings.Contains(m.Error, "请输入房间名") {
		t.Fatalf("错误文案应包含 请输入房间名，得到 %q", m.Error)
	}
}

func TestHandleJoinLegacyActionAutoCreatesRoom(t *testing.T) {
	resetRooms()
	srv := wsTestServer(t)
	_, m := dialAndJoin(t, srv, Msg{Type: "join", Room: "LEGACY", Name: "A"})
	if m.Type != "hello" {
		t.Fatalf("旧客户端 join 应自动建房，得到 type=%q error=%q", m.Type, m.Error)
	}
	if !m.Created {
		t.Fatal("旧客户端 join 不存在的房间应 created=true")
	}
	if m.Room != "LEGACY" {
		t.Fatalf("房间应为 LEGACY，得到 %q", m.Room)
	}
}

func TestHandleJoinLegacyActionNormalizesLowercase(t *testing.T) {
	resetRooms()
	srv := wsTestServer(t)
	_, m := dialAndJoin(t, srv, Msg{Type: "join", Room: "room01", Name: "A"})
	if m.Type != "hello" || m.Room != "ROOM01" {
		t.Fatalf("旧客户端小写房间名应规范化为 ROOM01，得到 %+v", m)
	}
	if !m.Created {
		t.Fatal("首次 join 应 created=true")
	}
	// 再次用不同大小写 join，应加入同一个房间。
	_, m = dialAndJoin(t, srv, Msg{Type: "join", Room: "Room01", Name: "B"})
	if m.Type != "hello" || m.Room != "ROOM01" {
		t.Fatalf("大小写不同应加入同一房间，得到 %+v", m)
	}
	if m.Created {
		t.Fatal("加入已有房间 created 应为 false")
	}
}

func TestHandleJoinUnknownActionFails(t *testing.T) {
	resetRooms()
	srv := wsTestServer(t)
	_, m := dialAndJoin(t, srv, Msg{Type: "join", Action: "explode", Room: "周末看片", Name: "A"})
	if m.Type != "joinError" {
		t.Fatalf("未知 action 应返回 joinError，得到 type=%q", m.Type)
	}
	if !strings.Contains(m.Error, "unknown action") {
		t.Fatalf("错误文案应包含 unknown action，得到 %q", m.Error)
	}
}

func TestHandleJoinCreateThenSecondMemberViaJoinGetsMembers(t *testing.T) {
	resetRooms()
	srv := wsTestServer(t)
	a, ma := dialAndJoin(t, srv, Msg{Type: "join", Action: "create", Room: "Room01", Name: "小明"})
	if ma.Type != "hello" || ma.Room != "ROOM01" {
		t.Fatalf("建房失败: %+v", ma)
	}
	_, mb := dialAndJoin(t, srv, Msg{Type: "join", Action: "join", Room: "room01", Name: "小红"})
	if mb.Type != "hello" || mb.Room != "ROOM01" || mb.Created {
		t.Fatalf("加入失败: %+v", mb)
	}
	if len(mb.Members) != 2 {
		t.Fatalf("hello.members 应有 2 人，得到 %d", len(mb.Members))
	}
	// 创建者应收到小红的 join 广播。
	_ = readUntil(t, a, "members", 2*time.Second)
}

// 验证自定义中文房间名的语音 token 房间名与 hello.room 一致（规范化后的 UTF-8）。
func TestVoiceTokenUsesNormalizedRoom(t *testing.T) {
	cfg := voiceConfig{url: "wss://voice.example.com", key: "devkey", secret: "devsecret"}
	tok, err := cfg.token("一起看A1", "小明")
	if err != nil {
		t.Fatalf("签发 token 失败: %v", err)
	}
	parts := strings.Split(tok, ".")
	if len(parts) != 3 {
		t.Fatalf("JWT 结构错误: %q", tok)
	}
	raw, err := base64.RawURLEncoding.DecodeString(parts[1])
	if err != nil {
		t.Fatalf("base64 解码 token payload 失败: %v", err)
	}
	var payload voiceClaims
	if err := json.Unmarshal(raw, &payload); err != nil {
		t.Fatalf("JSON 解析 token payload 失败: %v", err)
	}
	if payload.Video.Room != "一起看A1" {
		t.Fatalf("token 房间名 = %q, want %q", payload.Video.Room, "一起看A1")
	}
}
