// 환자 카드에 보일 이상행동 판정(BHV-03). 판정은 서버가 하고 문구(summary)도 서버가 만든다.
import type { PatternFinding, PatternItem } from '../../api/types.ts'
import { seoulDate } from '../../lib/time.ts'
import { patternKey, type WardState } from '../../realtime/reducer.ts'

/** 카드에 보이는 항목 순서 */
const ITEMS: PatternItem[] = ['gait_speed', 'activity_range']

/** 환자의 판정을 항목 순으로. 회복은 받은 날(서울)만 보인다(서버 스냅샷 규칙과 같다) */
export function patternsOf(ward: WardState, emrPatientId: string, nowMs: number): PatternFinding[] {
  const today = seoulDate(new Date(nowMs).toISOString())
  return ITEMS.flatMap((item) => {
    const entry = ward.patterns[patternKey({ emrPatientId, item })]
    if (!entry) return []
    if (entry.finding.level === 'recovered' && entry.receivedOn !== today) return []
    return [entry.finding]
  })
}
