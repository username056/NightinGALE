import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { api } from '../../api/endpoints.ts'
import type { ConnectionStatus } from '../../realtime/index.ts'

export const pendingKey = (wardId: string) => ['pending', wardId] as const

/**
 * 미처리 목록은 REST 로 받는다. WebSocket 의 charting.*·pending.changed·경보 봉투가 오면
 * 리듀서가 pendingRevision 을 올리고, 여기서 다시 조회한다. 재연결 뒤 live 가 되어도 다시 조회한다.
 */
export function usePending(wardId: string, revision: number, status: ConnectionStatus) {
  const queryClient = useQueryClient()

  useEffect(() => {
    if (status === 'live') void queryClient.invalidateQueries({ queryKey: pendingKey(wardId) })
  }, [queryClient, wardId, revision, status])

  return useQuery({
    queryKey: pendingKey(wardId),
    queryFn: ({ signal }) => api.pending(wardId, signal),
  })
}
