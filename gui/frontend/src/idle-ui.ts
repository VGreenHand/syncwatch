/**
 * idle-ui.ts —— 播放期「鼠标 / 控制条自动隐藏」的判定（issue #4）。
 *
 * 为什么单独抽成纯函数：
 *   - 原来只有全屏态会隐藏控制条（App.tsx 里那个 `if (!full) return`），
 *     窗口态播放时鼠标一直赖在画面上；判定规则一多（暂停、拖进度、开抽屉、悬停控件）
 *     散在 effect 里很难看出到底哪几条在挡着，也不好验证；
 *   - 这里只回答「现在能不能自动隐藏」，什么时候计时、隐藏什么由调用方决定。
 */

export type IdlePage = 'home' | 'create' | 'join' | 'player'

export interface IdleContext {
  /** 当前页面：只有播放页才谈得上隐藏 */
  page: IdlePage
  /** 是否全屏 */
  full: boolean
  /** 是否暂停 */
  paused: boolean
  /** 是否有抽屉/面板打开（成员、设置、日志） */
  panelOpen: boolean
  /** 是否正在拖动进度条 */
  scrubbing: boolean
  /** 是否有阻断式弹窗（确认离房、进错房提示） */
  modalOpen: boolean
  /** 鼠标是否停在控制条/顶栏上 */
  hoveringUi: boolean
}

/** 鼠标静止多久后隐藏（毫秒）。全屏与窗口态用同一个值，避免两套手感。 */
export const IDLE_HIDE_MS = 2500

/**
 * 现在能不能自动隐藏鼠标与控制条。
 *
 * 规则：
 *   - 非播放页一律不隐藏（首页/表单页要一直在看控件）；
 *   - 用户正在操作（开抽屉、拖进度条、弹窗、鼠标停在控制条上）时不隐藏；
 *   - 全屏：暂停也隐藏（原有行为，保持 v1.0 的观感）；
 *   - 窗口态：只在真正播放时隐藏 —— 暂停还藏鼠标会让人觉得界面卡死。
 */
export function canAutoHide(c: IdleContext): boolean {
  if (c.page !== 'player') return false
  if (c.panelOpen || c.scrubbing || c.modalOpen || c.hoveringUi) return false
  if (c.full) return true
  return !c.paused
}

/** 隐藏时是否连鼠标指针一起藏（窗口态与全屏都藏，指针与控件同进同退才不别扭）。 */
export function shouldHideCursor(c: IdleContext): boolean {
  return canAutoHide(c)
}

/** 隐藏时是否连控制条/顶栏一起淡出（与鼠标同一套判定，避免出现"指针没了控件还在"）。 */
export function shouldHideControls(c: IdleContext): boolean {
  return canAutoHide(c)
}
