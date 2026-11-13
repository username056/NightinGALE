import { useQuery } from '@tanstack/react-query'
import { emrApi } from '../../api/emr.ts'
import { isNotFound } from './emrErrors.ts'

export const nursingRecordsKey = (emrPatientId: string) => ['nursingRecords', emrPatientId] as const

/**
 * 열려 있는 동안 다시 부르는 간격. Mock EMR 환자 화면과 같이 5초다.
 * 대시보드에서 확정한 초안이 EMR 에 저장되면 화면을 다시 열지 않아도 보이게 하려는 것이다
 */
export const NURSING_RECORDS_POLL_MS = 5000

/** 환자 EMR 간호기록, 간호 일시 최신순. 서버가 요청마다 EMR 에서 읽는다 */
export function useNursingRecords(emrPatientId: string) {
  return useQuery({
    queryKey: nursingRecordsKey(emrPatientId),
    queryFn: ({ signal }) => emrApi.nursingRecords(emrPatientId, signal),
    refetchInterval: (query) => (isNotFound(query.state.error) ? false : NURSING_RECORDS_POLL_MS),
    retry: (failureCount, error) => !isNotFound(error) && failureCount < 1,
  })
}
