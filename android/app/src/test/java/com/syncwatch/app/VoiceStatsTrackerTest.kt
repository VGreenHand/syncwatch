package com.syncwatch.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class VoiceStatsTrackerTest {

    @Test
    fun extractSampleHandlesBigIntegerTransportAndPrivacy() {
        val subStats = listOf(
            RtcStatEntry(
                type = "transport",
                id = "T01",
                members = mapOf("selectedCandidatePairId" to "CP01")
            ),
            RtcStatEntry(
                type = "candidate-pair",
                id = "CP01",
                members = mapOf(
                    "state" to "succeeded",
                    "nominated" to true,
                    "currentRoundTripTime" to 0.042,
                    "localCandidateId" to "LC01",
                    "remoteCandidateId" to "RC01"
                )
            ),
            RtcStatEntry(
                type = "local-candidate",
                id = "LC01",
                members = mapOf(
                    "protocol" to "udp",
                    "candidateType" to "srflx",
                    "ip" to "203.0.113.10",
                    "port" to 54321
                )
            ),
            RtcStatEntry(
                type = "remote-candidate",
                id = "RC01",
                members = mapOf(
                    "protocol" to "udp",
                    "candidateType" to "host",
                    "address" to "198.51.100.20",
                    "port" to 7882
                )
            ),
            RtcStatEntry(
                type = "inbound-rtp",
                id = "IR01",
                members = mapOf(
                    "kind" to "audio",
                    "bytesReceived" to BigInteger.valueOf(128_000L),
                    "packetsReceived" to BigInteger.valueOf(1500L),
                    "packetsLost" to 2L,
                    "jitter" to 0.004
                )
            )
        )
        val pubStats = listOf(
            RtcStatEntry(
                type = "outbound-rtp",
                id = "OR01",
                members = mapOf(
                    "mediaType" to "audio",
                    "bytesSent" to BigInteger.valueOf(96_000L),
                    "packetsSent" to BigInteger.valueOf(1400L)
                )
            )
        )

        val sample = VoiceStatsTracker.extractSample(subStats, pubStats)
        assertEquals(42, sample.rttMs)
        assertEquals(4, sample.jitterMs)
        assertEquals(128_000L, sample.rxBytes)
        assertEquals(96_000L, sample.txBytes)
        assertEquals(1500L, sample.rxPackets)
        assertEquals(2L, sample.rxLost)
        assertEquals(1400L, sample.txPackets)
        assertEquals("udp/srflx", sample.path)

        val tracker = VoiceStatsTracker(0L)
        val line = tracker.record(sample, 30_000L)
        assertFalse(line.contains("203.0.113.10"))
        assertFalse(line.contains("198.51.100.20"))
        assertFalse(line.contains("54321"))
        assertFalse(line.contains("7882"))
        assertTrue(line.contains("rtt=42ms"))
        assertTrue(line.contains("jitter=4ms"))
        assertTrue(line.contains("path=udp/srflx"))
    }

    @Test
    fun extractSampleFallsBackToRemoteInboundRtt() {
        val pubStats = listOf(
            RtcStatEntry(
                type = "remote-inbound-rtp",
                id = "RIR01",
                members = mapOf(
                    "kind" to "audio",
                    "roundTripTime" to 0.068
                )
            ),
            RtcStatEntry(
                type = "outbound-rtp",
                id = "OR01",
                members = mapOf(
                    "kind" to "audio",
                    "bytesSent" to 12_000L,
                    "packetsSent" to 200L
                )
            )
        )
        val sample = VoiceStatsTracker.extractSample(emptyList(), pubStats)
        assertEquals(68, sample.rttMs)
        assertEquals("", sample.path)
    }

    @Test
    fun trackerHandlesReconnectResetAndComputesSummaryPercentiles() {
        val tracker = VoiceStatsTracker(0L)

        // 第 1 次采样（30s）：rx=120KB, tx=90KB, rtt=40ms
        val s1 = VoiceStatsSample(40, 2, 120_000L, 90_000L, 1500L, 0L, 1400L, "udp/srflx")
        val line1 = tracker.record(s1, 30_000L)
        assertTrue(line1.contains("rx=117KB(32kbps,lost=0/1500,0.0%)"))
        assertTrue(line1.contains("tx=88KB(24kbps)"))

        // 第 2 次采样（60s）：切网重连后计数器归零（rx=60KB < 120KB），不应出现负数
        val s2 = VoiceStatsSample(85, 6, 60_000L, 30_000L, 750L, 3L, 700L, "tcp/relay")
        val line2 = tracker.record(s2, 60_000L)
        assertTrue(line2.contains("rx=176KB(16kbps,lost=3/753,0.4%)"))
        assertTrue(line2.contains("tx=117KB(8kbps)"))
        assertTrue(line2.contains("path=tcp/relay"))

        // 第 3 次采样（90s）
        val s3 = VoiceStatsSample(50, 3, 180_000L, 150_000L, 2250L, 0L, 2100L, "udp/srflx")
        tracker.record(s3, 90_000L)

        val summary = tracker.buildSummary(90_000L)
        assertNotNull(summary)
        // sorted RTTs = [40, 50, 85] -> p50=50, p95=85, max=85
        assertTrue(summary!!.contains("dur=1m30s"))
        assertTrue(summary.contains("samples=3"))
        assertTrue(summary.contains("rttN=3 rttP50=50ms rttP95=85ms rttMax=85ms"))
        assertTrue(summary.contains("rxTotal=293KB"))
        assertTrue(summary.contains("txTotal=234KB"))
        assertTrue(summary.contains("rxLost=3/3753(0.08%)"))
        assertTrue(summary.contains("path=udp/srflx"))
    }
}
