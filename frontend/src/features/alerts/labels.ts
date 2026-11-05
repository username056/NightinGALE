import type { SafetyEventKind } from '../../api/types.ts'

export const EVENT_KIND_LABEL: Record<SafetyEventKind, string> = {
  fall: '낙상',
  fall_suspected: '낙상 의심',
  exit_approach: '이탈 접근',
  pattern_change: '패턴 변화',
}

/** IEC 60601-1-8 경보 우선순위. 높음은 빨강·빠른 깜빡임, 중간은 노랑·느린 깜빡임, 낮음은 청록·켜짐 */
export type AlertPriority = 'high' | 'medium' | 'low'

export const EVENT_PRIORITY: Record<SafetyEventKind, AlertPriority> = {
  fall: 'high',
  fall_suspected: 'high',
  exit_approach: 'medium',
  pattern_change: 'low',
}

export const PRIORITY_LABEL: Record<AlertPriority, string> = {
  high: '높음',
  medium: '중간',
  low: '낮음',
}

const RANK: Record<AlertPriority, number> = { high: 0, medium: 1, low: 2 }

type Ordered = { kind: SafetyEventKind; occurredAt: string; arrivedBy: string | null }

/** 아직 아무도 도착하지 않은 경보가 먼저, 그 안에서 우선순위가 높은 것, 같으면 최근 것 */
export function byPriority(a: Ordered, b: Ordered): number {
  return (
    Number(!!a.arrivedBy) - Number(!!b.arrivedBy) ||
    RANK[EVENT_PRIORITY[a.kind]] - RANK[EVENT_PRIORITY[b.kind]] ||
    b.occurredAt.localeCompare(a.occurredAt)
  )
}
