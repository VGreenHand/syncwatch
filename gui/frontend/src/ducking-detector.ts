/**
 * ducking-detector.ts —— 「说话时压低影片音量」的语音检测状态机（纯逻辑，可单测）。
 *
 * 为什么不用固定阈值（v1.0.1 的问题）：
 *   WebView2 采集麦克风后会经过浏览器 AGC（自动增益），不同麦克风、不同房间的
 *   底噪 RMS 能从 0.002 一直到 0.03 以上。原来写死 `RMS_ON=0.020 / RMS_OFF=0.012`
 *   的后果是：真实房间底噪经常高于 0.020（连呼吸/风扇声都算“开口”），
 *   于是**一开麦就持续压低、松口也回不来**，影片一直停在 30% 听起来像静音。
 *
 * 现在改成「自适应底噪 + 双阈值滞回」：
 *   1. 开麦后先预热 warmupMs（默认 600ms），只用来估环境底噪，不触发压低；
 *   2. noiseFloor 跟踪非说话时的底噪：下降快（0.3）、上升慢（0.015），说话期间冻结；
 *   3. 开口阈值 = max(absOn, floor * multOn)；安静阈值 = max(absOff, floor * multOff)，
 *      保证 off < on（滞回），避免在阈值附近抖动；
 *   4. 连续 framesToDuck 帧（默认 3 帧 / 150ms）高于开口阈值才判“说话”；
 *      低于安静阈值并持续 quietMs（默认 1000ms）才判“安静”并恢复；
 *   5. 说话很小时不会触发；环境噪声很大时阈值自动抬高，尽可能只对“明显高于底噪”的声音压低。
 *
 * 所有时间参数由调用方传入（毫秒），便于单测不依赖真实时钟。
 */

export interface DuckingDetectorConfig {
  /** 开麦后先收集多少毫秒环境底噪（期间不触发压低） */
  warmupMs?: number
  /** 连续多少帧高于开口阈值才判为说话 */
  framesToDuck?: number
  /** 低于安静阈值持续多少毫秒才判为安静 */
  quietMs?: number
  /** 绝对开口阈值（RMS，0..1）/ 绝对安静阈值 */
  absOn?: number
  absOff?: number
  /** 相对底噪的倍数：开口 / 安静 */
  noiseMultOn?: number
  noiseMultOff?: number
  /** 底噪估计的下限 / 上限（避免把底噪估到 0 或无限抬高） */
  noiseFloorMin?: number
  noiseFloorMax?: number
}

export const DUCK_DEFAULTS = {
  warmupMs: 600,
  framesToDuck: 3,
  quietMs: 1000,
  absOn: 0.045,
  absOff: 0.028,
  noiseMultOn: 3.0,
  noiseMultOff: 2.0,
  noiseFloorMin: 0.002,
  noiseFloorMax: 0.08,
} as const

export interface DuckSampleResult {
  /** 当前是否应处于压低态（说话中） */
  speaking: boolean
  /** 本帧是否刚从安静变为说话 */
  started: boolean
  /** 本帧是否刚从说话变为安静 */
  ended: boolean
  /** 本帧输入电平（已归一化到 0..1） */
  rms: number
  /** 当前底噪估计 */
  noiseFloor: number
  /** 当前开口阈值 / 安静阈值 */
  onThreshold: number
  offThreshold: number
  /** 本帧是否处于开麦预热期 */
  warmingUp: boolean
}

const clampRms = (v: number): number => {
  if (!Number.isFinite(v)) return 0
  return Math.max(0, Math.min(1, v))
}

/** 压低比例：说话时影片音量 = round(base * 0.3) */
export const DUCK_RATIO = 0.3
/** 压低后至少保留的可听音量（百分比）：避免低音量时被压成 0 / 近乎静音 */
export const DUCK_FLOOR = 8

const clampVolume = (v: number): number => {
  if (!Number.isFinite(v)) return 100
  return Math.max(0, Math.min(100, Math.round(v)))
}

