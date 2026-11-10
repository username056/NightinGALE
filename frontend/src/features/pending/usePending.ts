import { useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { api } from '../../api/endpoints.ts'
import type { ConnectionStatus } from '../../realtime/index.ts'

export const pendingKey = (wardId: string) => ['pending', wardId] as const

/**
 * 서버는 pending.changed 를 초안 폐기 때만 보낸다. 확정 뒤 EMR 전송 실패(SEND_FAILED)처럼 알림 없이 바뀌는 것은
 * 이 간격으로 다시 불러 잡는다
 */
export const PENDING_POLL_MS = 15_000

/** 화면에서 초안을 확정·복사·다시 보내기 한 직후 미처리를 바로 다시 부른다(병동 무관) */
export function refreshPending(queryClient: QueryClient) {
  return queryClient.invalidateQueries({ queryKey: ['pending'] })
}

/**
 * 미처리 목록은 REST 로 받는다. WebSocket 의 charting.*·pending.changed·경보 봉투가 오면
 * 리듀서가 pendingRevision 을 올리고, 여기서 다시 조회한다. 재연결 뒤 live 가 되어도 다시 조회한다.
 * 연결돼 있는 동안은 PENDING_POLL_MS 마다도 다시 부른다
 */
export function usePending(wardId: string, revision: number, status: ConnectionStatus) {
  const queryClient = useQueryClient()

  useEffect(() => {
    if (status === 'live') void queryClient.invalidateQueries({ queryKey: pendingKey(wardId) })
  }, [queryClient, wardId, revision, status])

  return useQuery({
    queryKey: pendingKey(wardId),
    queryFn: ({ signal }) => api.pending(wardId, signal),
    refetchInterval: status === 'live' ? PENDING_POLL_MS : false,
  })
}
