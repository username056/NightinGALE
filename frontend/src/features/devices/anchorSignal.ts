// 앵커 신호 판정. 화면 시각(now)과 최근 수신 기록으로 양호·약함·끊김을 정한다(순수 함수).
import type { AnchorSignal } from '../../realtime/reducer.ts'

/** 이만큼 아무것도 안 오면 끊김 */
export const LOST_AFTER_MS = 3000
/** 측거 빈도를 세는 구간 */
export const RATE_WINDOW_MS = 5000
/** 이 이상이면 양호(앵커 설정 약 9 Hz, 측거 시점이 겹치면 4.6 Hz) */
export const GOOD_HZ = 4
/** 성공률이 이보다 낮으면 약함 */
export const GOOD_OK_RATIO = 0.7

export type SignalLevel = 'good' | 'weak' | 'lost' | 'none'

export interface SignalSummary {
  level: SignalLevel
  /** 최근 RATE_WINDOW_MS 의 성공 측거 / 초 */
  hz: number
  /** 같은 구간 성공 / 전체. 받은 게 없으면 null */
  okRatio: number | null
  /** 마지막 수신 뒤 지난 시간(ms). 받은 적 없으면 null */
  ageMs: number | null
  /** 마지막 성공 거리(m) */
  distanceM: number | null
}

/** 별칭(예: c33-02 → A)까지 합쳐 앵커 하나의 기록으로 만든다 */
export function mergeSignals(
  signals: Record<string, AnchorSignal>,
  ids: string[],
): AnchorSignal | undefined {
  const found = ids.map((id) => signals[id]).filter((s): s is AnchorSignal => !!s)
  if (found.length === 0) return undefined
  if (found.length === 1) return found[0]
  const latest = found.reduce((a, b) => (b.lastAt > a.lastAt ? b : a))
  return {
    lastAt: latest.lastAt,
    batches: found.flatMap((s) => s.batches),
    lastDistanceCm: latest.lastDistanceCm,
  }
}

/**
 * seenAt: 이 기록의 lastAt 이 마지막으로 바뀐 것을 화면이 본 시각(화면 시계). 서버 시각(lastAt)과
 * 화면 시계는 몇 초 어긋날 수 있어서, 끊김은 화면 시계끼리(now − seenAt), 빈도는 서버 시각끼리
 * (lastAt 까지 RATE_WINDOW_MS) 잰다. seenAt 을 모르면 lastAt 을 쓴다
 */
export function summarizeSignal(
  signal: AnchorSignal | undefined,
  now: number,
  seenAt?: number,
): SignalSummary {
  if (!signal) return { level: 'none', hz: 0, okRatio: null, ageMs: null, distanceM: null }
  const ageMs = Math.max(0, now - (seenAt ?? signal.lastAt))
  const end = ageMs > LOST_AFTER_MS ? signal.lastAt + ageMs : signal.lastAt
  const recent = signal.batches.filter(([t]) => end - t <= RATE_WINDOW_MS)
  const ok = recent.reduce((n, [, o]) => n + o, 0)
  const total = recent.reduce((n, [, , t]) => n + t, 0)
  const hz = ok / (RATE_WINDOW_MS / 1000)
  const okRatio = total ? ok / total : null
  const distanceM = signal.lastDistanceCm === null ? null : signal.lastDistanceCm / 100
  let level: SignalLevel
  if (ageMs > LOST_AFTER_MS) level = 'lost'
  else if (hz >= GOOD_HZ && (okRatio ?? 0) >= GOOD_OK_RATIO) level = 'good'
  else level = 'weak'
  return { level, hz, okRatio, ageMs, distanceM }
}
