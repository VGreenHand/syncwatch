/**
 * useDucking —— 说话时压低影片音量（T06 / P0-B6 / US-8）。
 *
 * ## 三态分离（这是 US-8 AC4「不会恢复错音量」的根）
 *
 *   volumeBase   : 用户"意图值"（0..100）。只在【用户主动改】或【进房初始化】时变。
 *   volumeApplied: 最近一次真正下发给 mpv 的值（下沉时 = 压低后的值）。
 *   ducking      : 当前是否处于压低态。
 *
 * 下沉只动 `applied`，用户改音量只动 `base` —— 两者物理分离，所以"下沉期间手调滑杆"
 * 之后松口会恢复到**新 base**，而不是回到下沉前的旧值（AC4）。
 *
 * ## 触发条件（v1.0.2 重做，修「开麦就压低、影片一直像静音」）
 *
 * 必须同时满足：
 *   1. 设置开关开 / 在播放页 / 麦克风开着 / 未暂停；
 *   2. **检测到说话音量**（自适应环境底噪 + 高阈值 + 连续 3 帧，见 ducking-detector.ts）。
 *      —— 单纯"打开麦克风"不压低；只有麦克风电平明显高于环境底噪（默认 ≥ max(4.5%, 3×底噪)）
 *      并持续约 150ms 才判定为说话；安静约 1 秒后恢复。
 *
 * 压低目标约为 base 的 30%，但保留可听下限（DUCK_FLOOR）：绝不把影片压到 0（静音）。
 * 另加看门狗：压低态若 1.5s 收不到任何电平采样（设备被拔/分析器卡死），自动恢复 base，
 * 避免音量永远停在压低值回不来（v1.0.1 QA 报告 O-1）。
 */

import { useCallback, useEffect, useRef, useState } from 'react'
import { LogMsg } from '../wailsjs/go/main/App'
import {
  DUCK_FLOOR,
  DUCK_RATIO,
  DuckingDetector,
  duckedVolume,
  type DuckSampleResult,
} from './ducking-detector'

export { DUCK_FLOOR, DUCK_RATIO, duckedVolume }
/** 压低态超过多久收不到电平采样就强制恢复（毫秒） */
export const SAMPLE_WATCHDOG_MS = 1500

export interface UseDuckingOptions {
  /** 用户设置里的「说话时压低影片音量」开关 */
  enabled: boolean
  /** 是否处于播放页（离房/回首页要立即恢复） */
  active: boolean
  /** 麦克风是否开启（关麦不再触发，且要立即恢复） */
  micOn: boolean
  /** 播放器是否暂停（暂停时不下发，避免留副作用） */
  paused: boolean
  /** 进播放页时的初始 base（来自 GetState().volume） */
  initialBase: number
  /** 订阅麦克风电平（voice.subscribeLevel） */
  subscribeLevel: (cb: (rms: number) => void) => () => void
  /** 真正下发音量（App 传 SetVolume 绑定） */
  apply: (v: number) => void
}

export interface UseDuckingApi {
  /** 用户意图值（UI 显示这个，不显示 applied） */
  base: number
  /** 最近一次下发的值 */
  applied: number
  /** 当前是否在压低 */
  ducking: boolean
  /** 用户改音量：只动 base；未在压低则立刻下发 */
  setBase: (v: number) => void
}

const clampVolume = (v: number): number => {
  if (!Number.isFinite(v)) return 100
  return Math.max(0, Math.min(100, Math.round(v)))
}

