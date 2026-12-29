package com.syncwatch.app

import android.content.Context
import android.util.Log
import io.livekit.android.ConnectOptions
import io.livekit.android.LiveKit
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.track.AudioTrack
import io.livekit.android.room.track.RemoteAudioTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import livekit.org.webrtc.RTCStatsCollectorCallback
import livekit.org.webrtc.RTCStatsReport
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * 最小 LiveKit 语音客户端：连接语音房、开关麦克风、接收远端音轨事件。
 * 不参与 SyncWatch 的 WebSocket 信令；生命周期与 UI 接入见 T3 后续步骤。
 */
class VoiceClient(context: Context, private val diagnostics: DiagnosticLog) {
    interface Listener {
        fun onVoiceConnected()
        fun onVoiceReconnecting()
        fun onVoiceReconnected()
        fun onVoiceDisconnected(reason: String)
        fun onRemoteAudioSubscribed(name: String)
        fun onRemoteAudioUnsubscribed(name: String)
        fun onVoiceError(message: String)
        fun onVoiceSubscriptionError(message: String)
    }

    companion object {
        private const val TAG = "VoiceClient"

        // 语音滑杆百分比上限，与布局里的 SeekBar max 保持一致。
        // 取值统一由 VoiceCallControl 定义（issue #6 / #7），避免三处各写一个 200。
        const val MAX_GAIN_PCT = VoiceCallControl.MAX_PCT

        private const val STATS_INTERVAL_MS = 30_000L
        private const val STATS_TIMEOUT_MS = 5_000L
    }

    private val appContext = context.applicationContext
    private var scope: CoroutineScope? = null
    private var room: Room? = null
    private var listener: Listener? = null
    private var statsJob: Job? = null
    private var statsTracker: VoiceStatsTracker? = null
    private val lastQualityByParticipant = mutableMapOf<String, String>()

    // 本机静音：只把远端音轨的本地播放增益压到 0，不取消订阅、不通知对方。
    @Volatile
    private var remoteAudioMuted = false

    // 远端语音相对增益（百分比 0–200，100 为原始音量）：
    // 只在 0–2 之间放大/衰减，不改变对方麦克风。真正换算成倍数交给 VoiceCallControl。
    @Volatile
    private var remoteGainPct = VoiceCallControl.DEFAULT_PCT

    fun connect(url: String, token: String, listener: Listener) {
        disconnect()
        this.listener = listener
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        val r = LiveKit.create(appContext)
        room = r
        Log.i(TAG, "connect url=$url tokenLen=${token.length}")
        diagnostics.event("voice", "connect url=$url tokenLen=${token.length}")

        s.launch {
            r.events.collect { event ->
                if (scope !== s) return@collect
                when (event) {
                    is RoomEvent.Connected -> {
                        Log.i(TAG, "connected")
                        diagnostics.event("voice", "connected")
                        if (statsTracker == null) {
                            statsTracker = VoiceStatsTracker(System.currentTimeMillis())
                        }
                        startStatsLoop(s, r)
                        listener.onVoiceConnected()
                    }
                    is RoomEvent.Reconnecting -> {
                        diagnostics.event("voice", "reconnecting")
                        listener.onVoiceReconnecting()
                    }
                    is RoomEvent.Reconnected -> {
                        diagnostics.event("voice", "reconnected")
                        startStatsLoop(s, r)
                        listener.onVoiceReconnected()
                    }
                    is RoomEvent.ConnectionQualityChanged -> {
                        val name = event.participant.name
                            ?: event.participant.identity?.value
                            ?: "unknown"
                        val q = event.quality.name.lowercase(Locale.US)
                        if (lastQualityByParticipant[name] != q) {
                            lastQualityByParticipant[name] = q
                            diagnostics.event("voice", "quality name=$name quality=$q")
                        }
                    }
                    is RoomEvent.Disconnected -> {
                        stopStatsLoopAndSummarize()
                        lastQualityByParticipant.clear()
                        Log.i(TAG, "disconnected reason=${event.reason} error=${event.error?.message}")
                        diagnostics.event(
                            "voice",
                            "disconnected reason=${event.reason} " +
                                "error=${event.error?.message}"
                        )
                        listener.onVoiceDisconnected(event.reason.toString())
                    }
                    is RoomEvent.TrackSubscribed -> if (event.track is AudioTrack) {
                        // 订阅/重连后新到的音轨也要跟随当前静音状态。
                        (event.track as? RemoteAudioTrack)?.setVolume(remoteGain())
                        val name = event.participant.name ?: event.participant.identity?.value ?: "对方"
                        Log.i(
                            TAG,
                            "remote audio subscribed from $name " +
                                "muted=$remoteAudioMuted gainPct=$remoteGainPct"
                        )
                        diagnostics.event(
                            "voice",
                            "remote audio subscribed from $name muted=$remoteAudioMuted gainPct=$remoteGainPct"
                        )
                        listener.onRemoteAudioSubscribed(name)
                    }
                    is RoomEvent.TrackUnsubscribed -> if (event.track is AudioTrack) {
                        val name = event.participant.name ?: event.participant.identity?.value ?: "对方"
                        diagnostics.event("voice", "remote audio unsubscribed from $name")
                        listener.onRemoteAudioUnsubscribed(name)
                    }
                    is RoomEvent.TrackSubscriptionFailed -> {
                        diagnostics.event(
                            "voice",
                            "track subscription failed: " +
                                (event.exception.message ?: "未知错误")
                        )
                        listener.onVoiceSubscriptionError(
                            "语音订阅失败：${event.exception.message ?: "未知错误"}"
                        )
                    }
                    is RoomEvent.FailedToConnect -> {
                        diagnostics.event(
                            "voice",
                            "connect failed event: ${event.error.message ?: "语音连接失败"}"
                        )
                        listener.onVoiceError(event.error.message ?: "语音连接失败")
                    }
                    else -> Unit
                }
            }
        }

        s.launch {
            try {
                r.connect(
                    url,
                    token,
                    ConnectOptions(autoSubscribe = true, audio = false, video = false)
                )
            } catch (e: CancellationException) {
                // 主动断开/重连时忽略旧连接的取消
            } catch (e: Exception) {
                Log.w(TAG, "connect failed: ${e.message}")
                diagnostics.event("voice", "connect failed: ${e.message ?: "unknown"}")
                if (scope === s) listener.onVoiceError(e.message ?: "语音连接失败")
            }
        }
    }

