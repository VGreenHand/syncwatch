/**
 * verify 单元测试（Issue #18：片源一致性 / 房主 / 校验模式 / 双重播放拦截）。
 *   cd gui/frontend && node --test tests/*.test.mjs
 *
 * 前端判定必须与服务端 server/main.go 的 refReadyForPlay / computeFileMatchLocked
 * 以及 gui/app.go 的 playBlockReasonLocked / isSelfMismatchedLocked 完全同口径，
 * 否则界面不拦、后端拦（或反之）。这里逐条对照。
 */

import test from 'node:test'
import assert from 'node:assert/strict'

import {
  badMembers,
  isHost,
  isHostMember,
  memberMatch,
  playBlocked,
  playBlockReason,
  roomHasRef,
  selfMismatched,
  verifyModeLabel,
} from '../src/verify.ts'

const HASH_A = 'a'.repeat(64)
const HASH_B = 'b'.repeat(64)

const m = (name, fileMatch, extra = {}) => ({ name, fileMatch, online: true, ...extra })

test('memberMatch：未知/缺失 fileMatch 一律按 pending', () => {
  assert.equal(memberMatch({ name: 'A', fileMatch: 'ok' }), 'ok')
  assert.equal(memberMatch({ name: 'A', fileMatch: 'mismatch' }), 'mismatch')
  assert.equal(memberMatch({ name: 'A', fileMatch: 'pending' }), 'pending')
  assert.equal(memberMatch({ name: 'A' }), 'pending')
  assert.equal(memberMatch({ name: 'A', fileMatch: 'weird' }), 'pending')
})

test('isHostMember：优先 isHost 标记，缺省按昵称匹配 host', () => {
  assert.equal(isHostMember({ name: 'A', isHost: true }, 'B'), true)
  assert.equal(isHostMember({ name: 'A' }, 'A'), true)
  assert.equal(isHostMember({ name: 'A' }, 'B'), false)
  assert.equal(isHostMember({ name: 'A' }, ''), false)
})

test('roomHasRef：有 refHash 或有正时长才算（与服务端 refReadyForPlay / 前端口径一致）', () => {
  assert.equal(roomHasRef('', 0), false)
  assert.equal(roomHasRef(HASH_A, 0), true)
  assert.equal(roomHasRef('', 7200), true)
  assert.equal(roomHasRef(HASH_A, 7200), true)
})

test('房间无参考片源：不拦截（旧服务器/旧房间行为不变）', () => {
  const state = { host: 'A', verifyMode: 'strict', refFile: '', refDuration: 0, refHash: '', members: [m('A', 'mismatch')], myName: 'A' }
  assert.equal(playBlocked(state), false)
  assert.equal(badMembers(state).length, 0)
  assert.equal(selfMismatched(state), false)
  assert.equal(playBlockReason(state), '')
})

test('全员 ok：不拦截', () => {
  const state = {
    host: 'A', verifyMode: 'strict', refFile: 'movie.mkv', refDuration: 7200, refHash: HASH_A,
    members: [m('A', 'ok', { isHost: true }), m('B', 'ok')], myName: 'A',
  }
  assert.equal(playBlocked(state), false)
  assert.equal(selfMismatched(state), false)
  assert.equal(playBlockReason(state), '')
  assert.equal(isHost(state), true)
})

test('任一成员 mismatch：拦截，原因点名成员 + 校验模式；自己 ok 不算 selfMismatch', () => {
  const state = {
    host: 'A', verifyMode: 'strict', refFile: 'movie.mkv', refDuration: 7200, refHash: HASH_A,
    members: [m('A', 'ok', { isHost: true }), m('B', 'ok'), m('C', 'mismatch')], myName: 'A',
  }
  assert.equal(playBlocked(state), true)
  assert.equal(selfMismatched(state), false)
  const reason = playBlockReason(state)
  assert.match(reason, /C（不一致）/)
  assert.match(reason, /严格校验/)
  assert.match(reason, /切换为「仅校验时长」/)
})

test('仅 pending 成员：同样拦截，原因里标"待校验"，模式文案随 verifyMode 变化', () => {
  const state = {
    host: 'A', verifyMode: 'lenient', refFile: 'movie.mkv', refDuration: 7200, refHash: HASH_A,
    members: [m('A', 'ok', { isHost: true }), m('B', 'pending')], myName: 'A',
  }
  assert.equal(playBlocked(state), true)
  const reason = playBlockReason(state)
  assert.match(reason, /B（待校验）/)
  assert.match(reason, /仅校验时长/)
  assert.equal(verifyModeLabel('lenient'), '仅校验时长')
  assert.equal(verifyModeLabel('strict'), '严格校验（哈希）')
})

test('自己 mismatch：selfMismatched=true；房主与非房主的指引文案不同', () => {
  const hostSelf = {
    host: 'A', verifyMode: 'strict', refFile: 'movie.mkv', refDuration: 7200, refHash: HASH_A,
    members: [m('A', 'mismatch', { isHost: true }), m('B', 'ok')], myName: 'A',
  }
  assert.equal(selfMismatched(hostSelf), true)
  assert.equal(isHost(hostSelf), true)
  assert.match(playBlockReason(hostSelf), /A（不一致）/)
  assert.match(playBlockReason(hostSelf), /或切换为「仅校验时长」/)

  // 非房主自己不一致：提示"请房主切换"
  const guestSelf = {
    host: 'A', verifyMode: 'strict', refFile: 'movie.mkv', refDuration: 7200, refHash: HASH_A,
    members: [m('A', 'ok', { isHost: true }), m('B', 'mismatch')], myName: 'B',
  }
  assert.equal(selfMismatched(guestSelf), true)
  assert.equal(isHost(guestSelf), false)
  assert.match(playBlockReason(guestSelf), /请房主切换为「仅校验时长」/)
})

test('仅凭 refDuration（旧房间无 refHash）也参与判定', () => {
  const state = {
    host: 'A', verifyMode: 'lenient', refFile: 'movie.mkv', refDuration: 7200, refHash: '',
    members: [m('A', 'ok', { isHost: true }), m('B', 'mismatch')], myName: 'A',
  }
  assert.equal(playBlocked(state), true)
  assert.equal(selfMismatched(state), false)
})

test('成员列表里没有自己（尚未上报/旧服务器）：selfMismatched 不误判', () => {
  const state = {
    host: 'A', verifyMode: 'strict', refFile: 'movie.mkv', refDuration: 7200, refHash: HASH_A,
    members: [m('A', 'ok', { isHost: true })], myName: 'Z',
  }
  assert.equal(selfMismatched(state), false)
})

test('严格模式：哈希不同（即使时长相同）→ 服务端判 mismatch，前端拦截', () => {
  // 模拟服务端 computeFileMatchLocked(strict, refHash=HASH_A, m.fileHash=HASH_B) === "mismatch"
  const state = {
    host: 'A', verifyMode: 'strict', refFile: 'movie.mkv', refDuration: 7200, refHash: HASH_A,
    members: [m('A', 'ok', { isHost: true, fileHash: HASH_A }), m('B', 'mismatch', { fileHash: HASH_B })],
    myName: 'A',
  }
  assert.equal(playBlocked(state), true)
  assert.ok(playBlockReason(state).includes('B'))
})
