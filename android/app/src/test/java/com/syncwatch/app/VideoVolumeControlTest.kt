package com.syncwatch.app

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v1.0.4 issue #11：视频音量（ExoPlayer.volume 0–100%）的边界——
 * 越界收敛、恢复默认、百分比到增益的换算必须与滑杆/持久化保持一致。
 */
class VideoVolumeControlTest {

    @Test
    fun clampPctKeepsVideoVolumeInsideZeroToOneHundred() {
        assertEquals(0, VideoVolumeControl.clampPct(-5))
        assertEquals(0, VideoVolumeControl.clampPct(0))
        assertEquals(50, VideoVolumeControl.clampPct(50))
        assertEquals(100, VideoVolumeControl.clampPct(100))
        assertEquals(100, VideoVolumeControl.clampPct(999))
    }

    @Test
    fun restorePctFallsBackToDefaultAndClampsDirtyValues() {
        assertEquals(VideoVolumeControl.DEFAULT_PCT, VideoVolumeControl.restorePct(100))
        // 越界脏值先收敛到 0..100，而不是原样透传
        assertEquals(0, VideoVolumeControl.restorePct(-10))
        assertEquals(100, VideoVolumeControl.restorePct(250))
        assertEquals(0, VideoVolumeControl.restorePct(0))
        assertEquals(35, VideoVolumeControl.restorePct(35))
    }

    @Test
    fun gainConvertsPercentToExoPlayerVolume() {
        assertEquals(1.0f, VideoVolumeControl.gain(100), 0.0001f)
        assertEquals(0.5f, VideoVolumeControl.gain(50), 0.0001f)
        assertEquals(0.0f, VideoVolumeControl.gain(0), 0.0001f)
        // 越界先收敛，ExoPlayer 不接受超出 0..1 的 volume
        assertEquals(1.0f, VideoVolumeControl.gain(999), 0.0001f)
        assertEquals(0.0f, VideoVolumeControl.gain(-30), 0.0001f)
    }

    @Test
    fun videoVolumeIsIndependentFromVoiceCallConstants() {
        // 视频音量上限 100%，与语音通话音量的 200% 互不影响
        assertEquals(100, VideoVolumeControl.MAX_PCT)
        assertEquals(200, VoiceCallControl.MAX_PCT)
        assertEquals(100, VoiceCallControl.DEFAULT_PCT)
        assertEquals(100, VideoVolumeControl.DEFAULT_PCT)
    }
}
