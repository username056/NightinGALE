// 환자 EMR 화면(S15P31C101-760)이 부르는 서버 API 의 타입과 호출. 백엔드 DTO 와 같은 모양이다.
// 메인 화면 작업과 겹치지 않도록 types.ts·endpoints.ts 에 넣지 않고 이 파일에 따로 둔다.
import { request } from './client.ts'
import type { IsoTime, MonitoringReason, MonitoringStatus, PositionState } from './types.ts'

const seg = encodeURIComponent

// ---- 환자 한 명 (API-07, 백엔드 PatientDetailResponse) ----

export type EmrPatientStatus = 'ADMITTED' | 'DISCHARGED'

/** GET /api/patients/{emrPatientId}. EMR 정보 + 지금 단 태그·위치·감시 상태 */
export interface PatientDetail {
  emrPatientId: string
  name: string
  /** YYYY-MM-DD */
  birthDate: string | null
  /** F, M */
  sex: string | null
  roomName: string
  bedNo: number
  fallHighRisk: boolean
  diagnosis: string | null
  /** 입원일 YYYY-MM-DD */
  admittedAt: string | null
  status: EmrPatientStatus
  tagId: string | null
  /** 지금 단 태그의 마지막 위치. 태그가 없거나 받은 적이 없으면 null */
  position: {
    x: number | null
    y: number | null
    zoneId: string | null
    /** 도면 구역 이름(예: 305호) */
    zoneName: string | null
    state: PositionState
    measuredAt: IsoTime
    /** AUTO 또는 REPLAY */
    source: string
  } | null
  /** 첫 판단 전이면 null */
  monitoring: { status: MonitoringStatus; reason: MonitoringReason | null; since: IsoTime } | null
  /** EMR 이 응답하지 않아 마지막 명단으로 답했으면 true */
  emrStale: boolean
  /** 이 환자 정보를 EMR 에서 읽은 시각 */
  emrFetchedAt: IsoTime
}

// ---- EMR 간호기록 (백엔드 EmrNursingRecordResponse, S15P31C101-754) ----

export interface EmrNursingRecordField {
  /** focus, data, action, response. 우리 양식이 아니면 EMR 이 준 키 */
  fieldKey: string
  /** 양식의 표시 이름(Focus, D (Data) 등). 우리 양식에 없는 칸이면 fieldKey 그대로 */
  label: string
  value: string | null
}

/**
 * EMR 에 저장된 간호기록 한 건. 병동에서 EMR 에 직접 쓴 기록과 우리가 보낸 기록이 함께 온다.
 * 서버는 저장하지 않고 요청마다 EMR 에서 읽는다
 */
export interface EmrNursingRecord {
  /** EMR 기록 ID. 예) EMR-REC-1003 */
  recordId: string
  /** 우리 양식(ROUNDING, FALL_FOLLOWUP)이 아니면 EMR 이 준 이름 그대로 */
  templateType: string
  /** 양식 표시 이름(라운딩, 낙상 후속 기록). 우리 양식이 아니면 null */
  templateName: string | null
  /** 간호 일시. 우리가 보낸 기록은 구술 시각 */
  recordedAt: IsoTime
  /** 작성 간호사 EMR 직원 ID */
  authorStaffId: string
  /** 환자 병동 직원 명단에 없으면 null */
  authorName: string | null
  /** NIGHTINGALE 이면 우리가 보낸 기록, 그 밖(EMR 등)은 병동에서 EMR 에 직접 쓴 기록 */
  source: string
  /** EMR 이 준 순서(우리 양식은 Focus·D·A·R) */
  fields: EmrNursingRecordField[]
}

// ---- 호출 ----

export const emrApi = {
  /**
   * 환자 한 명(API-07): EMR 정보(생년월일·진단·입원일 등) + 태그·위치·감시 상태.
   * EMR 이 응답하지 않으면 마지막 명단으로 답하고 emrStale=true. 404 PATIENT_NOT_FOUND
   */
  patient: (emrPatientId: string, signal?: AbortSignal) =>
    request<PatientDetail>(`/api/patients/${seg(emrPatientId)}`, { signal }),

  /**
   * 환자의 EMR 간호기록, 간호 일시 최신순. 서버가 요청마다 EMR 에서 읽는다.
   * 404 PATIENT_NOT_FOUND(EMR 명단에 없는 환자), 503 EMR_UNAVAILABLE(EMR 이 응답하지 않음)
   */
  nursingRecords: (emrPatientId: string, signal?: AbortSignal) =>
    request<EmrNursingRecord[]>(`/api/patients/${seg(emrPatientId)}/nursing-records`, {
      signal,
    }),
}
