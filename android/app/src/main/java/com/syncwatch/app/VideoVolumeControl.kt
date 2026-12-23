package com.syncwatch.app

/**
 * 「视频音量」的纯逻辑（v1.0.3，issue #11）。
 *
 * 视频音量直接作用在本机 ExoPlayer 上（player.volume，0.0–1.0），
 * 与语音通话音量（VoiceCallControl / VoiceClient.setRemoteGain）完全独立：
 * 语音关掉时也能调视频音量；它也不碰系统 STREAM_MUSIC 手势。
 *
 * 单独抽出来的原因与 VoiceCallControl 一致：把 0–100 的收敛、持久化恢复
 * 的默认值、百分比到 ExoPlayer 增益的换算钉成可单测的纯函数。
 */
object VideoVolumeControl {

    const val MIN_PCT = 0
    const val MAX_PCT = 100
    const val DEFAULT_PCT = 100

    /** 视频音量百分比收敛到 0..100。 */
    fun clampPct(pct: Int): Int = pct.coerceIn(MIN_PCT, MAX_PCT)

    /** 启动时从持久化恢复：越界先收敛，缺省/脏数据回默认 100%。 */
    fun restorePct(savedPct: Int): Int = clampPct(savedPct)

    /** 百分比换算成 ExoPlayer.volume（0.0–1.0）。 */
    fun gain(pct: Int): Float = clampPct(pct) / 100f
}
