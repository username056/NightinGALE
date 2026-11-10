import type { MonitoringReason, PatternLevel } from '../../api/types.ts'

export const MONITORING_REASON_LABEL: Record<MonitoringReason, string> = {
  position_unknown: '위치 알 수 없음',
  tag_unlinked: '태그 미연결',
  insufficient_data: '데이터 부족',
}

export const PATTERN_LEVEL_LABEL: Record<PatternLevel, string> = {
  watch: '주의',
  change: '변화',
  recovered: '회복',
}
