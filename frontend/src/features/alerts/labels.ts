import type { SafetyEvent, SafetyEventKind } from '../../api/types.ts'

/**
 * 아직 누가 가서 봐야 하는 경보(현장 확인 전, open). 배너·경보음·지도 마커는 이것만 쓴다.
 * 앱이 현장 확인한(confirmed) 경보는 후속 기록 확정만 남아 환자 카드에만 보인다
 */
export const needsResponse = (event: Pick<SafetyEvent, 'status'>) => event.status === 'open'

/** 경보 장소. 서버는 병실 이름과 침상 번호만 싣는다. 예) 305호 2번 침상 */
export function eventPlace(event: Pick<SafetyEvent, 'roomLabel' | 'bedNo'>): string {
  const bed = event.bedNo !== null ? `${event.bedNo}번 침상` : null
  return [event.roomLabel, bed].filter(Boolean).join(' ')
}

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
