/**
 * voice-devices.ts —— 语音设备枚举与热插拔（T07 / P0-B7 / US-9）。
 *
 * 约定（§3.5）：
 *   - 列表首项恒为 { deviceId: '', label: '系统默认' }；
 *   - 未授权前 label 可能为空，此时用「麦克风 2」「扬声器 1」这类序号占位，不弹窗补救；
 *   - 扬声器下拉的可见性由 `sinkIdSupported()` 决定（Q2：不支持就**不渲染**，不是置灰）；
 *   - 选中设备消失时 `pickFallback` 返回 ''（= 系统默认），调用方负责"清字段 + 持久化 + 一次性提示"。
 *
 * ⚠️ issue #5 的根因就写在这里：WebView2（Chromium）在**未授予媒体权限**时，
 * `enumerateDevices()` 返回的每一项 `deviceId` 都是空串、`label` 也是空串 ——
 * 而本文件的过滤规则要求 deviceId 非空，于是列表只剩首项「系统默认」，
 * 用户看到的就是"只显示默认设备，选不到真实设备"。
 * 解决办法不是放宽过滤（空 deviceId 没法用于切换），而是**先要一次权限再列**：
 * 调用方拿 `needsDevicePermission()` 判断，必要时用 `requestMicPermission()`
 * （getUserMedia 音频）把权限拿到手，再调一次 `listDevices()`。
 */

export interface VoiceDevice {
  deviceId: string
  label: string
}

export interface VoiceDeviceLists {
  mics: VoiceDevice[]
  speakers: VoiceDevice[]
}

/** 系统默认项的 deviceId 约定：空串（与 config.json 的 "" 语义一致）。 */
export const DEFAULT_DEVICE_ID = ''

/** 当前环境是否支持切换输出设备（Q2：不支持就不渲染扬声器下拉）。 */
export function sinkIdSupported(): boolean {
  return typeof HTMLMediaElement !== 'undefined' && 'setSinkId' in HTMLMediaElement.prototype
}

function numberedFallback(base: string, index: number): string {
  // 0 是「系统默认」，真实设备从 1 开始编号
  return `${base} ${index + 1}`
}

/**
 * 列设备。永远返回「系统默认」+ 实际设备，调用方不需要再拼首项。
 * 权限未授予时 label 为空串，这里补一个序号占位（浏览器行为，不弹窗补救）。
 */
export async function listDevices(): Promise<VoiceDeviceLists> {
  const fallback: VoiceDeviceLists = {
    mics: [{ deviceId: DEFAULT_DEVICE_ID, label: '系统默认' }],
    speakers: [{ deviceId: DEFAULT_DEVICE_ID, label: '系统默认' }],
  }
  const md: MediaDevices | undefined = typeof navigator !== 'undefined' ? navigator.mediaDevices : undefined
  if (!md?.enumerateDevices) {
    return fallback
  }
  try {
    const all = await md.enumerateDevices()
    const mics: VoiceDevice[] = [{ deviceId: DEFAULT_DEVICE_ID, label: '系统默认' }]
    const speakers: VoiceDevice[] = [{ deviceId: DEFAULT_DEVICE_ID, label: '系统默认' }]
    all.forEach((d) => {
      if (!d.deviceId || d.deviceId === 'default') {
        // "default"/"communications" 这类聚合项由「系统默认」代表，不重复列出
        return
      }
      if (d.kind === 'audioinput') {
        mics.push({
          deviceId: d.deviceId,
          label: d.label || numberedFallback('麦克风', mics.length),
        })
      } else if (d.kind === 'audiooutput') {
        speakers.push({
          deviceId: d.deviceId,
          label: d.label || numberedFallback('扬声器', speakers.length),
        })
      }
    })
    return { mics, speakers }
  } catch {
    return fallback
  }
}

/** 监听设备热插拔；返回注销函数。 */
export function onDeviceChange(cb: () => void): () => void {
  if (typeof navigator === 'undefined' || !navigator.mediaDevices?.addEventListener) {
    return () => undefined
  }
  const handler = () => cb()
  navigator.mediaDevices.addEventListener('devicechange', handler)
  return () => navigator.mediaDevices.removeEventListener('devicechange', handler)
}

/**
 * 选中项消失时回退：还在列表里就保持，不在就回 ''（系统默认）。
 * emptyAsDefault=true 时把 '' 也当成合法选择（系统默认永远存在）。
 */
export function pickFallback(selected: string, list: VoiceDevice[]): string {
  if (selected === DEFAULT_DEVICE_ID) return DEFAULT_DEVICE_ID
  return list.some((d) => d.deviceId === selected) ? selected : DEFAULT_DEVICE_ID
}

/** 列表里是否已经有真实设备（除「系统默认」之外还有别的条目）。 */
export function hasRealDevices(lists: VoiceDeviceLists): boolean {
  return lists.mics.length > 1 || lists.speakers.length > 1
}

/**
 * 是否需要先要一次媒体权限才能列到真实设备（issue #5）。
 * 一个真实设备都没有，通常不是"这台电脑没麦克风"，而是还没授权。
 */
export function needsDevicePermission(lists: VoiceDeviceLists): boolean {
  return !hasRealDevices(lists)
}

/** 一次"已选设备是否还在"的校验结论。 */
export interface FallbackPlan {
  /** 这次枚举结果能不能用来判定"设备被拔掉了"（false 表示本轮跳过，不动已保存的选择） */
  apply: boolean
  /** 应该采用的 deviceId（apply=false 时原样返回 selected） */
  next: string
}

/**
 * 规划"已选设备消失 → 回退系统默认"这一次校验（issue #5 / QA P2-1）。
 *
 * 为什么不能直接 pickFallback：WebView2 启动时还没授权，`enumerateDevices()` 只会给出
 * 「系统默认」这一项（真实设备的 deviceId/label 全是空串，已被过滤掉）。
 * 这不是"设备被拔掉了"，可 pickFallback 会把它当成"选中项不在列表里"→ 返回 ''，
 * 调用方接着就把 '' 落盘，把用户上次选的设备**清成了默认**；等授权后真正枚举到设备时，
 * 已经没有"上次选择"可以沿用了。
 *
 * 所以：一个真实设备都没枚举到时一律 `apply=false`（只更新展示，不覆盖、不落盘）；
 * 等拿到权限真正枚举到设备后，再按 pickFallback 的规则校验并持久化一次。
 */
export function planFallback(
  selected: string,
  list: VoiceDevice[],
  lists: VoiceDeviceLists,
): FallbackPlan {
  if (needsDevicePermission(lists)) {
    return { apply: false, next: selected }
  }
  return { apply: true, next: pickFallback(selected, list) }
}
