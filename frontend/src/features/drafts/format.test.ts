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
