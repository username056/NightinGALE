// 목 EMR 조회: 환자 한 명(API-07)·환자 EMR 간호기록. 환자 EMR 화면(S15P31C101-760)용이다.
// 메인 화면 작업과 겹치지 않도록 MockWard·seed 는 고치지 않고, MockWard 의 공개 메서드(patients·snapshot·draft·connect)만 읽는다.
// 실제로는 서버가 Mock EMR 에서 읽는다.
import { http, HttpResponse } from 'msw'
import type { EmrNursingRecord, PatientDetail } from '../api/emr.ts'
import {
  nextRecordNo,
  nursingRecordsOf,
  seedNursingRecords,
  sentNursingRecord,
  type MockNursingRecord,
} from './nursingRecords.ts'
import { patientDetailOf, seedEmrInfo, type MockEmrInfo } from './patientDetails.ts'
import type { MockWard } from './ward.ts'

/** 목 리셋(POST /api/dev/reset)이 연결을 닫을 때 쓰는 코드(서버 재시작). ward.ts 와 같다 */
const SERVICE_RESTART_CLOSE_CODE = 1012

type EmrError = { status: number; code: string; detail: string }

const PATIENT_NOT_FOUND: EmrError = {
  status: 404,
  code: 'PATIENT_NOT_FOUND',
  detail: '환자를 찾을 수 없습니다.',
}
const EMR_UNAVAILABLE: EmrError = {
  status: 503,
  code: 'EMR_UNAVAILABLE',
  detail: 'EMR 이 응답하지 않아 처리할 수 없습니다.',
}

const isEmrError = (value: unknown): value is EmrError =>
  typeof value === 'object' && value !== null && 'code' in value && 'status' in value

export class MockEmr {
  /** 시험용. EMR 이 응답하지 않으면 간호기록은 503, 환자 한 명은 서버처럼 마지막 명단으로 답하고 emrStale */
  emrDown = false
  private records: MockNursingRecord[] = []
  private info: Record<string, MockEmrInfo> = {}
  /** 확정·다시 보내기 요청을 받은 초안. EMR 저장(SENT)이 끝났는지는 읽을 때 본다 */
  private readonly watched = new Set<string>()
  /** 이미 기록으로 만든 초안 */
  private readonly recorded = new Set<string>()
  private readonly ward: MockWard
  private readonly now: () => number

  /** now 를 주지 않으면 MockWard 의 시계(스냅샷 emrFetchedAt)를 쓴다 */
  constructor(ward: MockWard, now?: () => number) {
    this.ward = ward
    this.now = now ?? (() => Date.parse(ward.snapshot().emrFetchedAt ?? new Date().toISOString()))
    this.seed()
    this.followReset()
  }

  /** 확정(POST /api/drafts/{id}/confirm)·다시 보내기 요청을 받은 초안을 기억한다 */
  watchDraft(draftId: string) {
    this.watched.add(draftId)
  }

  /** 환자 한 명(API-07). 명단에 없는 환자는 404 */
  patientDetail(emrPatientId: string): PatientDetail | EmrError {
    const snapshot = this.ward.snapshot()
    const patient = snapshot.patients.find((p) => p.emrPatientId === emrPatientId)
    if (!patient) return PATIENT_NOT_FOUND
    const position = snapshot.positions.find(
      (p) => p.targetKind === 'patient_tag' && p.targetId === patient.tagId,
    )
    return patientDetailOf({
      patient,
      info: structuredClone(this.info[emrPatientId]),
      position,
      zoneName: snapshot.layout?.zones.find((z) => z.id === position?.zoneId)?.label ?? null,
      monitoring: snapshot.monitoring.find((m) => m.emrPatientId === emrPatientId),
      emrStale: snapshot.emrStale || this.emrDown,
      fetchedAt: snapshot.emrFetchedAt ?? new Date(this.now()).toISOString(),
    })
  }

  /** 환자 EMR 간호기록, 간호 일시 최신순. 명단에 없는 환자는 404, EMR 이 응답하지 않으면 503 */
  nursingRecords(emrPatientId: string): EmrNursingRecord[] | EmrError {
    if (this.emrDown) return EMR_UNAVAILABLE
    if (!this.ward.patients().some((p) => p.emrPatientId === emrPatientId)) return PATIENT_NOT_FOUND
    this.recordSentDrafts()
    return nursingRecordsOf(this.records, emrPatientId)
  }

  /** EMR 전송에 성공(SENT)한 초안을 우리가 보낸 기록(출처 NIGHTINGALE)으로 더한다 */
  private recordSentDrafts() {
    const nurses = this.ward.snapshot().nurses
    for (const draftId of this.watched) {
      if (this.recorded.has(draftId)) continue
      const draft = this.ward.draft(draftId)
      if (draft?.status !== 'SENT') continue
      const author = nurses.find((n) => n.id === (draft.confirmedBy ?? draft.staffId))
      this.records.push(sentNursingRecord(draft, nextRecordNo(this.records), author?.name ?? null))
      this.recorded.add(draftId)
    }
  }

  private seed() {
    this.records = seedNursingRecords(this.now())
    this.info = seedEmrInfo()
    this.watched.clear()
    this.recorded.clear()
  }

  /** 목 리셋은 서버 재시작처럼 연결을 닫는다. 그때 EMR 도 시드로 되돌리고 다시 듣는다 */
  private followReset() {
    this.ward.connect(
      () => {},
      (code) => {
        if (code === SERVICE_RESTART_CLOSE_CODE) this.seed()
        this.followReset()
      },
    )
  }
}

function reply(result: object) {
  if (!isEmrError(result)) return HttpResponse.json(result)
  const title = result.status === 404 ? 'Not Found' : 'Service Unavailable'
  return HttpResponse.json(
    { type: 'about:blank', title, status: result.status, detail: result.detail, code: result.code },
    { status: result.status, headers: { 'Content-Type': 'application/problem+json' } },
  )
}

/**
 * 목 EMR 핸들러. handlers.ts 의 로그인 확인 뒤, 초안 확정 핸들러 앞에 둔다.
 * 확정·다시 보내기는 초안만 기억하고 응답하지 않아(undefined) 원래 핸들러로 넘어간다
 */
export function createEmrHandlers(emr: MockEmr) {
  return [
    http.post('*/api/drafts/:id/confirm', ({ params }) => {
      emr.watchDraft(String(params.id))
      return undefined
    }),
    http.post('*/api/drafts/:id/resend', ({ params }) => {
      emr.watchDraft(String(params.id))
      return undefined
    }),
    http.get('*/api/patients/:id', ({ params }) => reply(emr.patientDetail(String(params.id)))),
    http.get('*/api/patients/:id/nursing-records', ({ params }) =>
      reply(emr.nursingRecords(String(params.id))),
    ),
  ]
}
