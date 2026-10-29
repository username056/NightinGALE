// 병동 좌표(m)를 SVG 좌표로 바꾸는 순수 함수. SVG viewBox 단위도 m 로 둔다.
// y 축 방향은 UWB 팀과 아직 정하지 않았다(계획서 2절 4번). flipY=true 면 y 가 위로 커지는 수학 좌표로 본다.

import type { Coord } from '../api/types.ts'

/** [minX, minY, maxX, maxY] */
export type Bounds = [number, number, number, number]

export interface Point {
  x: number
  y: number
}

export interface Projection {
  bounds: Bounds
  flipY: boolean
}

export function toSvgPoint(p: Point, { bounds, flipY }: Projection): Point {
  const [minX, minY, , maxY] = bounds
  return { x: p.x - minX, y: flipY ? maxY - p.y : p.y - minY }
}

/** SVG polygon points 속성. "x,y x,y ..." */
export function toSvgPolygon(polygon: Coord[], projection: Projection): string {
  return polygon
    .map(([x, y]) => {
      const p = toSvgPoint({ x, y }, projection)
      return `${round(p.x)},${round(p.y)}`
    })
    .join(' ')
}

/** 여백(m)을 둔 viewBox 속성 */
export function viewBoxOf([minX, minY, maxX, maxY]: Bounds, padding = 0): string {
  const w = maxX - minX + padding * 2
  const h = maxY - minY + padding * 2
  return `${-padding} ${-padding} ${round(w)} ${round(h)}`
}

/** 다각형 무게중심(구역 라벨 위치). 꼭짓점 평균으로 충분하다 */
export function centroid(polygon: Coord[]): Point {
  const n = polygon.length || 1
  const sum = polygon.reduce((acc, [x, y]) => ({ x: acc.x + x, y: acc.y + y }), { x: 0, y: 0 })
  return { x: sum.x / n, y: sum.y / n }
}

export function distance(a: Point, b: Point): number {
  return Math.hypot(a.x - b.x, a.y - b.y)
}

function round(v: number) {
  return Math.round(v * 1000) / 1000
}
