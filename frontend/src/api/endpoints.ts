import { request } from './client.ts'
import type {
  AuthNurse,
  DevDeviceRequest,
  DevEventRequest,
  DevMonitoringRequest,
  DevPatientRequest,
  DevProximityRequest,
  Draft,
  DraftConfirm,
  DraftUpdate,
  LoginRequest,
  LoginResponse,
  Patient,
  PendingList,
  WardSnapshot,
} from './types.ts'

const seg = encodeURIComponent

// 계획서 6절 표와 같은 순서.
export const api = {
  login: (body: LoginRequest) =>
    request<LoginResponse>('/api/auth/login', { method: 'POST', body }),

  /** 토큰의 간호사(API-02). 토큰이 틀리면 401 COMMON_UNAUTHORIZED */
  me: (signal?: AbortSignal) => request<AuthNurse>('/api/auth/me', { signal }),

  snapshot: (wardId: string, signal?: AbortSignal) =>
    request<WardSnapshot>(`/api/wards/${seg(wardId)}/snapshot`, { signal }),

  /** patient.changed 를 받으면 다시 부른다. 계획서 6절 표에 아직 없는 목 가정 */
  patients: (wardId: string, signal?: AbortSignal) =>
    request<Patient[]>(`/api/wards/${seg(wardId)}/patients`, { signal }),

  pending: (wardId: string, signal?: AbortSignal) =>
    request<PendingList>(`/api/wards/${seg(wardId)}/pending`, { signal }),

  draft: (draftId: string, signal?: AbortSignal) =>
    request<Draft>(`/api/drafts/${seg(draftId)}`, { signal }),

  updateDraft: (draftId: string, body: DraftUpdate) =>
    request<Draft>(`/api/drafts/${seg(draftId)}`, { method: 'PUT', body }),

  confirmDraft: (draftId: string, body: DraftConfirm) =>
    request<Draft>(`/api/drafts/${seg(draftId)}/confirm`, { method: 'POST', body }),

  markCopied: (draftId: string) =>
    request<Draft>(`/api/drafts/${seg(draftId)}/copied`, { method: 'POST' }),

  /** 202. 초안은 나중에 charting.draft.ready 로 따로 온다 */
  resolveDictation: (dictationId: string, emrPatientId: string) =>
    request<void>(`/api/dictations/${seg(dictationId)}/resolve`, {
      method: 'POST',
      body: { emrPatientId },
    }),

  devEvent: (body: DevEventRequest) => request<void>('/api/dev/events', { method: 'POST', body }),

  devProximity: (body: DevProximityRequest) =>
    request<void>('/api/dev/proximity', { method: 'POST', body }),

  devMonitoring: (body: DevMonitoringRequest) =>
    request<void>('/api/dev/monitoring', { method: 'POST', body }),

  devPatient: (body: DevPatientRequest) =>
    request<void>('/api/dev/patient', { method: 'POST', body }),

  devDevice: (body: DevDeviceRequest) => request<void>('/api/dev/device', { method: 'POST', body }),

  /** 시연 시나리오 리셋. 서버는 시드로 돌아가고 실시간 연결을 끊는다(재연결 후 스냅샷부터) */
  devReset: () => request<void>('/api/dev/reset', { method: 'POST' }),
}
