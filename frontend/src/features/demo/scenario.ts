// 시연 시나리오 3~6단계(계획서 7절): 낙상 의심 → 수신 → 도착 → 초안 준비 → 이탈 접근.
// 개발용 API 만 부르므로 목과 실제 서버에서 같이 쓴다. 수신·초안 준비는 서버가 알아서 보낸다.
import { api } from '../../api/endpoints.ts'

export interface ScenarioStep {
  label: string
  /** 이 단계 뒤에 화면에서 볼 것 */
  expect: string
  run(): Promise<void>
}

export const SCENARIO: ScenarioStep[] = [
  {
    label: '낙상 의심 경보 · 김OO',
    expect: '305호 2번 침상. 잠시 뒤 수신 2대',
    run: () => api.devEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' }),
  },
  {
    label: '간호사 B 도착 · 김OO',
    expect: '도착 기록, 잠시 뒤 미처리에 경보 처리 초안',
    run: () => api.devProximity({ nurseId: 'nurse-b', emrPatientId: 'p-kim' }),
  },
  {
    label: '이탈 접근 경보 · 박OO',
    expect: '출입문 3m 안 접근. 도착 대기',
    run: () => api.devEvent({ kind: 'exit_approach', emrPatientId: 'p-park' }),
  },
]
