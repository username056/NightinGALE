// 지도 휠 확대·축소(디자인 v2). 가리킨 점이 화면에서 제자리에 남도록 배율과 이동을 함께 바꾼다.
// 기본 크기(1) 이하로 줄이면 이동을 버려 지도가 가운데로 돌아온다.

export interface Zoom {
  /** 배율 */
  k: number
  /** 이동(viewBox 단위) */
  x: number
  y: number
}

export const NO_ZOOM: Zoom = { k: 1, x: 0, y: 0 }
export const ZOOM_MIN = 0.7
export const ZOOM_MAX = 3

/** 휠 한 칸(deltaY 100)에 약 10%. 트랙패드처럼 잘게 오는 값도 부드럽게 쌓인다 */
export function wheelFactor(deltaY: number): number {
  return Math.exp(-deltaY * 0.001)
}

/** 점 p(viewBox 좌표)를 중심으로 factor 만큼 확대한다. 기본 크기 이하면 center(화면 가운데)를 중심으로 줄인다 */
export function zoomAt(
  z: Zoom,
  p: { x: number; y: number },
  factor: number,
  center: { x: number; y: number } = { x: 0, y: 0 },
): Zoom {
  const k = Math.min(ZOOM_MAX, Math.max(ZOOM_MIN, z.k * factor))
  if (k <= 1) return { k, x: center.x * (1 - k), y: center.y * (1 - k) }
  const r = k / z.k
  return { k, x: p.x - (p.x - z.x) * r, y: p.y - (p.y - z.y) * r }
}
