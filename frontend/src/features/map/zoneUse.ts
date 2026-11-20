// 바닥 색을 정할 공간 쓰임(웹 표시 전용). 서버 구역 종류(kind)는 병실·복도·출입구·화장실 넷뿐이라,
// 병실(room)로 오는 간호사실·휴게실 같은 곳은 이름으로 나눈다. 판정에는 쓰지 않는다.
import type { Zone } from '../../api/types.ts'

export type ZoneUse = 'ward' | 'staff' | 'restricted' | 'lounge' | 'corridor' | 'toilet' | 'exit'

export function zoneUse(zone: Pick<Zone, 'kind' | 'label'>): ZoneUse {
  if (zone.kind !== 'room') return zone.kind
  if (/관계자|출입 ?금지/.test(zone.label)) return 'restricted'
  if (/간호사실|스테이션|처치|준비실|상담/.test(zone.label)) return 'staff'
  if (/휴게|라운지|식당|거실/.test(zone.label)) return 'lounge'
  return 'ward'
}
