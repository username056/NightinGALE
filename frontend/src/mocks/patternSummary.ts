// 목 서버가 카드 문구를 만든다(백엔드 pattern/service/PatternSummary 와 같은 규칙). 화면은 summary 를 그대로 쓴다.
import type { PatternItem, PatternLevel } from '../api/types.ts'

const LABEL: Record<PatternItem, string> = {
  gait_speed: '보행 속도',
  activity_range: '활동 반경',
}

/**
 * watch·change: "보행 속도 0.92 → 0.71 m/s, 3일째" (평소 값이 없으면 "보행 속도 0.71 m/s, 1일째")
 * recovered: "보행 속도 회복"
 * m/s 는 소수 둘째 자리, 그 밖은 두 값 중 큰 쪽이 10 미만이면 첫째 자리, 10 이상이면 정수
 */
export function patternSummary(f: {
  item: PatternItem
  level: PatternLevel
  baseline: number | null
  current: number
  unit: string
  days: number
}): string {
  const label = LABEL[f.item]
  if (f.level === 'recovered') return `${label} 회복`
  const largest = Math.max(Math.abs(f.current), Math.abs(f.baseline ?? 0))
  const digits = f.unit === 'm/s' ? 2 : largest < 10 ? 1 : 0
  const n = (v: number) => v.toFixed(digits)
  const values = f.baseline === null ? n(f.current) : `${n(f.baseline)} → ${n(f.current)}`
  return `${label} ${values} ${f.unit}, ${f.days}일째`
}
