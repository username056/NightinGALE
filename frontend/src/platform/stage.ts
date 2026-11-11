// 고정 크기 무대의 배율. 창 크기에 맞춰 비율을 지키며 늘이고 줄인다(1280×720 무대, 디자인 v2).
// 창 크기는 브라우저 기능이라 platform 에 둔다.
import { useSyncExternalStore } from 'react'

function subscribe(onChange: () => void) {
  window.addEventListener('resize', onChange)
  return () => window.removeEventListener('resize', onChange)
}

export function useStageScale(width: number, height: number): number {
  return useSyncExternalStore(
    subscribe,
    () => Math.min(window.innerWidth / width, window.innerHeight / height),
    () => 1,
  )
}
