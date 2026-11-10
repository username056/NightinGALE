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

/** 여백(m)을 둔 viewBox 속성. extraBottom 은 아래에만 더 두는 여백(m) */
export function viewBoxOf([minX, minY, maxX, maxY]: Bounds, padding = 0, extraBottom = 0): string {
  const w = maxX - minX + padding * 2
  const h = maxY - minY + padding * 2 + extraBottom
  return `${-padding} ${-padding} ${round(w)} ${round(h)}`
}

/** 다각형 무게중심(구역 라벨 위치). 꼭짓점 평균으로 충분하다 */
export function centroid(polygon: Coord[]): Point {
  const n = polygon.length || 1
  const sum = polygon.reduce((acc, [x, y]) => ({ x: acc.x + x, y: acc.y + y }), { x: 0, y: 0 })
  return { x: sum.x / n, y: sum.y / n }
}

/** 다각형 넓이(신발끈 공식, m²) */
export function polygonArea(polygon: Coord[]): number {
  let sum = 0
  for (let i = 0, j = polygon.length - 1; i < polygon.length; j = i++) {
    sum += (polygon[j][0] + polygon[i][0]) * (polygon[j][1] - polygon[i][1])
  }
  return Math.abs(sum) / 2
}

/** 점이 다각형 안에 있는가(광선 교차). 경계 위 점은 어느 쪽이든 될 수 있다 */
export function pointInPolygon(p: Point, polygon: Coord[]): boolean {
  let inside = false
  for (let i = 0, j = polygon.length - 1; i < polygon.length; j = i++) {
    const [xi, yi] = polygon[i]
    const [xj, yj] = polygon[j]
    if (yi > p.y !== yj > p.y && p.x < ((xj - xi) * (p.y - yi)) / (yj - yi) + xi) inside = !inside
  }
  return inside
}

/** 선분 p1→p2 와 q1→q2 가 서로 지나가는가(끝점이 닿는 것도 포함) */
export function segmentsCross(p1: Point, p2: Point, q1: Point, q2: Point): boolean {
  const side = (a: Point, b: Point, c: Point) =>
    (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
  const d1 = side(q1, q2, p1)
  const d2 = side(q1, q2, p2)
  const d3 = side(p1, p2, q1)
  const d4 = side(p1, p2, q2)
  return d1 * d2 <= 0 && d3 * d4 <= 0 && !(d1 === 0 && d2 === 0)
}

export function distance(a: Point, b: Point): number {
  return Math.hypot(a.x - b.x, a.y - b.y)
}

function round(v: number) {
  return Math.round(v * 1000) / 1000
}
