package com.syncwatch.app

/**
 * 「语音开关 + 语音通话音量」的纯逻辑（v1.0.1，issue #6 / #7）。
 *
 * 为什么单独抽出来：
 *   - issue #6 要求把「语音开关」与「语音通话音量」合并成同一处操作；
 *   - issue #7 是"安卓端丢失了通话音量调整"——根因是它只挂在成员抽屉里，
 *     而平板没有抽屉（openMembersDrawer 直接早退）、手机也只有全屏才能开抽屉；
 *   - 合并之后开关与滑杆读写同一份状态（voiceMuted / voiceGainPct），
 *     这里把"什么算开着、关掉再开恢复到多少、实际增益是多少"收敛成纯函数，
 *     方便单测钉住边界（0% 等价于关、200% 上限、记忆值 <= 0 回默认）。
 */
object VoiceCallControl {

    const val MIN_PCT = 0
    const val MAX_PCT = 200
    const val DEFAULT_PCT = 100

    /** 音量百分比收敛到 0..200。 */
    fun clampPct(pct: Int): Int = pct.coerceIn(MIN_PCT, MAX_PCT)

    /** 语音通话此刻是否"开着"（未静音且音量 > 0）——拖到 0% 与关掉是同一个效果。 */
    fun isEnabled(muted: Boolean, gainPct: Int): Boolean = !muted && clampPct(gainPct) > 0

    /** 关掉再打开时恢复到哪个音量：记忆值 <= 0 没有意义，回默认 100%。 */
    fun restorePct(lastPct: Int): Int {
        val v = clampPct(lastPct)
        return if (v > 0) v else DEFAULT_PCT
    }

    /**
     * 拨动语音开关后的音量：
     *   - 关：音量原样留着（下次开能回到同一个音量）；
     *   - 开：当前音量是 0 时恢复到记忆值，否则保持当前音量。
     */
    fun pctAfterToggle(gainPct: Int, turnOn: Boolean, lastPct: Int): Int {
        val cur = clampPct(gainPct)
        if (!turnOn) return cur
        return if (cur > 0) cur else restorePct(lastPct)
    }

    /** 实际作用在远端音轨上的增益倍数（0.0–2.0）：静音一律为 0。 */
    fun effectiveGain(muted: Boolean, gainPct: Int): Double =
        if (muted) 0.0 else clampPct(gainPct) / 100.0
}
