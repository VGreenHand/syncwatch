/**
 * voice-devices 的单元测试（QA P2-1）。
 *
 * 用 node:test 直接跑：Node 22 起原生剥离 .ts 类型，不需要额外依赖与打包
 * （前端只装了 vite/tsc，没有 vitest；为这点纯逻辑引一套测试框架不划算）。
 *   cd gui/frontend && npm test
 *
 * 守的核心一条：**未授权时 enumerateDevices 只返回「系统默认」，
 * 这时不能把"列表里没有我选的设备"当成"设备被拔掉了"**——
 * 否则用户上次选的麦克风/扬声器会被清成 '' 并落盘，授权后再也没有"上次选择"可沿用。
 */

import test from 'node:test'
import assert from 'node:assert/strict'

import {
  DEFAULT_DEVICE_ID,
  hasRealDevices,
  needsDevicePermission,
  pickFallback,
  planFallback,
} from '../src/voice-devices.ts'

const DEFAULT = { deviceId: DEFAULT_DEVICE_ID, label: '系统默认' }

/** 未授权时的枚举结果：只有首项「系统默认」。 */
const UNAUTHORIZED_LISTS = { mics: [DEFAULT], speakers: [DEFAULT] }

/** 授权后的枚举结果：系统默认 + 真实设备。 */
const AUTHORIZED_LISTS = {
  mics: [DEFAULT, { deviceId: 'mic-1', label: '麦克风 1' }, { deviceId: 'mic-2', label: '麦克风 2' }],
  speakers: [DEFAULT, { deviceId: 'spk-1', label: '扬声器 1' }],
}

test('未授权时识别为"还需要权限"', () => {
  assert.equal(hasRealDevices(UNAUTHORIZED_LISTS), false)
  assert.equal(needsDevicePermission(UNAUTHORIZED_LISTS), true)
  assert.equal(needsDevicePermission(AUTHORIZED_LISTS), false)
})

test('P2-1：未授权空列表不得覆盖已保存的设备 ID', () => {
  // 这是 QA 报的核心回归：启动时（未授权）跑了 fallback 校验，
  // 把已保存的 'mic-2' 判成"设备不在了" → 返回 '' → 调用方落盘清空。
  for (const saved of ['mic-2', 'spk-1', 'some-saved-id']) {
    const plan = planFallback(saved, [DEFAULT], UNAUTHORIZED_LISTS)
    assert.equal(plan.apply, false, `未授权时不该执行回退校验（saved=${saved}）`)
    assert.equal(plan.next, saved, `已保存的 deviceId 必须原样保留（saved=${saved}）`)
  }
})

test('授权后：仍在列表里的选择保持不变', () => {
  const plan = planFallback('mic-2', AUTHORIZED_LISTS.mics, AUTHORIZED_LISTS)
  assert.equal(plan.apply, true)
  assert.equal(plan.next, 'mic-2')
})

test('授权后：真的不在了才回退系统默认', () => {
  const plan = planFallback('mic-gone', AUTHORIZED_LISTS.mics, AUTHORIZED_LISTS)
  assert.equal(plan.apply, true)
  assert.equal(plan.next, DEFAULT_DEVICE_ID)
})

test('授权后：本来就是系统默认时不做任何事', () => {
  const plan = planFallback(DEFAULT_DEVICE_ID, AUTHORIZED_LISTS.mics, AUTHORIZED_LISTS)
  assert.equal(plan.apply, true)
  assert.equal(plan.next, DEFAULT_DEVICE_ID)
  // 与既有的 pickFallback 语义保持一致（前者是后者的门控包装）
  assert.equal(plan.next, pickFallback(DEFAULT_DEVICE_ID, AUTHORIZED_LISTS.mics))
})

test('只有一类设备被枚举到时，另一类的空列表不挡住这一类的回退校验', () => {
  // 例：机器没有麦克风但有两个扬声器 —— 此时列表里确实"没有真实麦克风"，
  // 需要对麦克风做回退（清成系统默认），不能被"整机没授权"的判定误拦住。
  const lists = {
    mics: [DEFAULT],
    speakers: [DEFAULT, { deviceId: 'spk-1', label: '扬声器 1' }],
  }
  assert.equal(needsDevicePermission(lists), false)
  const micPlan = planFallback('mic-gone', lists.mics, lists)
  assert.equal(micPlan.apply, true)
  assert.equal(micPlan.next, DEFAULT_DEVICE_ID)
})
