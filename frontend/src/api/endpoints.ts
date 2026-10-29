import { request } from './client.ts'
import type {
  DevEventRequest,
  DevProximityRequest,
  Draft,
  DraftConfirm,
  DraftUpdate,
  LoginRequest,
  LoginResponse,
  PendingList,
  WardSnapshot,
} from './types.ts'

const seg = encodeURIComponent

// 계획서 6절 표와 같은 순서.
export const api = {
  login: (body: LoginRequest) =>
    request<LoginResponse>('/api/auth/login', { method: 'POST', body }),

  snapshot: (wardId: string, signal?: AbortSignal) =>
    request<WardSnapshot>(`/api/wards/${seg(wardId)}/snapshot`, { signal }),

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
}
