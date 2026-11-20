import { request } from './client.ts'
import type {
  AlertConfirmResult,
  AlertPage,
  AuthNurse,
  ConfirmResult,
  DevDeviceRequest,
  DevEventRequest,
  DevMonitoringRequest,
  DevPatternRequest,
  DevPatientRequest,
  DevProximityRequest,
  Draft,
  DraftConfirm,
  DraftConfirmResult,
  DraftCopyResult,
  DraftFieldsUpdate,
  DraftUpdateResult,
  IsoTime,
  LoginRequest,
  LoginResponse,
  Patient,
  PendingList,
  WardSnapshot,
} from './types.ts'

const seg = encodeURIComponent

// 백엔드 컨트롤러와 같은 경로·메서드. dev* 만 목 전용이다.
export const api = {
  login: (body: LoginRequest) =>
    request<LoginResponse>('/api/auth/login', { method: 'POST', body }),

  /** 토큰의 간호사(API-02). 토큰이 틀리면 401 COMMON_UNAUTHORIZED */
  me: (signal?: AbortSignal) => request<AuthNurse>('/api/auth/me', { signal }),

  /** 경보 이력(로그인 간호사 병동, 최신순). 열림·확인·종료를 모두 담는다. emrPatientId 를 주면 그 환자 경보만 */
  alerts: (size = 50, signal?: AbortSignal, emrPatientId?: string) =>
    request<AlertPage>(
      `/api/alerts?page=0&size=${size}` +
        (emrPatientId ? `&emrPatientId=${encodeURIComponent(emrPatientId)}` : ''),
      { signal },
    ),

  snapshot: (wardId: string, signal?: AbortSignal) =>
    request<WardSnapshot>(`/api/wards/${seg(wardId)}/snapshot`, { signal }),

  /** patient.changed 를 받으면 다시 부른다(API-06) */
  patients: (wardId: string, signal?: AbortSignal) =>
    request<Patient[]>(`/api/wards/${seg(wardId)}/patients`, { signal }),

  pending: (wardId: string, signal?: AbortSignal) =>
    request<PendingList>(`/api/wards/${seg(wardId)}/pending`, { signal }),

  draft: (draftId: string, signal?: AbortSignal) =>
    request<Draft>(`/api/drafts/${seg(draftId)}`, { signal }),

  /** 간호사 작성본 임시 저장. 409 CHARTING_DRAFT_VERSION_CONFLICT 면 최신본을 다시 부른다 */
  updateDraftFields: (draftId: string, body: DraftFieldsUpdate) =>
    request<DraftUpdateResult>(`/api/drafts/${seg(draftId)}/fields`, { method: 'PATCH', body }),

  /** 확정자는 토큰에서 정한다. 낙상 후속 기록은 현장 확인(앱)이 끝난 경보가 있어야 한다 */
  confirmDraft: (draftId: string, body: DraftConfirm) =>
    request<DraftConfirmResult>(`/api/drafts/${seg(draftId)}/confirm`, { method: 'POST', body }),

  /** SEND_FAILED 초안을 직접 붙여 넣었다고 알린다. 다시 불러도 같다 */
  markCopied: (draftId: string) =>
    request<DraftCopyResult>(`/api/drafts/${seg(draftId)}/copied`, { method: 'POST' }),

  /** SEND_UNKNOWN 초안을 EMR 에 다시 보낸다(202). 결과는 초안 status 로 본다 */
  /** 확정 전 초안을 지운다. 연결 경보는 바꾸지 않는다 */
  discardDraft: (draftId: string, version: number) =>
    request<{ draftId: string; discardedAt: IsoTime }>(`/api/drafts/${seg(draftId)}/discard`, {
      method: 'POST',
      body: { version },
    }),

  /**
   * 경보 현장 확인(ALM-04). NOT_FALL 은 경보를 바로 닫고, 서버가 같은 트랜잭션에서 그 경보의 후속 초안을 폐기한다.
   * 같은 결과로 다시 보내면 200, 다른 결과로 이미 확인됐으면 409 ALERT_NOT_OPEN
   */
  /** 낙상·낙상 의심은 FALL·NOT_FALL, 이탈 접근 등은 CHECKED 만 받는다 */
  confirmAlert: (alertId: string, result: ConfirmResult | 'CHECKED') =>
    request<AlertConfirmResult>(`/api/alerts/${seg(alertId)}/confirm`, {
      method: 'POST',
      body: { result },
    }),

  resendDraft: (draftId: string) =>
    request<unknown>(`/api/drafts/${seg(draftId)}/resend`, { method: 'POST' }),

  /** 202. 초안은 나중에 charting.draft.ready 로 따로 온다 */
  resolveDictation: (dictationId: string, emrPatientId: string) =>
    request<void>(`/api/dictations/${seg(dictationId)}/resolve`, {
      method: 'POST',
      body: { emrPatientId },
    }),

  // ---- 목 전용 시연 API. 실제 서버에는 없다(백엔드 /api/internal/dev/* 는 서비스 키 전용) ----

  devEvent: (body: DevEventRequest) => request<void>('/api/dev/events', { method: 'POST', body }),

  devProximity: (body: DevProximityRequest) =>
    request<void>('/api/dev/proximity', { method: 'POST', body }),

  devMonitoring: (body: DevMonitoringRequest) =>
    request<void>('/api/dev/monitoring', { method: 'POST', body }),

  devPatient: (body: DevPatientRequest) =>
    request<void>('/api/dev/patient', { method: 'POST', body }),

  devPattern: (body: DevPatternRequest) =>
    request<void>('/api/dev/patterns', { method: 'POST', body }),

  devDevice: (body: DevDeviceRequest) => request<void>('/api/dev/device', { method: 'POST', body }),

  /** 시연 시나리오 리셋. 서버는 시드로 돌아가고 실시간 연결을 끊는다(재연결 후 스냅샷부터) */
  devReset: () => request<void>('/api/dev/reset', { method: 'POST' }),
}
