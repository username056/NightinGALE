import { useQuery } from '@tanstack/react-query'
import { emrApi } from '../../api/emr.ts'
import { isNotFound } from './emrErrors.ts'

export const patientDetailKey = (emrPatientId: string) => ['patientDetail', emrPatientId] as const

/** 환자 한 명(API-07). 열 때 한 번 부른다(EMR 정보는 자주 바뀌지 않는다) */
export function usePatientDetail(emrPatientId: string) {
  return useQuery({
    queryKey: patientDetailKey(emrPatientId),
    queryFn: ({ signal }) => emrApi.patient(emrPatientId, signal),
    retry: (failureCount, error) => !isNotFound(error) && failureCount < 1,
  })
}
