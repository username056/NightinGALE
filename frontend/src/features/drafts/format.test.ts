import { expect, test } from 'vitest'
import { mockDraft, setFieldValues } from '../../mocks/drafts.ts'
import { changedFields, initialValues, missingFields } from './format.ts'

const draft = () =>
  mockDraft({
    draftId: 'dr-1',
    staffId: 'nurse-a',
    patientId: 'p-kim',
    templateType: 'ROUNDING',
    createdAt: '2026-10-28T12:40:00Z',
    utterances: [],
    ai: { focus: '체위변경', data: '305호 2번 침상.', action: null, response: null },
  })

test('간호사 작성본이 비어 있으면 AI 참고본으로 채워 보인다', () => {
  const d = draft()
  expect(initialValues(d)).toEqual({
    focus: '체위변경',
    data: '305호 2번 침상.',
    action: '',
    response: '',
  })
  setFieldValues(d, [{ fieldKey: 'focus', value: '피부 손상 위험' }])
  expect(initialValues(d).focus).toBe('피부 손상 위험')
})

test('낙상 후속 기록은 간호사 Focus 가 비어 있으면 AI 값과 상관없이 낙상으로 미리 채운다', () => {
  const d = mockDraft({
    draftId: 'dr-fall',
    staffId: 'nurse-a',
    patientId: 'p-kim',
    templateType: 'FALL_FOLLOWUP',
    alertId: 'ev-1',
    createdAt: '2026-10-28T12:40:00Z',
    utterances: [],
    ai: { focus: '두통', data: '외상 없음.', action: null, response: null },
  })
  expect(initialValues(d)).toEqual({ focus: '낙상', data: '외상 없음.', action: '', response: '' })
  // 저장 전이라 바뀐 칸으로 잡혀 "저장하고 확정"에 같이 들어간다
  expect(changedFields(d, initialValues(d)).map((f) => f.fieldKey)).toContain('focus')
  // 간호사가 고친 값은 그대로
  setFieldValues(d, [{ fieldKey: 'focus', value: '낙상 후 경과관찰' }])
  expect(initialValues(d).focus).toBe('낙상 후 경과관찰')
})

test('저장할 칸은 서버 작성본과 다른 칸이다', () => {
  const d = draft()
  // 처음에는 AI 값을 채워 보이므로 값이 있는 칸이 모두 바뀐 것이다
  expect(changedFields(d, initialValues(d)).map((f) => f.fieldKey)).toEqual(['focus', 'data'])
})

test('비어 있는 필수 칸(Focus)을 찾는다', () => {
  const d = draft()
  const values = initialValues(d)
  expect(missingFields(d.fields, values)).toEqual([])
  expect(missingFields(d.fields, { ...values, focus: '  ' }).map((f) => f.fieldKey)).toEqual([
    'focus',
  ])
})
