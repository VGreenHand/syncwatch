package com.syncwatch.app

import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * WebRTC 单条统计项的轻量抽象（与 livekit.org.webrtc.RTCStats 解耦，便于 JVM 单元测试）。
 */
data class RtcStatEntry(
    val type: String,
    val id: String,
    val members: Map<String, Any?>
)

/**
 * 单次采样提取出的语音质量快照；不含任何 IP、端口、SDP 或凭证字段。
 */
data class VoiceStatsSample(
    val rttMs: Int?,
    val jitterMs: Int?,
    val rxBytes: Long,
    val txBytes: Long,
    val rxPackets: Long,
    val rxLost: Long,
    val txPackets: Long,
    val path: String
)

/**
 * 语音通话统计追踪器：从 LiveKit/WebRTC stats 中提取 RTT、抖动、收发流量、丢包与传输协议，
 * 处理切网/重连导致的计数器归零，并在结束时输出含 p50/p95/max 的会话汇总。
 */
class VoiceStatsTracker(private val startTimeMs: Long) {
    private var lastSample: VoiceStatsSample? = null
    private var lastSampleTimeMs: Long = 0L

    private var totalRxBytes: Long = 0L
    private var totalTxBytes: Long = 0L
    private var totalRxPackets: Long = 0L
    private var totalRxLost: Long = 0L
    private var totalTxPackets: Long = 0L
    private var sampleCount: Int = 0
    private var lastPath: String = ""
    private val rttSamples = mutableListOf<Int>()

    fun record(sample: VoiceStatsSample, nowMs: Long): String {
        val prev = lastSample
        val dRxBytes = counterDelta(sample.rxBytes, prev?.rxBytes)
        val dTxBytes = counterDelta(sample.txBytes, prev?.txBytes)
        val dRxPackets = counterDelta(sample.rxPackets, prev?.rxPackets)
        val dRxLost = counterDelta(sample.rxLost, prev?.rxLost)
        val dTxPackets = counterDelta(sample.txPackets, prev?.txPackets)

        totalRxBytes += dRxBytes
        totalTxBytes += dTxBytes
        totalRxPackets += dRxPackets
        totalRxLost += dRxLost
        totalTxPackets += dTxPackets
        sampleCount++

        if (sample.rttMs != null) rttSamples.add(sample.rttMs)
        if (sample.path.isNotBlank()) lastPath = sample.path

        val dtMs = if (lastSampleTimeMs > 0L) (nowMs - lastSampleTimeMs) else (nowMs - startTimeMs)
        val rxKbps = if (dtMs >= 1000L) ((dRxBytes * 8.0) / dtMs).roundToInt() else null
        val txKbps = if (dtMs >= 1000L) ((dTxBytes * 8.0) / dtMs).roundToInt() else null

        lastSample = sample
        lastSampleTimeMs = nowMs

        val dTotal = dRxPackets + dRxLost
        val lossPct = if (dTotal > 0L) (dRxLost * 100.0) / dTotal else 0.0
        val rttText = sample.rttMs?.let { "${it}ms" } ?: "-"
        val jitterText = sample.jitterMs?.let { "${it}ms" } ?: "-"
        val rxRateText = rxKbps?.let { "${it}kbps," } ?: ""
        val txRateText = txKbps?.let { "${it}kbps" } ?: "-"
        val pathText = sample.path.ifBlank { "-" }

        return "rtt=$rttText jitter=$jitterText " +
            "rx=${formatBytes(totalRxBytes)}($rxRateText" +
            "lost=$dRxLost/$dTotal,${String.format(Locale.US, "%.1f", lossPct)}%) " +
            "tx=${formatBytes(totalTxBytes)}($txRateText) path=$pathText"
    }

