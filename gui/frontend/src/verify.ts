/**
 * verify.ts —— Issue #18 片源一致性（Quick Hash 校验 / 房主 / 校验模式）的纯逻辑。
 * 与 server/main.go 的 refReadyForPlay / computeFileMatchLocked 以及 gui/app.go 的
 * playBlockReasonLocked / isSelfMismatchedLocked 同口径，前端只依赖这些判定函数渲染 UI。
 *
 * 这里不 import React，便于 node --test 直接跑（tests/verify.test.mjs）。
 */

export type FileMatch = 'ok' | 'mismatch' | 'pending'
export type VerifyMode = 'strict' | 'lenient'

export interface MemberInfo {
  name: string
  state?: string
  file?: string
  duration?: number
  online?: boolean
  size?: number
  fileHash?: string
  fileMatch?: string
  isHost?: boolean
}

export interface VerifyState {
  host: string
  verifyMode: VerifyMode
  refFile: string
  refDuration: number
  refHash: string
  members: MemberInfo[]
  myName: string
}

/** 成员 fileMatch 归一：未知/缺失一律按 pending（与 Go 侧 memberMatch 一致）。 */
export function memberMatch(m: MemberInfo): FileMatch {
  return m.fileMatch === 'ok' || m.fileMatch === 'mismatch' ? m.fileMatch : 'pending'
}

/** 当前是否房主：优先 isHost 标记，缺省按昵称匹配（与 Go 侧 isHostMember 一致）。 */
export function isHostMember(m: MemberInfo, host: string): boolean {
  return Boolean(m.isHost) || (host !== '' && m.name === host)
}

/** 房间是否已建立可校验的参考片源（与服务端 refReadyForPlay 一致：有哈希或有正时长）。 */
export function roomHasRef(refHash: string, refDuration: number): boolean {
  return refHash !== '' || refDuration > 0
}

/** 当前用户是否房主。 */
export function isHost(state: VerifyState): boolean {
  return state.host !== '' && state.host === state.myName
}

/** 所有在线成员中 fileMatch != ok 的人（房间无参考片源时为空 = 不拦截旧行为）。 */
export function badMembers(state: VerifyState): MemberInfo[] {
  if (!roomHasRef(state.refHash, state.refDuration)) return []
  return state.members.filter((m) => memberMatch(m) !== 'ok')
}

/** 房间级播放拦截：有参考片源且任一在线成员 fileMatch != ok。 */
export function playBlocked(state: VerifyState): boolean {
  return badMembers(state).length > 0
}

/** 自己那一行的 fileMatch 不是 ok（房间有参考片源且成员列表里有自己）。 */
export function selfMismatched(state: VerifyState): boolean {
  if (!roomHasRef(state.refHash, state.refDuration) || state.myName === '') return false
  const self = state.members.find((m) => m.name === state.myName)
  if (!self) return false
  return memberMatch(self) !== 'ok'
}

export function verifyModeLabel(mode: VerifyMode): string {
  return mode === 'lenient' ? '仅校验时长' : '严格校验（哈希）'
}

/**
 * 拦截原因（中文，点名不一致/待校验成员与校验模式）。
 * 返回空串 = 允许播放。与 gui/app.go playBlockReasonLocked 文案对齐。
 */
export function playBlockReason(state: VerifyState): string {
  const bad = badMembers(state)
  if (bad.length === 0) return ''
  const summary = bad
    .map((m) => `${m.name}（${memberMatch(m) === 'mismatch' ? '不一致' : '待校验'}）`)
    .join('、')
  const mode = verifyModeLabel(state.verifyMode)
  const hostHint = isHost(state)
    ? '请重新选择与房间一致的视频，或切换为「仅校验时长」'
    : '请重新选择与房间一致的视频，或请房主切换为「仅校验时长」'
  return `片源校验未通过，无法播放（当前模式：${mode}）；以下成员片源不一致或尚未上报：${summary}。${hostHint}`
}
