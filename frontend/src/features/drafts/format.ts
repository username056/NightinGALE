import type { Draft, FallCheckResult } from '../../api/types.ts'

/** LLM·대체 규칙이 모르는 칸에 넣는 표시. 남아 있으면 확정하지 못한다 */
export const UNSURE = '(확인 필요)'

export type DarKey = 'focus' | 'data' | 'action' | 'response'
export type DarFields = Pick<Draft, DarKey>

export const DAR_KEYS: DarKey[] = ['focus', 'data', 'action', 'response']

export const DAR_LABEL: Record<DarKey, string> = {
  focus: 'Focus',
  data: 'D (Data)',
  action: 'A (Action)',
  response: 'R (Response)',
}

export const FALL_CHECK_LABEL: Record<FallCheckResult, string> = {
  actual_fall: '실제 낙상',
  sat_down: '스스로 앉음',
  false_alarm: '오경보',
}

export function pickDar(draft: DarFields): DarFields {
  return { focus: draft.focus, data: draft.data, action: draft.action, response: draft.response }
}

export function unsureKeys(fields: DarFields): DarKey[] {
  return DAR_KEYS.filter((k) => fields[k].includes(UNSURE))
}

/** Mock EMR 간호기록 입력창에 붙여 넣을 글. 칸마다 한 줄로 둔다 */
export function toEmrText(fields: DarFields): string {
  return [
    `Focus: ${fields.focus.trim()}`,
    `D: ${fields.data.trim()}`,
    `A: ${fields.action.trim()}`,
    `R: ${fields.response.trim()}`,
  ].join('\n')
}
