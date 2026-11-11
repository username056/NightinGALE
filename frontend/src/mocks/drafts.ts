// 목 초안을 백엔드 DraftReviewResponse 모양으로 만든다. 양식(Focus·D·A·R)은 백엔드 TemplateCatalog 와 같다.
import type { Draft, DraftField, DraftStatus, TemplateType } from '../api/types.ts'

/** 목이 들고 있는 초안. 미처리 항목 시각(createdAt)만 더 있다 */
export type MockDraft = Draft & { createdAt: string }

export type DarValues = Record<'focus' | 'data' | 'action' | 'response', string | null>

const TEMPLATE: { key: keyof DarValues; label: string; required: boolean }[] = [
  { key: 'focus', label: 'Focus', required: true },
  { key: 'data', label: 'D (Data)', required: false },
  { key: 'action', label: 'A (Action)', required: false },
  { key: 'response', label: 'R (Response)', required: false },
]

const PREFIX: Record<string, string> = { focus: 'Focus', data: 'D', action: 'A', response: 'R' }

function fieldsOf(values: Partial<DarValues>, source: DraftField['source']): DraftField[] {
  return TEMPLATE.map(({ key, label, required }) => {
    const value = values[key] ?? null
    return {
      fieldKey: key,
      label,
      value,
      required,
      source: value === null ? null : source,
      evidence: [],
    }
  })
}

export interface MockDraftInput {
  draftId: string
  staffId: string
  patientId: string
  templateType: TemplateType
  /** 낙상 후속 기록이면 연결 경보 */
  alertId?: string | null
  createdAt: string
  /** [화자, 말] */
  utterances: [speaker: string, text: string][]
  /** AI 참고본. 간호사 작성본은 처음에 비어 있다(서버와 같음) */
  ai: DarValues
}

export function mockDraft(input: MockDraftInput): MockDraft {
  return {
    draftId: input.draftId,
    captureId: `cap-${input.draftId}`,
    staffId: input.staffId,
    version: 0,
    status: 'DRAFT',
    templateType: input.templateType,
    alertId: input.alertId ?? null,
    confirmedAt: null,
    confirmedBy: null,
    copiedAt: null,
    copiedBy: null,
    patientMatch: {
      status: 'MATCHED',
      method: 'TAG_PROXIMITY',
      patientId: input.patientId,
      reason: null,
      candidates: [],
    },
    audio: null,
    utterances: input.utterances.map(([speaker, text], i) => ({
      utteranceId: `${input.draftId}-u${i + 1}`,
      sequence: i + 1,
      speakerLabel: `SPEAKER_${i + 1}`,
      speaker,
      startMs: i * 4000,
      endMs: i * 4000 + 3500,
      text,
      confidence: 0.93,
    })),
    fields: fieldsOf({}, null),
    warnings: [],
    copyText: null,
    generationState: 'READY',
    aiFields: fieldsOf(input.ai, 'LLM'),
    generationRevision: 1,
    createdAt: input.createdAt,
  }
}

/** 간호사 작성본 값을 바꾼다. 서버처럼 고친 칸은 출처가 NURSE_EDIT 가 된다 */
export function setFieldValues(draft: Draft, values: { fieldKey: string; value: string | null }[]) {
  for (const { fieldKey, value } of values) {
    const field = draft.fields.find((f) => f.fieldKey === fieldKey)
    if (!field) continue
    field.value = value
    field.source = value === null ? null : 'NURSE_EDIT'
  }
}

/** 서버 DraftCopyTextFormatter 와 같은 규칙. SEND_FAILED·COPIED 만 글이 있고, 빈 칸은 뺀다 */
export function copyTextOf(status: DraftStatus, fields: DraftField[]): string | null {
  if (status !== 'SEND_FAILED' && status !== 'COPIED') return null
  return fields
    .filter((f) => f.value !== null && f.value.trim() !== '')
    .map((f) => `${PREFIX[f.fieldKey] ?? f.fieldKey}: ${f.value}`)
    .join('\n')
}

/** 응답으로 내보낼 때는 목 전용 값을 뺀다 */
export function publicDraft(draft: MockDraft): Draft {
  const copy: Partial<MockDraft> = structuredClone(draft)
  delete copy.createdAt
  return copy as Draft
}
