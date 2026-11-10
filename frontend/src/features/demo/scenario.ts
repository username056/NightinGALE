// 시연 시나리오 3~6단계(계획서 7절): 낙상 의심 → 수신 → 도착 → 초안 준비 → 이탈 접근.
// 목 전용 시연 API(/api/dev/*)만 부른다. 수신·현장 확인·초안 준비는 목이 알아서 보낸다.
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
    expect: '305호 2번 침상. 도착 대기',
    run: () => api.devEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' }),
  },
  {
    label: '간호사 B 도착 · 김OO',
    expect: '도착 기록, 잠시 뒤 현장 확인(앱)과 미처리에 낙상 후속 기록 초안',
    run: () => api.devProximity({ nurseId: 'nurse-b', emrPatientId: 'p-kim' }),
  },
  {
    label: '이탈 접근 경보 · 박OO',
    expect: '출입문 3m 안 접근. 도착 대기',
    run: () => api.devEvent({ kind: 'exit_approach', emrPatientId: 'p-park' }),
  },
]