    /**
     * 本机静音对方语音：把远端音轨的本地播放增益压到 0。
     * 不取消订阅、不退出房间，也不给对方任何提示；恢复时回到当前语音音量设置。
     */
    fun setRemoteAudioMuted(muted: Boolean) {
        remoteAudioMuted = muted
        val r = room
        if (r == null) {
            Log.i(TAG, "remote audio muted=$muted (no room yet, will apply on subscribe)")
            return
        }
        applyGainToRemotes(r)
        Log.i(TAG, "remote audio muted=$muted gainPct=$remoteGainPct")
    }

    /**
     * 调整远端语音音量（百分比 0–200，100 为原始音量；issue #7）。
     * 只改本机播放音量，不改变对方麦克风或房间内其他人的声音。
     */
    fun setRemoteGain(pct: Int) {
        remoteGainPct = VoiceCallControl.clampPct(pct)
        val r = room
        if (r == null) {
            Log.i(TAG, "remote audio gainPct=$remoteGainPct (no room yet, will apply on subscribe)")
            return
        }
        applyGainToRemotes(r)
        Log.i(TAG, "remote audio gainPct=$remoteGainPct")
    }

    /** 把当前 mute + 音量写到房间里的每条远端音轨上（0 音量 = 静音）。 */
    private fun applyGainToRemotes(r: Room) {
        val gain = remoteGain()
        r.remoteParticipants.values.forEach { participant ->
            participant.audioTrackPublications.forEach { (_, track) ->
                (track as? RemoteAudioTrack)?.setVolume(gain)
            }
        }
    }

    private fun remoteGain(): Double = VoiceCallControl.effectiveGain(remoteAudioMuted, remoteGainPct)

    fun setMicrophoneEnabled(enabled: Boolean, onResult: (Boolean, String?) -> Unit = { _, _ -> }) {
        val r = room
        if (r == null) {
            onResult(false, "语音未连接")
            return
        }
        val s = scope
        if (s == null) {
            onResult(false, "语音未连接")
            return
        }
        s.launch {
            try {
                r.localParticipant.setMicrophoneEnabled(enabled)
                Log.i(TAG, "microphone enabled=$enabled")
                diagnostics.event("voice", "microphone enabled=$enabled")
                if (scope === s) onResult(true, null)
            } catch (e: CancellationException) {
                // 主动断开时忽略旧连接的取消
            } catch (e: Exception) {
                Log.w(TAG, "microphone toggle failed: ${e.message}")
                diagnostics.event("voice", "microphone toggle failed: ${e.message ?: "unknown"}")
                if (scope === s) onResult(false, e.message ?: "麦克风切换失败")
            }
        }
    }

    fun disconnect() {
        stopStatsLoopAndSummarize()
        lastQualityByParticipant.clear()
        if (room != null || scope != null) diagnostics.event("voice", "disconnect")
        listener = null
        room?.disconnect()
        room = null
        scope?.cancel()
        scope = null
    }

    private fun startStatsLoop(s: CoroutineScope, r: Room) {
        if (statsJob?.isActive == true) return
        statsJob = s.launch {
            while (isActive && room === r) {
                delay(STATS_INTERVAL_MS)
                if (!isActive || room !== r) break
                val sub = fetchRtcStats { cb -> r.getSubscriberRTCStats(cb) }
                val pub = fetchRtcStats { cb -> r.getPublisherRTCStats(cb) }
                val sample = VoiceStatsTracker.extractSample(sub, pub)
                val line = statsTracker?.record(sample, System.currentTimeMillis())
                if (!line.isNullOrBlank()) {
                    diagnostics.event("voice-stats", line)
                }
            }
        }
    }

    private fun stopStatsLoopAndSummarize() {
        statsJob?.cancel()
        statsJob = null
        val summary = statsTracker?.buildSummary(System.currentTimeMillis())
        statsTracker = null
        if (!summary.isNullOrBlank()) {
            diagnostics.event("voice-stats", summary)
        }
    }

    private suspend fun fetchRtcStats(
        request: (RTCStatsCollectorCallback) -> Unit
    ): List<RtcStatEntry> {
        val report = withTimeoutOrNull(STATS_TIMEOUT_MS) {
            suspendCancellableCoroutine<RTCStatsReport?> { cont ->
                val done = AtomicBoolean(false)
                val callback = RTCStatsCollectorCallback { statsReport ->
                    if (done.compareAndSet(false, true) && cont.isActive) {
                        cont.resume(statsReport)
                    }
                }
                try {
                    request(callback)
                } catch (_: Throwable) {
                    if (done.compareAndSet(false, true) && cont.isActive) {
                        cont.resume(null)
                    }
                }
            }
        } ?: return emptyList()

        return report.statsMap.values.map { stat ->
            RtcStatEntry(
                type = stat.type ?: "",
                id = stat.id ?: "",
                members = stat.members ?: emptyMap()
            )
        }
    }
}
