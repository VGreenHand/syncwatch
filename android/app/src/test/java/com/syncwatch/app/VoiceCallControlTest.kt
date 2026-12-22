package com.syncwatch.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.1 issue #6 / #7 的边界：语音开关与通话音量合并后，
 * "什么算开着"、"关掉再开恢复多少"、"实际增益是多少"必须是同一套口径，
 * 否则会出现"开关显示开着但没声音"或者"关掉以后再打开变成 0%"。
 */
class VoiceCallControlTest {

    @Test
    fun clampPctKeepsGainInsideZeroToTwoHundred() {
        assertEquals(0, VoiceCallControl.clampPct(-5))
        assertEquals(0, VoiceCallControl.clampPct(0))
        assertEquals(150, VoiceCallControl.clampPct(150))
        assertEquals(200, VoiceCallControl.clampPct(200))
        assertEquals(200, VoiceCallControl.clampPct(999))
    }

    @Test
    fun enabledMeansNotMutedAndGainAboveZero() {
        assertTrue(VoiceCallControl.isEnabled(muted = false, gainPct = 100))
        assertTrue(VoiceCallControl.isEnabled(muted = false, gainPct = 200))
        // 拖到 0% 与"关掉"是同一个效果：都听不到对方
        assertFalse(VoiceCallControl.isEnabled(muted = false, gainPct = 0))
        assertFalse(VoiceCallControl.isEnabled(muted = true, gainPct = 100))
        assertFalse(VoiceCallControl.isEnabled(muted = true, gainPct = 200))
    }

    @Test
    fun restorePctFallsBackToDefaultWhenMemoryIsZeroOrNegative() {
        assertEquals(100, VoiceCallControl.restorePct(0))
        assertEquals(100, VoiceCallControl.restorePct(-30))
        assertEquals(100, VoiceCallControl.restorePct(VoiceCallControl.DEFAULT_PCT))
        assertEquals(150, VoiceCallControl.restorePct(150))
        assertEquals(200, VoiceCallControl.restorePct(500))
    }

    @Test
    fun togglingOffKeepsGainAndTogglingOnRestoresWhenGainIsZero() {
        // 关：音量原样留着，下次打开能回到同一个音量
        assertEquals(150, VoiceCallControl.pctAfterToggle(gainPct = 150, turnOn = false, lastPct = 150))

        // 开：当前音量正常时保持不动
        assertEquals(150, VoiceCallControl.pctAfterToggle(gainPct = 150, turnOn = true, lastPct = 120))

        // 开：当前被拖到 0% 时恢复到上次的音量
        assertEquals(120, VoiceCallControl.pctAfterToggle(gainPct = 0, turnOn = true, lastPct = 120))

        // 开：记忆值也是 0（从没调过）时回默认 100%
        assertEquals(100, VoiceCallControl.pctAfterToggle(gainPct = 0, turnOn = true, lastPct = 0))

        // 任何越界输入都要先收敛
        assertEquals(200, VoiceCallControl.pctAfterToggle(gainPct = 999, turnOn = false, lastPct = 100))
        assertEquals(0, VoiceCallControl.pctAfterToggle(gainPct = -10, turnOn = false, lastPct = 100))
    }

    @Test
    fun effectiveGainIsPercentOverHundredAndZeroWhenMuted() {
        assertEquals(1.0, VoiceCallControl.effectiveGain(muted = false, gainPct = 100), 0.0001)
        assertEquals(2.0, VoiceCallControl.effectiveGain(muted = false, gainPct = 200), 0.0001)
        assertEquals(1.5, VoiceCallControl.effectiveGain(muted = false, gainPct = 150), 0.0001)
        assertEquals(0.0, VoiceCallControl.effectiveGain(muted = false, gainPct = 0), 0.0001)
        // 静音优先：开着 200% 也不能漏声音出去
        assertEquals(0.0, VoiceCallControl.effectiveGain(muted = true, gainPct = 200), 0.0001)
        // 越界收敛后仍要在 0–2 之间（VoiceClient.setVolume 不接受超范围值）
        assertEquals(2.0, VoiceCallControl.effectiveGain(muted = false, gainPct = 999), 0.0001)
    }

    @Test
    fun maxPctMatchesVoiceClientConstant() {
        assertEquals(VoiceCallControl.MAX_PCT, VoiceClient.MAX_GAIN_PCT)
    }
}