/** 计算压低后的目标音量：约为 base 的 30%，但保留可听下限且绝不压成 0。 */
export function duckedVolume(baseInput: number): number {
  const base = clampVolume(baseInput)
  if (base <= 0) return 0
  const scaled = Math.round(base * DUCK_RATIO)
  const floored = Math.max(scaled, Math.min(base - 1, DUCK_FLOOR))
  return Math.max(0, Math.min(base, floored))
}

export class DuckingDetector {
  private readonly cfg: Required<DuckingDetectorConfig>
  private floor: number
  private startedAt: number | null = null
  private loudFrames = 0
  private quietSince: number | null = null
  private speaking = false
  private calibratedLogged = false

  constructor(cfg: DuckingDetectorConfig = {}) {
    this.cfg = { ...DUCK_DEFAULTS, ...cfg }
    this.floor = this.cfg.noiseFloorMin
  }

  /** 重置（关麦 / 关开关 / 离房 / 暂停后重新开始时调用）。 */
  reset(): void {
    this.floor = this.cfg.noiseFloorMin
    this.startedAt = null
    this.loudFrames = 0
    this.quietSince = null
    this.speaking = false
    this.calibratedLogged = false
  }

  /** 当前底噪估计（诊断/日志用）。 */
  get noiseFloor(): number {
    return this.floor
  }

  /** 当前开口阈值（诊断/日志用）。 */
  get onThreshold(): number {
    return Math.max(this.cfg.absOn, this.floor * this.cfg.noiseMultOn)
  }

  /** 当前安静阈值（诊断/日志用）。 */
  get offThreshold(): number {
    return Math.max(this.cfg.absOff, this.floor * this.cfg.noiseMultOff)
  }

  /** 消费一帧电平（rms 0..1），返回判定结果。 */
  feed(rmsInput: number, nowMs: number): DuckSampleResult {
    const rms = clampRms(rmsInput)
    if (this.startedAt === null) {
      this.startedAt = nowMs
    }
    const warmingUp = nowMs - this.startedAt < this.cfg.warmupMs
    const onThreshold = this.onThreshold
    const offThreshold = this.offThreshold

    // —— 底噪跟踪：只在非压低态更新；下降快、上升慢；说话期间冻结 ——
    if (!this.speaking) {
      if (rms < this.floor) {
        this.floor += (rms - this.floor) * 0.3
      } else if (rms < onThreshold) {
        // 只有明显不像说话（低于开口阈值）时才允许缓慢抬高底噪，
        // 避免把持续说话声误学成“环境噪声”。
        this.floor += (rms - this.floor) * 0.015
      }
      this.floor = Math.max(this.cfg.noiseFloorMin, Math.min(this.cfg.noiseFloorMax, this.floor))
    }

    let started = false
    let ended = false

    if (!this.speaking) {
      if (!warmingUp && rms > onThreshold) {
        this.loudFrames += 1
        if (this.loudFrames >= this.cfg.framesToDuck) {
          this.speaking = true
          started = true
          this.loudFrames = 0
          this.quietSince = null
        }
      } else {
        this.loudFrames = 0
      }
    } else {
      if (rms < offThreshold) {
        if (this.quietSince === null) {
          this.quietSince = nowMs
        } else if (nowMs - this.quietSince >= this.cfg.quietMs) {
          this.speaking = false
          ended = true
          this.quietSince = null
          this.loudFrames = 0
        }
      } else {
        // 处于两阈值之间：保持现状，并认为“还有声音”，不累计安静时间
        this.quietSince = null
      }
    }

    if (!warmingUp && !this.calibratedLogged) {
      this.calibratedLogged = true
    }

    return {
      speaking: this.speaking,
      started,
      ended,
      rms,
      noiseFloor: this.floor,
      onThreshold: this.onThreshold,
      offThreshold: this.offThreshold,
      warmingUp,
    }
  }

  /** 外部强制结束（看门狗）：返回是否原本处于压低态。 */
  forceEnd(): boolean {
    const was = this.speaking
    this.speaking = false
    this.loudFrames = 0
    this.quietSince = null
    return was
  }
}
