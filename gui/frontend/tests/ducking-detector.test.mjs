/**
 * ducking-detector 的单元测试（v1.0.2 重做「说话时压低影片」）。
 *   cd gui/frontend && npm test
 *
 * 核心回归目标：
 *   1. 打开麦克风本身不会触发压低（预热期内的高电平/开麦爆音不压）；
 *   2. 只有电平明显高于环境底噪并连续 3 帧（约 150ms）才判为说话；
 *   3. 环境底噪自适应抬高阈值——底噪大时轻微的说话声/噪声不会持续压低；
 *   4. 安静约 1 秒后恢复；两阈值之间保持滞回，不抖动；
 *   5. 压低目标不会把影片压成 0（静音）。
 */

import test from 'node:test'
import assert from 'node:assert/strict'

import { DuckingDetector, duckedVolume } from '../src/ducking-detector.ts'

const NOW0 = 1_000_000

/** 按 50ms 一帧喂一串电平，返回每帧结果与首次 started/ended 时间。 */
function feed(det, levels, startMs = NOW0) {
  const out = []
  for (let i = 0; i < levels.length; i += 1) {
    const t = startMs + i * 50
    out.push({ t, ...det.feed(levels[i], t) })
  }
  return out
}

const last = (arr) => arr[arr.length - 1]

test('开麦后单纯环境噪声不会触发压低（含预热期）', () => {
  const det = new DuckingDetector()
  // 600ms 预热：奇怪的初始噪声/爆音也不能判说话
  const warmup = Array(12).fill(0.12)
  const warm = feed(det, warmup)
  assert.ok(warm.every((r) => r.warmingUp), '前 600ms 必须处于预热期')
  assert.ok(warm.every((r) => !r.started), '预热期内不能触发压低')

  // 之后是真实房间底噪（RMS 0.01~0.025 波动）持续 3 秒 → 仍不触发
  const noise = Array.from({ length: 60 }, (_, i) => 0.012 + (i % 5) * 0.003)
  const res = feed(det, noise, NOW0 + 650)
  assert.ok(!res.some((r) => r.started), '底噪波动不应触发压低')
  assert.equal(last(res).speaking, false)
})

test('检测到明显说话声：连续 3 帧才触发，2 帧不触发', () => {
  const det = new DuckingDetector()
  const quiet = Array(16).fill(0.008) // 800ms 底噪 + 预热
  feed(det, quiet)

  const twoFrames = feed(det, [0.15, 0.16], NOW0 + 850)
  assert.ok(!twoFrames.some((r) => r.started), '2 帧（100ms）不足以判说话')

  const third = det.feed(0.18, NOW0 + 1000)
  assert.equal(third.started, true, '第 3 帧（150ms）应判定说话')
  assert.equal(third.speaking, true)
})

test('安静约 1000ms 后才恢复，期间不恢复；介于两阈值之间保持滞回', () => {
  const det = new DuckingDetector()
  feed(det, Array(16).fill(0.008))
  let r = det.feed(0.16, NOW0 + 850)
  r = det.feed(0.16, NOW0 + 900)
  r = det.feed(0.16, NOW0 + 950)
  assert.equal(r.started, true)
  const tDuck = NOW0 + 950

  // 低于安静阈值持续 950ms → 不应恢复
  let endedAt = null
  for (let t = tDuck + 50; t <= tDuck + 950; t += 50) {
    const res = det.feed(0.005, t)
    if (res.ended) endedAt = t
  }
  assert.equal(endedAt, null, '安静未满 1s 不能恢复')

  // 中途冒出一个介于安静/开口阈值之间的声音（0.03）：保持压低且重置安静计时
  const mid = det.feed(0.035, tDuck + 1000)
  assert.equal(mid.ended, false)
  assert.equal(mid.speaking, true)

  // 之后需要重新安静满 1s
  for (let t = tDuck + 1050; t < tDuck + 2000; t += 50) {
    const res = det.feed(0.005, t)
    assert.equal(res.ended, false, '安静计时被重置后不能提前恢复')
  }
  const end = det.feed(0.005, tDuck + 2050)
  assert.equal(end.ended, true, '安静满 1s 应恢复')
  assert.equal(end.speaking, false)
})

test('高底噪房间自适应抬高阈值：普通噪声/小声不触发，大声仍触发', () => {
  const det = new DuckingDetector()
  // 房间底噪约 0.04（会超过旧固定阈值 0.02/0.045），持续 4 秒
  feed(det, Array(16).fill(0.04))
  const noisy = feed(det, Array.from({ length: 80 }, (_, i) => 0.038 + (i % 4) * 0.002), NOW0 + 850)
  assert.ok(!noisy.some((r) => r.started), '底噪 0.04 自身不应触发压低')

  const floor = det.noiseFloor
  assert.ok(floor > 0.025, `底噪估计应逐步抬高，实际 ${floor}`)
  assert.ok(det.onThreshold > 0.08, `开口阈值应高于底噪，实际 ${det.onThreshold}`)

  // 0.09 仍低于自适应阈值(≈0.12)，不触发
  const soft = feed(det, [0.09, 0.09, 0.09], NOW0 + 5000)
  assert.ok(!soft.some((r) => r.started), '仅略高于旧阈值、未明显高于底噪的声音不触发')

  // 0.22 明显高于阈值 → 触发
  let started = false
  for (let i = 0; i < 3; i += 1) {
    const res = det.feed(0.22, NOW0 + 5200 + i * 50)
    if (res.started) started = true
  }
  assert.equal(started, true, '明显高于底噪的说话声应触发')
})

test('reset 后重新预热、重新估底噪；forceEnd 可强制结束', () => {
  const det = new DuckingDetector()
  feed(det, Array(16).fill(0.008))
  det.feed(0.2, NOW0 + 850)
  det.feed(0.2, NOW0 + 900)
  const r = det.feed(0.2, NOW0 + 950)
  assert.equal(r.speaking, true)
  assert.equal(det.forceEnd(), true)
  assert.equal(det.forceEnd(), false)

  det.reset()
  // reset 后第一帧高电平处于预热期，不触发
  const first = det.feed(0.5, NOW0 + 2000)
  assert.equal(first.warmingUp, true)
  assert.equal(first.started, false)
  assert.equal(first.speaking, false)
})

test('duckedVolume：约 30% 且保留可听下限，永不把正常音量压成 0', () => {
  assert.equal(duckedVolume(100), 30)
  assert.equal(duckedVolume(80), 24)
  assert.equal(duckedVolume(50), 15)
  // 低音量时不再按 30% 压到近乎无声：保留至少 8%（但不高于 base-1）
  assert.equal(duckedVolume(20), 8)
  assert.equal(duckedVolume(10), 8)
  assert.equal(duckedVolume(9), 8)
  assert.equal(duckedVolume(5), 4)
  assert.equal(duckedVolume(2), 1)
  assert.equal(duckedVolume(0), 0)
  for (const v of [1, 2, 3, 5, 8, 10, 20, 35, 60, 100]) {
    const d = duckedVolume(v)
    assert.ok(d < v || v <= 1, `base=${v} 压低值 ${d} 应小于原值`)
    assert.ok(Number.isInteger(d) && d >= 0)
    if (v >= 2) assert.ok(d >= 1, `base=${v} 不应压成静音 0`)
  }
})
