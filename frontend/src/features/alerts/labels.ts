import type { SafetyEventKind } from '../../api/types.ts'

export const EVENT_KIND_LABEL: Record<SafetyEventKind, string> = {
  fall: '낙상',
  fall_suspected: '낙상 의심',
  exit_approach: '이탈 접근',
  pattern_change: '패턴 변화',
}
