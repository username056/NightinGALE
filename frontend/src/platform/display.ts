// 화면 표시 설정. 낮·야간 화면을 <html data-mode> 로 바꾼다. 자동이면 서울 22~07시가 야간이다.
// 멀리 보기(<html data-density="far">)는 스테이션에서 2~3m 떨어져 볼 때 이름·경보·경과 시간만 크게 키운다.
// 야간 색은 index.css 의 :root[data-mode='night'] 에 있다. 고른 값은 이 브라우저에 남긴다.
import { create } from 'zustand'
import { isNightTime } from '../lib/time.ts'

export const MODE_SETTINGS = ['auto', 'day', 'night'] as const
export type ModeSetting = (typeof MODE_SETTINGS)[number]
export type Mode = 'day' | 'night'

export const DENSITIES = ['normal', 'far'] as const
export type Density = (typeof DENSITIES)[number]

const MODE_KEY = 'nightingale.mode'
const DENSITY_KEY = 'nightingale.density'

function load<T extends string>(key: string, allowed: readonly T[], fallback: T): T {
  try {
    const saved = window.localStorage.getItem(key)
    return allowed.find((v) => v === saved) ?? fallback
  } catch {
    return fallback
  }
}

function save(key: string, value: string) {
  try {
    window.localStorage.setItem(key, value)
  } catch {
    // 저장 못 해도 지금 화면에는 적용된다
  }
}

interface DisplayState {
  mode: ModeSetting
  density: Density
  setMode(mode: ModeSetting): void
  setDensity(density: Density): void
}

export const useDisplay = create<DisplayState>((set) => ({
  mode: load(MODE_KEY, MODE_SETTINGS, 'auto'),
  density: load(DENSITY_KEY, DENSITIES, 'normal'),
  setMode: (mode) => {
    save(MODE_KEY, mode)
    set({ mode })
  },
  setDensity: (density) => {
    save(DENSITY_KEY, density)
    set({ density })
  },
}))

export function resolveMode(mode: ModeSetting, nowMs: number): Mode {
  if (mode !== 'auto') return mode
  return isNightTime(nowMs) ? 'night' : 'day'
}

/** main.tsx 에서 한 번 부른다. 설정이 바뀔 때와 1분마다(자동이면 시각이 넘어갈 때) <html> 을 맞춘다 */
export function startDisplay() {
  const apply = () => {
    const { mode, density } = useDisplay.getState()
    document.documentElement.dataset.mode = resolveMode(mode, Date.now())
    document.documentElement.dataset.density = density
  }
  apply()
  useDisplay.subscribe(apply)
  window.setInterval(apply, 60_000)
}
