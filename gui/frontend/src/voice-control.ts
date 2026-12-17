/**
 * voice-control.ts —— 「语音开关 + 语音通话音量」合并控件的纯逻辑（issue #6）。
 *
 * 背景：语音通话音量滑杆原来只在成员面板里，而"能不能听到对方"这件事被拆成了
 * 好几个分散的按钮/滑杆（控制条静音、成员面板滑杆）。issue #6 要求把「语音开关」
 * 与「语音通话音量」并成同一个控件，所以这里先把状态迁移写成纯函数：
 *   状态 = { muted, gainPct }，其中
 *     - muted   : 语音开关（关 = 静音对方语音，不动房间、不动麦克风）
 *     - gainPct : 通话音量（0..200，只影响本机播放）
 *   「开着」= !muted && gainPct > 0 —— 拖到 0 就等于关了，界面不会出现"开着但没声音"。
 */

export interface VoiceCallState {
  muted: boolean
  gainPct: number
}

export const VOICE_GAIN_MIN = 0
export const VOICE_GAIN_MAX = 200
export const VOICE_GAIN_DEFAULT = 100

/** 音量百分比收敛到 0..200 的整数；非法值回落默认 100。 */
export function clampVoiceGain(pct: number): number {
  if (!Number.isFinite(pct)) return VOICE_GAIN_DEFAULT
  return Math.max(VOICE_GAIN_MIN, Math.min(VOICE_GAIN_MAX, Math.round(pct)))
}

/** 语音通话当下是否能听到对方（= 语音开关处于"开"）。 */
export function isCallEnabled(s: VoiceCallState): boolean {
  return !s.muted && s.gainPct > 0
}

/** 关掉再打开时恢复到哪个音量：小于等于 0 的记忆值没有意义，回默认 100%。 */
export function restoreGain(lastGainPct: number): number {
  const v = clampVoiceGain(lastGainPct)
  return v > 0 ? v : VOICE_GAIN_DEFAULT
}

/**
 * 拨动语音开关。
 *   - 关：只置 muted，音量原样留着（下次打开能回到同一个音量）；
 *   - 开：解除静音，且如果当前音量是 0（上次被拖到 0 了），恢复到上次的音量。
 */
export function toggleCall(s: VoiceCallState, on: boolean, lastGainPct: number): VoiceCallState {
  if (on === isCallEnabled(s)) {
    return { muted: s.muted, gainPct: s.gainPct }
  }
  if (!on) {
    return { muted: true, gainPct: s.gainPct }
  }
  return {
    muted: false,
    gainPct: s.gainPct > 0 ? clampVoiceGain(s.gainPct) : restoreGain(lastGainPct),
  }
}

/** 拖动通话音量滑杆。只改 gainPct；静音由开关负责（拖到 0 时 isCallEnabled 自然变假）。 */
export function setCallGain(s: VoiceCallState, pct: number): VoiceCallState {
  return { muted: s.muted, gainPct: clampVoiceGain(pct) }
}

/** 实际作用在远端音轨上的增益倍数（静音或 0% 时为 0）。 */
export function effectiveCallGain(s: VoiceCallState): number {
  if (s.muted) return 0
  return clampVoiceGain(s.gainPct) / 100
}
