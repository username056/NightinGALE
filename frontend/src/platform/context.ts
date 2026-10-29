import { createContext, useContext, useSyncExternalStore } from 'react'
import type { Platform } from './types.ts'

export const PlatformContext = createContext<Platform | null>(null)

export function usePlatform(): Platform {
  const platform = useContext(PlatformContext)
  if (!platform) throw new Error('PlatformProvider 안에서만 쓸 수 있습니다')
  return platform
}

/** 소리 허용 상태를 구독한다. "근무 시작" 버튼과 상단 바 표시에 쓴다 */
export function useSoundUnlocked(): boolean {
  const { sound } = usePlatform()
  return useSyncExternalStore(sound.subscribe, sound.isUnlocked)
}

export function useFullscreenActive(): boolean {
  const { fullscreen } = usePlatform()
  return useSyncExternalStore(fullscreen.subscribe, fullscreen.isActive)
}
