import type { PositionState } from '../../api/types.ts'

export const POSITION_STATE_LABEL: Record<PositionState, string> = {
  valid: '측정',
  degraded: '부정확',
  stale: '오래됨',
  unknown: '위치 미상',
}
