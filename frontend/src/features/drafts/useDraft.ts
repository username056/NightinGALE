import { useQuery } from '@tanstack/react-query'
import { api } from '../../api/endpoints.ts'
import type { DraftStatus } from '../../api/types.ts'

export const draftKey = (draftId: string) => ['draft', draftId] as const

/** 확정 뒤 EMR 자동 전송이 끝나기를 기다리는 상태. 이때는 결과가 나올 때까지 다시 부른다 */
const SENDING: DraftStatus[] = ['CONFIRMED', 'SENDING']
const SENDING_POLL_MS = 2000

export function useDraft(draftId: string) {
  return useQuery({
    queryKey: draftKey(draftId),
    queryFn: ({ signal }) => api.draft(draftId, signal),
    refetchInterval: (query) =>
      query.state.data && SENDING.includes(query.state.data.status) ? SENDING_POLL_MS : false,
  })
}
