package com.syncwatch.app

import android.os.Handler
import android.os.Looper
import android.util.Log
import okhttp3.*
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 同步引擎：WebSocket 信令 <-> ExoPlayer 桥接
 */
class SyncEngine(
    private val server: String,          // host:port
    private val playerName: String,
    private val player: PlayerAdapter,
    private val listener: Listener,
    private val diagnostics: DiagnosticLog
) {
    interface PlayerAdapter {
        fun play(posSec: Double, rate: Float)      // 应用远端 play
        fun pause(posSec: Double)                  // 应用远端 pause
        fun seekTo(posSec: Double)                 // 应用远端 seek
        fun currentPos(): Double
        fun currentRate(): Float
        fun isPlaying(): Boolean
        fun isBuffering(): Boolean
        fun durationSec(): Double
    }

    interface Listener {
        // created=true 表示本次新建了房间（输入的房间码不存在时也会新建）
        fun onConnected(room: String, created: Boolean)
        fun onJoinError(msg: String)
        fun onMembers(members: List<MemberInfo>)
        fun onNotice(text: String)     // 操作归因/系统提示
        fun onDisconnected()

        // 下面是纯 UI 状态通知：不改变协议，也不改变任何同步判定。
        fun onReconnecting(attempt: Int) {}
        fun onRemoteSeek(position: Double) {}

        // hello 同时带 voiceUrl 与 voiceToken 时才回调；用于 fork 的语音扩展。
        fun onVoiceConfig(voiceUrl: String, voiceToken: String) {}
    }

    companion object {
        private const val TAG = "SyncEngine"
        private const val HB_INTERVAL = 5000L
        private const val RECONNECT_DELAY = 5000L
        private const val RECONNECT_MAX = 30
        private const val SOFT_DRIFT = 0.3
    }

    private val client = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private var ws: WebSocket? = null
    private val main = Handler(Looper.getMainLooper())
    private val helloReceived = AtomicBoolean(false)

    // 服务器最近一次告知的房间状态（playing/paused）。
    // 本地事件与之一致 → 说明是"应用远端状态"引起的回声或播放器初始化事件，不予上报，
    // 否则加入一个正在播放的房间会把全房间拉回 0 秒（Windows 端同一处修复）。
    @Volatile private var roomState: String = "paused"
    private var roomCode = ""
    private var password = ""
    private var reconnectAttempts = 0
    private var closed = false
    private var heartbeatCount = 0

    // 语音模式下切后台时暂停应用远端状态与位置心跳，避免本地暂停被广播或自动追赶。
    @Volatile private var syncSuspended = false

    // 最近一次服务器快照。后台期间只缓存、不应用，回前台后据此自动对齐。
    // position 已是服务端快照时刻的进度，所以只叠加“收到快照后经过的时间”；
    // 不拿设备时钟去减服务端的 anchorMs，避免两端时钟有偏差时算错位置。
    private var snapshotState: String = "paused"
    private var snapshotPosition: Double = 0.0
    private var snapshotAtMs: Long = 0L
    private var snapshotRate: Float = 1f
    // 播放器尚未就绪（拿不到时长）时记下待对齐，READY 后再补一次。
    private var alignPending = false

    // 本地操作抑制窗口（应用远端指令时不回发）
    @Volatile private var suppressUntil = 0L
    // 上次上报过的成员状态，避免每 5 秒重复发
    private var lastSentMemberState = ""
    private fun suppress(ms: Long) { suppressUntil = System.currentTimeMillis() + ms }
    private fun suppressed() = System.currentTimeMillis() < suppressUntil

    private val hb = object : Runnable {
        override fun run() {
            if (closed) return
            if (syncSuspended) {
                main.postDelayed(this, HB_INTERVAL)
                return
            }
            send(Protocol.heartbeat(player.currentPos(), player.currentRate()))
            val st = when {
                player.isBuffering() -> "buffering"
                player.isPlaying() -> "playing"
                else -> "paused"
            }
            if (st != lastSentMemberState) {
                lastSentMemberState = st
                send(Protocol.memberState(st))
            }
            main.postDelayed(this, HB_INTERVAL)
        }
    }

    fun connect(room: String?, pass: String) {
        password = pass
        val url = "ws://$server/ws"
        Log.i(TAG, "connect $url room=$room")
        diagnostics.event("signaling", "connect url=$url room=${room ?: "new"}")
        val req = Request.Builder().url(url).build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                diagnostics.event("signaling", "ws open")
                webSocket.send(Protocol.join(room, playerName, password))
                diagnostics.event(
                    "send",
                    "join room=${room.orEmpty()} name=$playerName password=***"
                )
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                main.post { handleMessage(text) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "ws failure: ${t.message}")
                diagnostics.event("signaling", "ws failure: ${t.message ?: "unknown"}")
                handleDisconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                diagnostics.event("signaling", "ws closed code=$code reason=$reason")
                handleDisconnect()
            }
        })
    }

    private fun handleDisconnect() {
        if (closed) return
        main.post {
            helloReceived.set(false)
            listener.onDisconnected()
            if (reconnectAttempts < RECONNECT_MAX) {
                reconnectAttempts++
                listener.onReconnecting(reconnectAttempts)
                listener.onNotice("连接断开，第 $reconnectAttempts 次重连…")
                main.postDelayed({
                    if (!closed) connect(roomCode.ifBlank { null }, password)
                }, RECONNECT_DELAY)
            }
        }
    }

    private fun handleMessage(text: String) {
        val m = try { JSONObject(text) } catch (e: Exception) { return }
        when (m.optString("type")) {
            "hello" -> {
                Log.i(TAG, "recv hello room=${m.optString("room")} state=${m.optString("state")} pos=${m.optDouble("position")}")
                diagnostics.event(
                    "signaling",
                    "recv hello room=${m.optString("room")} created=${m.optBoolean("created", false)} " +
                        "state=${m.optString("state")} pos=${m.optDouble("position")} " +
                        "voiceUrl=${m.optString("voiceUrl").ifBlank { "-" }} " +
                        "voiceTokenLen=${m.optString("voiceToken").length}"
                )
                reconnectAttempts = 0
                roomCode = m.optString("room")
                helloReceived.set(true)
                val state = m.optString("state", "paused")
                val pos = m.optDouble("position", 0.0)
                val rate = m.optDouble("rate", 1.0).toFloat()
                // 服务端 omitempty 会省掉值为 0 的 position，客户端读到的是 NaN。
                rememberSnapshot(state, sanitizeSnapshotPos(pos), rate)
                if (!syncSuspended) {
                    applySnapshot(state, currentSnapshotPos(), rate)
                }
                val voiceUrl = m.optString("voiceUrl")
                val voiceToken = m.optString("voiceToken")
                if (voiceUrl.isNotBlank() && voiceToken.isNotBlank()) {
                    listener.onVoiceConfig(voiceUrl, voiceToken)
                }
                listener.onConnected(roomCode, m.optBoolean("created", false))
                listener.onMembers(Protocol.parseMembers(m.optJSONArray("members")))
            }
            "sync" -> {
                Log.i(TAG, "recv sync state=${m.optString("state")} pos=${m.optDouble("position")} op=${m.optString("operator")} local=$roomState")
                diagnostics.event(
                    "signaling",
                    "recv sync state=${m.optString("state")} pos=${m.optDouble("position")} " +
                        "op=${m.optString("operator")} local=$roomState"
                )
                val operator = m.optString("operator")
                val state = m.optString("state")
                val rate = m.optDouble("rate", 1.0).toFloat()
                var pos = m.optDouble("position", 0.0)
                if (syncSuspended) {
                    rememberSnapshot(state, sanitizeSnapshotPos(pos), rate)
                    roomState = state
                    return
                }
                val stateChanged = roomState != state
                val local = player.currentPos()
                // 位置防护：0 或非法值只在"本来就在片头"时才相信。
                // 对端偶尔会把读不到 time-pos 的 0 报上来，跟着 seek(0) 就是"跳回片头"。
                if (pos.isNaN() || pos < 0 || (pos <= 0.05 && local > 5.0)) {
                    pos = local
                }
                rememberSnapshot(state, pos, rate)
                // 状态变化时严一点（人对播放/暂停敏感），纯位置同步时松一点（避免频繁 seek 卡顿）
                val threshold = if (stateChanged) 0.5 else 1.0
                val needSeek = Math.abs(local - pos) > threshold
                // 房间状态没变但收到回执 = 其它成员调了进度或倍速。通知 UI 取消本地未提交的
                // 滑动预览，否则用户松手时会把朋友刚调好的进度覆盖回去。
                if (!stateChanged) listener.onRemoteSeek(pos)
                roomState = state
                suppress(400)
                if (needSeek) player.seekTo(pos)
                if (state == "playing") player.play(pos, rate) else player.pause(pos)
                // 服务端 seek 防抖定时器会把最终位置再广播一次（operator 仍是发起者）。
                // 发起端已经显示过"你跳转到了"，这里不能再说成"某某调整了播放"。
                if (operator != playerName) {
                    listener.onNotice(
                        when {
                            stateChanged -> "$operator ${if (state == "playing") "播放了" else "暂停了"} @${fmt(pos)}"
                            needSeek -> "$operator 调整了进度到 ${fmt(pos)}"
                            else -> "$operator 调整了播放"
                        }
                    )
                }
            }
            "forceSeek" -> {
                if (syncSuspended) return
                var pos = m.optDouble("position", 0.0)
                diagnostics.event("signaling", "recv forceSeek pos=$pos")
                // 纠偏也不能盲从：明显不合理的 0 视为服务端脏数据
                if (pos.isNaN() || pos < 0 || (pos <= 0.05 && player.currentPos() > 5.0)) {
                    return
                }
                listener.onRemoteSeek(pos)
                suppress(400)
                player.seekTo(pos)
                listener.onNotice("服务器纠偏 → ${fmt(pos)}")
            }
            "members" -> listener.onMembers(Protocol.parseMembers(m.optJSONArray("members")))
            "join" -> {
                val name = m.optString("name")
                diagnostics.event("signaling", "recv join name=$name")
                listener.onNotice("$name 加入了房间")
            }
            "leave" -> {
                val name = m.optString("name")
                diagnostics.event("signaling", "recv leave name=$name")
                listener.onNotice("$name 离开了房间")
            }
            "joinError" -> {
                diagnostics.event(
                    "signaling",
                    "recv joinError: ${m.optString("error", "加入失败")}"
                )
                listener.onJoinError(m.optString("error", "加入失败"))
                close()
            }
            "error" -> {
                diagnostics.event("signaling", "recv error: ${m.optString("error")}")
                listener.onNotice("服务器: ${m.optString("error")}")
            }
        }
    }

    // ---------- 本地操作上报（由 PlayerAdapter 回调触发） ----------

    fun onLocalPlay() {
        Log.i(TAG, "onLocalPlay hello=${helloReceived.get()} suppress=${suppressed()} roomState=$roomState")
        diagnostics.event(
            "playback",
            "local play pos=${player.currentPos()} rate=${player.currentRate()} " +
                "hello=${helloReceived.get()} suppress=${suppressed()} roomState=$roomState"
        )
        alignPending = false
        if (syncSuspended) return
        if (!helloReceived.get() || suppressed()) return
        if (roomState == "playing") return
        roomState = "playing"
        send(Protocol.play(player.currentPos(), player.currentRate()))
        sendMemberState("playing")
        listener.onNotice("你播放了 @${fmt(player.currentPos())}")
    }

    fun onLocalPause() {
        Log.i(TAG, "onLocalPause hello=${helloReceived.get()} suppress=${suppressed()} roomState=$roomState buffering=${player.isBuffering()}")
        diagnostics.event(
            "playback",
            "local pause pos=${player.currentPos()} buffering=${player.isBuffering()} " +
                "hello=${helloReceived.get()} suppress=${suppressed()} roomState=$roomState"
        )
        if (syncSuspended) return
        if (!helloReceived.get() || suppressed()) return
        // 缓冲/卡顿不是暂停，别把全房间停住
        if (player.isBuffering()) return
        if (roomState == "paused") return
        roomState = "paused"
        send(Protocol.pause(player.currentPos()))
        sendMemberState("paused")
        listener.onNotice("你暂停了 @${fmt(player.currentPos())}")
    }

    fun onLocalSeek(pos: Double) {
        Log.i(TAG, "onLocalSeek pos=$pos hello=${helloReceived.get()} suppress=${suppressed()}")
        diagnostics.event(
            "playback",
            "local seek pos=$pos hello=${helloReceived.get()} suppress=${suppressed()}"
        )
        alignPending = false
        if (!helloReceived.get() || suppressed()) return
        send(Protocol.seek(pos))
        listener.onNotice("你跳转到了 ${fmt(pos)}")
    }

    /**
     * 倍速没有单独协议消息，沿用 play 的 rate 字段：
     * 只在房间处于播放中时上报，避免暂停时选倍速把全房间意外拉起。
     * 暂停时设置的倍速会留在本地，下一次 play 时随 rate 一起同步。
     */
    fun onLocalRateChanged(rate: Float) {
        Log.i(TAG, "onLocalRateChanged rate=$rate hello=${helloReceived.get()} roomState=$roomState")
        diagnostics.event(
            "playback",
            "local rate=$rate hello=${helloReceived.get()} suppress=${suppressed()} roomState=$roomState"
        )
        if (syncSuspended) return
        if (!helloReceived.get() || suppressed()) return
        if (roomState != "playing") return
        send(Protocol.play(player.currentPos(), rate))
        listener.onNotice("你调整了 ${String.format(Locale.CHINA, "%.2f", rate)}× 倍速")
    }

    fun onBufferingChanged(buffering: Boolean) {
        if (syncSuspended) return
        if (!helloReceived.get()) return
        send(Protocol.memberState(if (buffering) "buffering" else if (player.isPlaying()) "playing" else "paused"))
    }

    /** 语音模式：切后台期间暂停应用远端 seek/play 与位置心跳。 */
    fun setSyncSuspended(suspended: Boolean) {
        Log.i(TAG, "syncSuspended=$suspended")
        diagnostics.event("playback", "sync suspended=$suspended")
        syncSuspended = suspended
    }

    /** 回前台后立即按最近快照对齐；服务器的新 hello/sync 到达后会再校正。 */
    fun applySnapshotNow() {
        if (!helloReceived.get()) {
            listener.onNotice("已回到前台，连接恢复后自动对齐")
            return
        }
        val pos = currentSnapshotPos()
        diagnostics.event(
            "playback",
            "auto align state=$snapshotState pos=$pos rate=$snapshotRate"
        )
        if (applySnapshot(snapshotState, pos, snapshotRate)) {
            listener.onNotice("已回到前台，已按房间进度对齐")
        }
    }

    /** 播放器 READY 回调：补上因未就绪而跳过的对齐。 */
    fun onPlayerReady() {
        if (!alignPending || syncSuspended) return
        alignPending = false
        val pos = currentSnapshotPos()
        diagnostics.event(
            "playback",
            "deferred align state=$snapshotState pos=$pos rate=$snapshotRate"
        )
        applySnapshot(snapshotState, pos, snapshotRate)
    }

    private fun rememberSnapshot(state: String, pos: Double, rate: Float) {
        snapshotState = state
        snapshotPosition = pos
        snapshotRate = rate
        snapshotAtMs = System.currentTimeMillis()
    }

    private fun sanitizeSnapshotPos(pos: Double): Double =
        if (pos.isNaN() || pos.isInfinite() || pos < 0 || pos > 24 * 3600) 0.0 else pos

    private fun currentSnapshotPos(): Double {
        if (snapshotState != "playing" || snapshotAtMs <= 0L) return snapshotPosition
        val elapsed = (System.currentTimeMillis() - snapshotAtMs) / 1000.0
        return (snapshotPosition + elapsed.coerceAtLeast(0.0) * snapshotRate).coerceAtLeast(0.0)
    }

    private fun applySnapshot(state: String, pos: Double, rate: Float): Boolean {
        // 与 sync 分支同一道防线：明显是“读不到进度”的 0，不把本机拉回片头。
        val safePos = if (pos <= 0.05 && player.currentPos() > 5.0) player.currentPos() else pos
        suppress(600)
        val duration = player.durationSec()
        if (duration <= 0) {
            // 播放器还没就绪：只停本机，等 READY 后由 onPlayerReady 补对齐。
            alignPending = true
            roomState = "paused"
            player.pause(player.currentPos())
            diagnostics.event(
                "playback",
                "align deferred; player not ready state=$state pos=$safePos"
            )
            return false
        }
        if (duration > 0 && safePos > duration + 1.0) {
            // 本机片源更短，只停本机；roomState 保持 paused，避免把暂停广播给全房间。
            roomState = "paused"
            player.pause(player.currentPos())
            diagnostics.event(
                "playback",
                "align blocked pos=$safePos duration=$duration state=$state"
            )
            listener.onNotice(
                "房间进度 ${fmt(safePos)} 超出本地影片长度 ${fmt(duration)}，已暂停；请确认双方是同一片源"
            )
            return false
        }
        alignPending = false
        roomState = state
        player.seekTo(safePos)
        if (state == "playing") player.play(safePos, rate) else player.pause(safePos)
        return true
    }

    /** 本地暂停时只上报一次成员状态，不广播 pause。 */
    fun notifyLocalPaused() {
        if (!helloReceived.get()) return
        sendMemberState("paused")
    }

    fun sendFileInfo(name: String, duration: Double) {
        send(Protocol.fileInfo(name, duration))
    }

    /** 立刻同步成员状态（有变化才发），避免界面要等下一次心跳才更新 */
    private fun sendMemberState(st: String) {
        if (st == lastSentMemberState) return
        lastSentMemberState = st
        send(Protocol.memberState(st))
    }

    fun send(text: String) {
        val safe = safeForLog(text)
        if (safe.isNotBlank()) {
            Log.i(TAG, "send $safe")
            diagnostics.event("send", safe)
        }
        ws?.send(text)
    }

    private fun safeForLog(text: String): String {
        val message = try {
            JSONObject(text)
        } catch (_: Exception) {
            return text.take(180)
        }
        if (message.optString("type") == "join") {
            return "join room=${message.optString("room")} " +
                "name=${message.optString("name")} password=***"
        }
        if (message.optString("type") == "heartbeat") {
            heartbeatCount++
            if (heartbeatCount % 6 != 0) return ""
            return "heartbeat pos=${message.optDouble("position")} " +
                "rate=${message.optDouble("rate")} (30s summary)"
        }
        return text.take(180)
    }

    private fun fmt(d: Double) = String.format("%d:%02d", (d / 60).toInt(), (d % 60).toInt())

    fun close() {
        closed = true
        main.removeCallbacks(hb)
        diagnostics.event("signaling", "close")
        send(Protocol.leave())
        ws?.close(1000, "bye")
        client.dispatcher.executorService.shutdown()
    }

    fun startHeartbeat() {
        main.postDelayed(hb, HB_INTERVAL)
    }
}
