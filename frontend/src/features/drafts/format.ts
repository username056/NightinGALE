import type { Draft, DraftField, DraftStatus, Nurse, TemplateType } from '../../api/types.ts'

/** 칸 이름 → 값. 칸 순서와 이름은 서버 양식(draft.fields)을 따른다 */
export type FieldValues = Record<string, string>

export const STATUS_LABEL: Record<DraftStatus, string> = {
  DRAFT: '검토 중',
  CONFIRMED: '확정 · EMR 전송 대기',
  SENDING: '확정 · EMR 로 보내는 중',
  SENT: 'EMR 저장됨',
  SEND_FAILED: 'EMR 전송 실패 · 복사 필요',
  SEND_UNKNOWN: 'EMR 저장 여부 모름',
  COPIED: '복사함',
}

export const TEMPLATE_LABEL: Record<TemplateType, string> = {
  ROUNDING: '라운딩 기록',
  FALL_FOLLOWUP: '낙상 후속 기록',
}

export const SPEAKER_LABEL: Record<string, string> = {
  NURSE: '간호사',
  PATIENT: '환자',
  OTHER: '다른 사람',
}

/** 사번 → 이름. 병동 간호사 명단에 없으면 사번 그대로 */
export function nurseName(nurses: Nurse[], staffId: string | null): string | null {
  if (!staffId) return null
  return nurses.find((n) => n.id === staffId)?.name ?? staffId
}

/**
 * 편집창에 처음 넣을 값. 간호사 작성본이 비어 있으면 양식 값(낙상 후속 Focus), 그다음 AI 참고본을 쓴다
 * (앱 Models.mergeFields 와 같음). 서버 작성본은 처음에 모두 null 이다
 */
export function initialValues(draft: Draft): FieldValues {
  const ai = new Map(draft.aiFields.map((f) => [f.fieldKey, f.value]))
  return Object.fromEntries(
    draft.fields.map((f) => [
      f.fieldKey,
      f.value ?? presetOf(draft.templateType, f.fieldKey) ?? ai.get(f.fieldKey) ?? '',
    ]),
  )
}

/** 낙상 후속 기록의 Focus. 서버 TemplateCatalog.FALL_FOCUS 와 같다 */
export const FALL_FOCUS = '낙상'

/** 양식이 정해 주는 값. 낙상 후속 기록은 대화 내용과 상관없이 Focus 를 "낙상"으로 미리 채운다(간호사가 고칠 수 있음) */
function presetOf(templateType: TemplateType, fieldKey: string): string | undefined {
  return templateType === 'FALL_FOLLOWUP' && fieldKey === 'focus' ? FALL_FOCUS : undefined
}

/** 서버 작성본과 다른 칸. 저장할 때 이것만 보낸다 */
export function changedFields(draft: Draft, values: FieldValues): DraftField[] {
  return draft.fields.filter((f) => (values[f.fieldKey] ?? '') !== (f.value ?? ''))
}

/** 서버 양식의 필수 칸(Focus) 중 빈 칸. 서버도 같은 검사로 확정을 막는다 */
export function missingFields(fields: DraftField[], values: FieldValues): DraftField[] {
  return fields.filter((f) => f.required && !(values[f.fieldKey] ?? '').trim())
}