    fun buildSummary(nowMs: Long): String? {
        if (sampleCount == 0) return null
        val durSec = ((nowMs - startTimeMs).coerceAtLeast(0L)) / 1000L
        val totalDenom = totalRxPackets + totalRxLost
        val totalLossPct = if (totalDenom > 0L) (totalRxLost * 100.0) / totalDenom else 0.0

        val rttPart = if (rttSamples.isNotEmpty()) {
            val sorted = rttSamples.sorted()
            val p50 = percentile(sorted, 0.50)
            val p95 = percentile(sorted, 0.95)
            val max = sorted.last()
            "rttN=${sorted.size} rttP50=${p50}ms rttP95=${p95}ms rttMax=${max}ms"
        } else {
            "rttN=0"
        }

        return "summary dur=${formatDuration(durSec)} samples=$sampleCount $rttPart " +
            "rxTotal=${formatBytes(totalRxBytes)} txTotal=${formatBytes(totalTxBytes)} " +
            "rxLost=$totalRxLost/$totalDenom(${String.format(Locale.US, "%.2f", totalLossPct)}%) " +
            "path=${lastPath.ifBlank { "-" }}"
    }

    companion object {
        private val SAFE_LABEL_REGEX = Regex("[^a-z0-9]")

        private data class TransportInfo(
            val rttMs: Int?,
            val path: String
        )

        fun extractSample(
            subscriberStats: List<RtcStatEntry>,
            publisherStats: List<RtcStatEntry>
        ): VoiceStatsSample {
            val subTp = extractTransport(subscriberStats)
            val pubTp = extractTransport(publisherStats)
            val fallbackRtt = extractRemoteInboundRtt(publisherStats)
                ?: extractRemoteInboundRtt(subscriberStats)

            var rxBytes = 0L
            var rxPackets = 0L
            var rxLost = 0L
            var jitterMs: Int? = null
            val inboundSource = if (subscriberStats.any { it.type == "inbound-rtp" && isAudioRtp(it) }) {
                subscriberStats
            } else {
                publisherStats
            }
            for (entry in inboundSource) {
                if (entry.type != "inbound-rtp" || !isAudioRtp(entry)) continue
                rxBytes += (numLong(entry.members["bytesReceived"]) ?: 0L).coerceAtLeast(0L)
                rxPackets += (numLong(entry.members["packetsReceived"]) ?: 0L).coerceAtLeast(0L)
                rxLost += (numLong(entry.members["packetsLost"]) ?: 0L).coerceAtLeast(0L)
                val jitterSec = numDouble(entry.members["jitter"])
                if (jitterSec != null && jitterSec >= 0.0 && jitterSec < 10.0) {
                    val jMs = (jitterSec * 1000.0).roundToInt()
                    jitterMs = if (jitterMs == null) jMs else maxOf(jitterMs, jMs)
                }
            }

            var txBytes = 0L
            var txPackets = 0L
            val outboundSource = if (publisherStats.any { it.type == "outbound-rtp" && isAudioRtp(it) }) {
                publisherStats
            } else {
                subscriberStats
            }
            for (entry in outboundSource) {
                if (entry.type != "outbound-rtp" || !isAudioRtp(entry)) continue
                txBytes += (numLong(entry.members["bytesSent"]) ?: 0L).coerceAtLeast(0L)
                txPackets += (numLong(entry.members["packetsSent"]) ?: 0L).coerceAtLeast(0L)
            }

            val rttMs = subTp.rttMs ?: pubTp.rttMs ?: fallbackRtt
            val path = subTp.path.ifBlank { pubTp.path }

            return VoiceStatsSample(
                rttMs = rttMs,
                jitterMs = jitterMs,
                rxBytes = rxBytes,
                txBytes = txBytes,
                rxPackets = rxPackets,
                rxLost = rxLost,
                txPackets = txPackets,
                path = path
            )
        }

        private fun extractTransport(entries: List<RtcStatEntry>): TransportInfo {
            if (entries.isEmpty()) return TransportInfo(null, "")
            val byId = entries.associateBy { it.id }

            val selectedPairId = entries
                .firstOrNull { it.type == "transport" && !str(it.members["selectedCandidatePairId"]).isNullOrBlank() }
                ?.let { str(it.members["selectedCandidatePairId"]) }

            val chosenPair = if (selectedPairId != null && byId[selectedPairId]?.type == "candidate-pair") {
                byId[selectedPairId]
            } else {
                entries
                    .filter { it.type == "candidate-pair" && str(it.members["state"]) == "succeeded" }
                    .maxWithOrNull(
                        compareBy<RtcStatEntry>(
                            { if (it.members["nominated"] == true) 1 else 0 },
                            { if (it.members["writable"] == true) 1 else 0 },
                            {
                                (numLong(it.members["bytesReceived"]) ?: 0L) +
                                    (numLong(it.members["bytesSent"]) ?: 0L)
                            }
                        )
                    )
            }

            if (chosenPair == null) return TransportInfo(null, "")

            val rttSec = numDouble(chosenPair.members["currentRoundTripTime"])
            val rttMs = if (rttSec != null && rttSec >= 0.0 && rttSec < 60.0) {
                (rttSec * 1000.0).roundToInt()
            } else {
                null
            }

            // 隐私红线：只读取 protocol 与 candidateType，绝不读取 ip/address/port/url。
            val localCand = str(chosenPair.members["localCandidateId"])?.let { byId[it] }
            val remoteCand = str(chosenPair.members["remoteCandidateId"])?.let { byId[it] }

            val localProto = sanitizeLabel(str(localCand?.members?.get("protocol")))
            val remoteProto = sanitizeLabel(str(remoteCand?.members?.get("protocol")))
            val proto = localProto.ifBlank { remoteProto }

            val localType = sanitizeLabel(str(localCand?.members?.get("candidateType")))
            val remoteType = sanitizeLabel(str(remoteCand?.members?.get("candidateType")))
            val candType = when {
                localType == "relay" || remoteType == "relay" -> "relay"
                localType.isNotBlank() -> localType
                else -> remoteType
            }

            val path = when {
                proto.isNotBlank() && candType.isNotBlank() -> "$proto/$candType"
                proto.isNotBlank() -> proto
                else -> candType
            }
            return TransportInfo(rttMs, path)
        }

        private fun extractRemoteInboundRtt(entries: List<RtcStatEntry>): Int? {
            for (entry in entries) {
                if (entry.type != "remote-inbound-rtp" || !isAudioRtp(entry)) continue
                val rttSec = numDouble(entry.members["roundTripTime"])
                if (rttSec != null && rttSec >= 0.0 && rttSec < 60.0) {
                    return (rttSec * 1000.0).roundToInt()
                }
            }
            return null
        }

        private fun isAudioRtp(entry: RtcStatEntry): Boolean {
            val kind = str(entry.members["kind"]) ?: str(entry.members["mediaType"])
            return kind == "audio"
        }

        private fun sanitizeLabel(raw: String?): String =
            raw?.lowercase(Locale.US)?.replace(SAFE_LABEL_REGEX, "") ?: ""

        private fun numLong(v: Any?): Long? = (v as? Number)?.toLong()

        private fun numDouble(v: Any?): Double? = (v as? Number)?.toDouble()

        private fun str(v: Any?): String? = v as? String

        private fun counterDelta(cur: Long, prev: Long?): Long {
            val safeCur = cur.coerceAtLeast(0L)
            if (prev == null) return safeCur
            return if (safeCur >= prev) safeCur - prev else safeCur
        }

        fun percentile(sorted: List<Int>, p: Double): Int {
            require(sorted.isNotEmpty()) { "sorted list must not be empty" }
            val idx = (ceil(p * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)
            return sorted[idx]
        }

        fun formatBytes(bytes: Long): String {
            val b = bytes.coerceAtLeast(0L)
            return when {
                b >= 1024L * 1024L -> String.format(Locale.US, "%.1fMB", b / (1024.0 * 1024.0))
                b >= 1024L -> String.format(Locale.US, "%.0fKB", b / 1024.0)
                else -> "${b}B"
            }
        }

        fun formatDuration(seconds: Long): String {
            val s = seconds.coerceAtLeast(0L)
            val h = s / 3600L
            val m = (s % 3600L) / 60L
            val sec = s % 60L
            return when {
                h > 0 -> "${h}h${m}m${sec}s"
                m > 0 -> "${m}m${sec}s"
                else -> "${sec}s"
            }
        }
    }
}
