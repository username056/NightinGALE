// 무대 크기와 배율. 기준(app/stageSize.ts, 1296×864)을 창에 맞춰 늘이고 줄이되, 창 비율이 다르면 무대를 그만큼 넓히거나 높여
// 빈 띠(레터박스) 없이 화면을 꽉 채운다. 카드는 무대 가장자리 기준으로 놓여 있어 넓어진 무대에 맞춰 퍼진다.
// 창 크기는 브라우저 기능이라 platform 에 둔다.
import { useSyncExternalStore } from 'react'

function subscribe(onChange: () => void) {
  window.addEventListener('resize', onChange)
  return () => window.removeEventListener('resize', onChange)
}

const viewport = () => `${window.innerWidth}x${window.innerHeight}`

export interface StageSize {
  scale: number
  width: number
  height: number
}

/** 기준 크기(width×height)를 비율을 지키며 창에 맞춘 배율과, 그 배율에서 창을 꽉 채우는 무대 크기 */
export function useStageSize(width: number, height: number): StageSize {
  const size = useSyncExternalStore(subscribe, viewport, () => `${width}x${height}`)
  const [w, h] = size.split('x').map(Number)
  const scale = Math.min(w / width, h / height)
  return { scale, width: Math.max(width, w / scale), height: Math.max(height, h / scale) }
}
