import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'
import type { EmrNursingRecord } from '../api/emr.ts'
import { MockEmr } from './emr.ts'
import { MockWard } from './ward.ts'

beforeEach(() => {
  vi.useFakeTimers()
  vi.setSystemTime(new Date('2026-10-28T12:40:00Z'))
})

afterEach(() => {
  vi.useRealTimers()
})

function setup() {
  const ward = new MockWard()
  return { ward, emr: new MockEmr(ward) }
}

function records(emr: MockEmr, id: string): EmrNursingRecord[] {
  const result = emr.nursingRecords(id)
  if (!Array.isArray(result)) throw new Error('오류가 왔다')
  return result
}

/** 목 초안을 고쳐 확정하고 EMR 전송(400ms 두 번)을 끝낸다. 확정 요청은 핸들러가 watchDraft 로 알린다 */
function sendSeedDraft(ward: MockWard, emr: MockEmr, result: 'ok' | 'fail' = 'ok') {
  ward.emrSend = result
  ward.updateDraftFields('dr-visit-kim-1', {
    version: 0,
    fields: [
      { fieldKey: 'focus', value: '체위변경' },
      { fieldKey: 'action', value: '우측위로 체위변경함.' },
    ],
  })
  ward.confirmDraft('dr-visit-kim-1', { version: 1 }, 'nurse-b')
  emr.watchDraft('dr-visit-kim-1')
  vi.advanceTimersByTime(800)
}

describe('목 EMR 간호기록', () => {
  test('시드는 병동에서 쓴 지난 기록(출처 EMR)이고 간호 일시 최신순, 번호는 시각 순이다', () => {
    const { emr } = setup()
    const kim = records(emr, 'p-kim')
    expect(kim.map((r) => r.recordedAt)).toEqual([
      '2026-10-27T09:40:00.000Z',
      '2026-10-26T10:40:00.000Z',
    ])
    expect(kim.map((r) => r.recordId)).toEqual(['EMR-REC-1004', 'EMR-REC-1001'])
    expect(kim[0]).toMatchObject({
      templateType: 'ROUNDING',
      templateName: '라운딩',
      authorStaffId: 'nurse-a',
      authorName: '간호사 A',
      source: 'EMR',
    })
    expect(kim[0].fields.map((f) => [f.fieldKey, f.label])).toEqual([
      ['focus', 'Focus'],
      ['data', 'D (Data)'],
      ['action', 'A (Action)'],
      ['response', 'R (Response)'],
    ])
    // 목 전용 값은 응답에 싣지 않는다
    expect(kim[0]).not.toHaveProperty('emrPatientId')
    expect(records(emr, 'p-park')[1]).toMatchObject({
      templateType: 'FALL_FOLLOWUP',
      templateName: '낙상 후속 기록',
    })
  })

  test('명단에 없는 환자는 404 PATIENT_NOT_FOUND, EMR 이 응답하지 않으면 503 EMR_UNAVAILABLE', () => {
    const { emr } = setup()
    expect(emr.nursingRecords('p-nobody')).toMatchObject({
      status: 404,
      code: 'PATIENT_NOT_FOUND',
    })
    emr.emrDown = true
    expect(emr.nursingRecords('p-kim')).toMatchObject({ status: 503, code: 'EMR_UNAVAILABLE' })
  })

  test('확정한 초안이 EMR 에 저장되면 우리가 보낸 기록(출처 NIGHTINGALE)으로 맨 위에 보인다', () => {
    const { ward, emr } = setup()
    sendSeedDraft(ward, emr)

    const [sent, ...rest] = records(emr, 'p-kim')
    expect(sent).toEqual({
      recordId: 'EMR-REC-1006',
      templateType: 'ROUNDING',
      templateName: '라운딩',
      // 목은 초안 응답에 구술 시각이 없어 확정 시각을 쓴다
      recordedAt: '2026-10-28T12:40:00.000Z',
      authorStaffId: 'nurse-b',
      authorName: '간호사 B',
      source: 'NIGHTINGALE',
      fields: [
        { fieldKey: 'focus', label: 'Focus', value: '체위변경' },
        { fieldKey: 'data', label: 'D (Data)', value: null },
        { fieldKey: 'action', label: 'A (Action)', value: '우측위로 체위변경함.' },
        { fieldKey: 'response', label: 'R (Response)', value: null },
      ],
    })
    expect(rest).toHaveLength(2)
    // 다시 불러도 한 번만 더해진다
    expect(records(emr, 'p-kim')).toHaveLength(3)
  })

  test('EMR 전송에 실패한 초안은 기록이 되지 않는다', () => {
    const { ward, emr } = setup()
    sendSeedDraft(ward, emr, 'fail')
    expect(ward.draft('dr-visit-kim-1')?.status).toBe('SEND_FAILED')
    expect(records(emr, 'p-kim')).toHaveLength(2)
  })

  test('목 리셋(서버 재시작)이면 EMR 도 시드로 돌아간다', () => {
    const { ward, emr } = setup()
    sendSeedDraft(ward, emr)
    expect(records(emr, 'p-kim')).toHaveLength(3)

    ward.reset()
    expect(records(emr, 'p-kim')).toHaveLength(2)
  })
})

describe('목 환자 한 명(API-07)', () => {
  test('명단 값에 EMR 정보(생년월일·성별·진단·입원일)와 태그·감시 상태를 붙인다', () => {
    const { emr } = setup()
    expect(emr.patientDetail('p-park')).toMatchObject({
      emrPatientId: 'p-park',
      name: '박정숙',
      birthDate: '1944-11-02',
      sex: 'M',
      roomName: '305호',
      bedNo: 1,
      fallHighRisk: true,
      diagnosis: '뇌경색 후유증',
      admittedAt: '2026-08-20',
      status: 'ADMITTED',
      tagId: 'patient-tag-01',
      emrStale: false,
      emrFetchedAt: '2026-10-28T12:40:00.000Z',
    })
  })

  test('명단에 없는 환자는 404, EMR 이 응답하지 않으면 마지막 명단으로 답하고 emrStale', () => {
    const { ward, emr } = setup()
    expect(emr.patientDetail('p-nobody')).toMatchObject({ status: 404, code: 'PATIENT_NOT_FOUND' })
    emr.emrDown = true
    expect(emr.patientDetail('p-kim')).toMatchObject({ emrPatientId: 'p-kim', emrStale: true })
    emr.emrDown = false
    ward.emrStale = true
    expect(emr.patientDetail('p-kim')).toMatchObject({ emrStale: true })
  })
})
