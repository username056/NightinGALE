import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { api } from '../../api/endpoints.ts'
import type { Patient } from '../../api/types.ts'
import type { ConnectionStatus, WardState } from '../../realtime/index.ts'

export const patientsKey = (wardId: string) => ['patients', wardId] as const

/**
 * 환자 명단. 처음에는 스냅샷 것을 쓰고, patient.changed 로 리듀서가 patientsRevision 을 올리면
 * REST 로 다시 조회한 것을 쓴다. 재연결하면 스냅샷이 새 명단을 주고 patientsRevision 은 0 으로 돌아간다.
 */
export function usePatients(ward: WardState, status: ConnectionStatus): Patient[] {
  const queryClient = useQueryClient()
  const { wardId, patientsRevision } = ward
  const changed = patientsRevision > 0

  useEffect(() => {
    if (changed && status === 'live') {
      void queryClient.invalidateQueries({ queryKey: patientsKey(wardId) })
    }
  }, [queryClient, wardId, patientsRevision, changed, status])

  const query = useQuery({
    queryKey: patientsKey(wardId),
    queryFn: ({ signal }) => api.patients(wardId, signal),
    enabled: changed,
  })
  return changed && query.data ? query.data : ward.patients
}
