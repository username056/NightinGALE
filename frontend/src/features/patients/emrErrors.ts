import { ApiError } from '../../api/client.ts'

/** EMR 명단에 없는 환자(404). 다시 불러도 같다 */
export const isNotFound = (error: unknown) => error instanceof ApiError && error.status === 404

/** EMR 을 거치는 조회(환자 정보·간호기록)의 오류 문구. what 은 "간호기록", "환자 정보" */
export function emrErrorText(error: Error, what: string): string {
  if (isNotFound(error)) return 'EMR 환자 명단에 없는 환자입니다.'
  if (error instanceof ApiError && error.code === 'EMR_UNAVAILABLE') {
    return `EMR 이 응답하지 않아 ${what}을 불러오지 못했습니다. 잠시 뒤 다시 불러옵니다.`
  }
  return `${what}을 불러오지 못했습니다. ${error.message}`
}