export function useDucking(opts: UseDuckingOptions): UseDuckingApi {
  const { enabled, active, micOn, paused, subscribeLevel, apply } = opts

  const [base, setBaseState] = useState<number>(() => clampVolume(opts.initialBase))
  const [applied, setApplied] = useState<number>(() => clampVolume(opts.initialBase))
  const [ducking, setDucking] = useState<boolean>(false)

  const baseRef = useRef<number>(clampVolume(opts.initialBase))
  const appliedRef = useRef<number>(clampVolume(opts.initialBase))
  const duckingRef = useRef<boolean>(false)
  /** 最近一次收到采样的时间（看门狗用） */
  const lastSampleAt = useRef<number>(0)
  const detectorRef = useRef<DuckingDetector>(new DuckingDetector())
  /** 最近一次运行时条件（电平回调里读，避免闭包拿到旧值） */
  const condRef = useRef({ enabled, active, micOn, paused })
  condRef.current = { enabled, active, micOn, paused }

  /** 唯一的下发出口：记 applied + 调 SetVolume */
  const send = useCallback(
    (v: number) => {
      appliedRef.current = v
      setApplied(v)
      try {
        apply(v)
      } catch {
        /* SetVolume 失败不能影响播放，下一次状态变化会再同步 */
      }
    },
    [apply],
  )

  /** 立即恢复（幂等）：只在下沉态才下发，避免"没压低也发一条"的多余 IPC */
  const duckEnd = useCallback(
    (reason: string) => {
      detectorRef.current.forceEnd()
      lastSampleAt.current = 0
      if (!duckingRef.current) return
      duckingRef.current = false
      setDucking(false)
      send(baseRef.current)
      LogMsg(`[voice] duck end base=${baseRef.current} reason=${reason}`)
    },
    [send],
  )

  const duckStart = useCallback(
    (info: DuckSampleResult) => {
      const c = condRef.current
      if (duckingRef.current) return
      if (!c.enabled || !c.active || !c.micOn) return
      if (c.paused) return
      // base 已静音（0）或太低（<= 1）：没有可压的余量，跳过，避免恢复时留下错误值
      if (baseRef.current <= 1) return
      const ducked = duckedVolume(baseRef.current)
      if (ducked >= baseRef.current) return
      duckingRef.current = true
      setDucking(true)
      LogMsg(
        `[voice] duck start base=${baseRef.current}→${ducked} rms=${info.rms.toFixed(3)} ` +
          `floor=${info.noiseFloor.toFixed(3)} on=${info.onThreshold.toFixed(3)}`,
      )
      send(ducked)
    },
    [send],
  )

  /** 电平 → 语音检测（自适应底噪 + 双阈值）→ 下沉/恢复 */
  const onSample = useCallback(
    (rms: number) => {
      const c = condRef.current
      if (!c.enabled || !c.active || !c.micOn || c.paused) {
        duckEnd('cond-off')
        return
      }
      const now = Date.now()
      lastSampleAt.current = now
      const res = detectorRef.current.feed(rms, now)
      if (res.started) {
        duckStart(res)
      } else if (res.ended) {
        duckEnd('quiet')
      }
    },
    [duckStart, duckEnd],
  )

  useEffect(() => {
    const off = subscribeLevel(onSample)
    return off
  }, [subscribeLevel, onSample])

  /** 用户改音量（所有 UI 入口最终都到这里） */
  const setBase = useCallback(
    (v: number) => {
      const next = clampVolume(v)
      baseRef.current = next
      setBaseState(next)
      if (!duckingRef.current) {
        send(next)
        return
      }
      // 压低中：只记 base，不下发。若压到 0 说明用户主动静音，直接结束下沉并下发 0。
      if (next === 0) {
        duckingRef.current = false
        setDucking(false)
        detectorRef.current.forceEnd()
        send(0)
      }
    },
    [send],
  )

  // 运行时条件变化：关麦 / 关开关 / 离房 / 暂停 → 立即恢复，并重置检测器（下次开麦重新估底噪）
  useEffect(() => {
    if (!enabled || !active || !micOn || paused) {
      duckEnd('cond-change')
      detectorRef.current.reset()
    }
  }, [enabled, active, micOn, paused, duckEnd])

  // 看门狗：压低态超过 SAMPLE_WATCHDOG_MS 没收到采样 → 强制恢复，避免永远停在压低值
  useEffect(() => {
    if (!ducking) return
    const timer = window.setInterval(() => {
      if (!duckingRef.current) return
      const now = Date.now()
      if (lastSampleAt.current > 0 && now - lastSampleAt.current > SAMPLE_WATCHDOG_MS) {
        LogMsg(`[voice] duck watchdog: no sample for ${now - lastSampleAt.current}ms`)
        duckEnd('watchdog')
      }
    }, 250)
    return () => window.clearInterval(timer)
  }, [ducking, duckEnd])

  // 进播放页/初始化时同步 base（GetState().volume 到了之后调用 setBase）
  useEffect(() => {
    if (!active) return
    const v = clampVolume(opts.initialBase)
    if (Math.abs(v - baseRef.current) > 0.5 && !duckingRef.current) {
      baseRef.current = v
      setBaseState(v)
      send(v)
    }
    // initialBase 只在进播放页时要读一次，后续由用户改动驱动
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [active])

  return { base, applied, ducking, setBase }
}
