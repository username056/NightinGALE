import { beforeEach, expect, test, vi } from 'vitest'
import { api } from '../../api/endpoints.ts'
import type { PendingItem } from '../../api/types.ts'
import { clearAllPending } from './clearAll.ts'

vi.mock('../../api/endpoints.ts', () => ({
  api: {
    pending: vi.fn(),
    confirmAlert: vi.fn(),
    draft: vi.fn(),
    discardDraft: vi.fn(),
    markCopied: vi.fn(),
  },
}))

const items: PendingItem[] = [
  {
    kind: 'unconfirmed_event',
    id: 'e1',
    eventId: 'a-fall',
    eventKind: 'fall_suspected',
    emrPatientId: 'P-0002',
    draftId: null,
    occurredAt: '2026-11-20T00:00:00Z',
  },
  {
    kind: 'unconfirmed_event',
    id: 'e2',
    eventId: 'a-exit',
    eventKind: 'exit_approach',
    emrPatientId: 'P-0002',
    draftId: null,
    occurredAt: '2026-11-20T00:00:00Z',
  },
  {
    kind: 'draft_review',
    id: 'd1',
    draftId: 'dr-1',
    emrPatientId: 'P-0002',
    staffId: 'N-001',
    createdAt: '2026-11-20T00:00:00Z',
  },
  {
    kind: 'uncopied_record',
    id: 'u1',
    draftId: 'dr-2',
    emrPatientId: 'P-0002',
    staffId: 'N-001',
    confirmedAt: '2026-11-20T00:00:00Z',
  },
  {
    kind: 'binding_needed',
    id: 'b1',
    dictationId: 'dc-1',
    text: '…',
    nurseName: 'N-001',
    candidates: [],
    createdAt: '2026-11-20T00:00:00Z',
  },
]

beforeEach(() => {
  vi.mocked(api.pending).mockResolvedValue({ items })
  vi.mocked(api.draft).mockResolvedValue({ version: 3 } as never)
})

test('미처리를 종류별로 정리한다: 낙상 경보는 오경보, 그 밖 경보는 확인함, 초안은 폐기, 복사 필요는 복사 완료. 환자 미정은 남긴다', async () => {
  const r = await clearAllPending('ward-3')
  expect(api.confirmAlert).toHaveBeenCalledWith('a-fall', 'NOT_FALL')
  expect(api.confirmAlert).toHaveBeenCalledWith('a-exit', 'CHECKED')
  expect(api.discardDraft).toHaveBeenCalledWith('dr-1', 3)
  expect(api.markCopied).toHaveBeenCalledWith('dr-2')
  expect(r).toEqual({ done: 4, failed: 0, skipped: 1 })
})

test('한 건이 실패해도 나머지는 계속 정리한다', async () => {
  vi.mocked(api.discardDraft).mockRejectedValueOnce(new Error('409'))
  const r = await clearAllPending('ward-3')
  expect(r).toEqual({ done: 3, failed: 1, skipped: 1 })
})
