import {
  clampVoiceGain,
  isCallEnabled,
  setCallGain,
  toggleCall,
  VOICE_GAIN_MAX,
  VOICE_GAIN_MIN,
  type VoiceCallState,
} from './voice-control'

/**
 * VoiceCallControl —— 「语音开关 + 语音通话音量」合并后的唯一控件（issue #6）。
 *
 * 合并口径：一个开关 + 一条滑杆占同一块区域，
 *   - 开关 = 能不能听到对方（关掉只是本机静音，不影响房间、不影响自己的麦克风）；
 *   - 滑杆 = 通话音量 0–200%（只改本机播放音量，不改变对方麦克风）。
 * 控制条上的「静音对方」按钮仍然保留（快捷入口），它和这里的开关读写同一份状态，
 * 所以两边永远不会打架（都由 useVoice 的 remoteMuted / gainPct 驱动）。
 */
export interface VoiceCallControlProps {
  /** 当前是否静音对方语音（= 语音开关处于关） */
  muted: boolean
  /** 当前通话音量百分比 0..200 */
  gainPct: number
  /** 关掉再打开时恢复到哪个音量（上次的非零音量） */
  lastGainPct: number
  /** 切换静音（useVoice.toggleRemoteMuted） */
  onToggleMuted: () => void
  /** 改通话音量（useVoice.setGainPct） */
  onGainChange: (pct: number) => void
}

export function VoiceCallControl(props: VoiceCallControlProps) {
  const state: VoiceCallState = { muted: props.muted, gainPct: props.gainPct }
  const on = isCallEnabled(state)
  const gain = clampVoiceGain(props.gainPct)

  const flip = (next: boolean) => {
    const after = toggleCall(state, next, props.lastGainPct)
    if (after.muted !== props.muted) props.onToggleMuted()
    if (after.gainPct !== props.gainPct) props.onGainChange(after.gainPct)
  }

  const slide = (pct: number) => {
    const after = setCallGain(state, pct)
    if (after.gainPct !== props.gainPct) props.onGainChange(after.gainPct)
  }

  return (
    <div className="voice-call" data-voice="call">
      <div className="voice-call-head">
        <span className="voice-call-title">语音通话</span>
        <span className="voice-call-state">{on ? '已开启' : '已关闭'}</span>
        <label className="switch" data-voice="call-switch" title={on ? '关闭语音通话' : '打开语音通话'}>
          <input type="checkbox" checked={on} onChange={(e) => flip(e.currentTarget.checked)} />
          <span className="switch-track" />
        </label>
      </div>

      <div className="voice-gain-head">
        <span>通话音量 {gain}%</span>
        {props.muted && <span className="voice-gain-muted">已静音</span>}
      </div>
      <input
        className="voice-gain-slider"
        type="range"
        min={VOICE_GAIN_MIN}
        max={VOICE_GAIN_MAX}
        step={10}
        value={gain}
        disabled={!on}
        onChange={(e) => slide(Number(e.currentTarget.value))}
        aria-label="通话音量"
      />
      <div className="voice-gain-hint">开关与音量在同一处：关掉就听不到对方；滑杆只改本机播放音量</div>
    </div>
  )
}
