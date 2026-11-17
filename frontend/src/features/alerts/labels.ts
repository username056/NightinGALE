import type { Patient, SafetyEvent, SafetyEventKind, Zone } from '../../api/types.ts'

type EventState = Pick<SafetyEvent, 'status' | 'kind' | 'arrivedAt'>

const FALL_KINDS: SafetyEventKind[] = ['fall', 'fall_suspected']

/**
 * 현장 대응은 끝났고 후속 기록 확정만 남은 경보. 환자 카드에만 보이고, 대시보드에서 후속 기록을 확정하면 닫힌다.
 * - 앱이 현장 확인한 경보(confirmed. 앱의 "낙상 맞음")
 * - 앱이 확인하기 전(OPEN)이라도 간호사가 도착(arrivedAt)한 낙상 경보는 대응 중으로 본다
 */
export const awaitingFollowup = (event: EventState) =>
  event.status === 'confirmed' ||
  (event.status === 'open' && FALL_KINDS.includes(event.kind) && event.arrivedAt !== null)

/** 아직 누가 가서 봐야 하는 경보. 배너·경보음·지도 마커는 이것만 쓴다 */
export const needsResponse = (event: EventState) =>
  event.status === 'open' && !awaitingFollowup(event)

/** 경보 장소. 서버는 병실 이름과 침상 번호만 싣는다. 예) 305호 2번 침상 */
export function eventPlace(event: Pick<SafetyEvent, 'roomLabel' | 'bedNo'>): string {
  const bed = event.bedNo !== null ? `${event.bedNo}번 침상` : null
  return [event.roomLabel, bed].filter(Boolean).join(' ')
}

/**
 * 배너·OS 알림의 경보 장소.
 * - 낙상 계열: 넘어진 곳(서버가 싣는 zoneId 구역)이 먼저. 환자 배정 병실과 다르면 괄호로 같이 보인다.
 *   예) 화장실 (305호 1번 침상 환자). 같은 병실이면 305호 1번 침상
 * - 그 밖, 또는 넘어진 곳을 모르면: 서버 병실·침상 → 환자 명단 병실·침상 → 구역
 */
export function alertPlace(
  event: Pick<SafetyEvent, 'kind' | 'roomLabel' | 'bedNo' | 'zoneId'>,
  patient: Pick<Patient, 'roomLabel' | 'bedLabel'> | undefined,
  zones: readonly Pick<Zone, 'id' | 'label'>[],
): string {
  const zone = zones.find((z) => z.id === event.zoneId)?.label
  // 서버 경보는 병실·침상이 비어 오기도 한다(낙상 계열). 그때는 환자 명단의 병실·침상
  const assigned = eventPlace(event) || (patient ? `${patient.roomLabel} ${patient.bedLabel}` : '')
  if (FALL_KINDS.includes(event.kind) && zone) {
    const room = event.roomLabel ?? patient?.roomLabel
    if (!assigned || room === zone) return assigned || zone
    return `${zone} (${assigned} 환자)`
  }
  return assigned || zone || ''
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
