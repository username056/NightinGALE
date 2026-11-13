// 건물 화면의 하늘. 서울 시각으로 새벽 · 낮 · 노을 · 밤을 고른다(병동 화면의 주간·야간 설정과는 따로, 실제 시간을 따른다).
// 시험용으로 ?sky=dawn|day|dusk|night 를 붙이면 그 하늘로 고정한다
import { seoulHour } from '../../lib/time.ts'

export type SkyPhase = 'dawn' | 'day' | 'dusk' | 'night'

export const SKY_PHASES: SkyPhase[] = ['dawn', 'day', 'dusk', 'night']

/** 새벽 5~7시, 낮 7~17시, 노을 17~19시, 그 밖은 밤 */
export function skyPhase(nowMs: number): SkyPhase {
  const h = seoulHour(nowMs)
  if (h >= 5 && h < 7) return 'dawn'
  if (h >= 7 && h < 17) return 'day'
  if (h >= 17 && h < 19) return 'dusk'
  return 'night'
}

export function parseSkyPhase(value: string | null): SkyPhase | null {
  return SKY_PHASES.find((p) => p === value) ?? null
}

export const SKY_LABEL: Record<SkyPhase, string> = {
  dawn: '새벽',
  day: '낮',
  dusk: '노을',
  night: '밤',
}
