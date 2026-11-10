// 아무도 도착하지 않은 경보는 오래될수록 강하게 보인다. 우선순위가 높을수록 빨리 올린다.
import type { SafetyEvent } from '../../api/types.ts'
import { ageSeconds } from '../../lib/time.ts'
import { EVENT_PRIORITY, type AlertPriority } from './labels.ts'

/** 0: 평소, 1: 응답 지연, 2: 응답 없음 */
export type Escalation = 0 | 1 | 2

/** 단계가 오르는 경과 초 [1단계, 2단계] */
export const ESCALATION_SECONDS: Record<AlertPriority, [number, number]> = {
  high: [30, 90],
  medium: [60, 180],
  low: [180, 600],
}

export function escalationOf(
  event: Pick<SafetyEvent, 'kind' | 'occurredAt' | 'arrivedBy'> & {
    status?: SafetyEvent['status']
  },
  nowMs: number,
): Escalation {
  // 도착했거나 현장 확인까지 끝났으면 더 기다리는 것이 아니다
  if (event.arrivedBy || (event.status && event.status !== 'open')) return 0
  const s = ageSeconds(event.occurredAt, nowMs)
  const [first, second] = ESCALATION_SECONDS[EVENT_PRIORITY[event.kind]]
  return s >= second ? 2 : s >= first ? 1 : 0
}

/** "45초", "2분 05초" */
export function formatWaiting(occurredAt: string, nowMs: number): string {
  const s = ageSeconds(occurredAt, nowMs)
  if (s < 60) return `${s}초`
  return `${Math.floor(s / 60)}분 ${String(s % 60).padStart(2, '0')}초`
}
