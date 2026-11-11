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

// ---- 쿼터뷰 ----
// 위에서 본 SVG 좌표(m, toSvgPoint 결과)를 수직축으로 rotate° 돌리고, elevation° 높이에서 내려다본 것처럼 세로를 누른다.
// 선형 변환이라 바닥에 그리는 것은 <g transform={view.matrix}> 하나로 감싸면 되고, 그 안의 이동 애니메이션도 그대로 맞는다.
// rotate 0·elevation 90 이면 위에서 본 평면도, 45·30 이면 2:1 쿼터뷰(게임식)다.

export interface IsoView {
  rotate: number
  elevation: number
  /** 바닥 좌표 → 화면 좌표. SVG matrix(a b c d e f) 순서 */
  a: number
  b: number
  c: number
  d: number
  /** 높이 1m 가 화면에서 위로 올라가는 길이 */
  lift: number
  matrix: string
  /** 바닥 안에서 화면에 똑바로 세울 때 쓰는 역행렬(이동 없음) */
  upright: string
}

export function isoView(rotate: number, elevation: number): IsoView {
  const r = (rotate * Math.PI) / 180
  const e = (elevation * Math.PI) / 180
  const squash = Math.sin(e)
  const a = Math.cos(r)
  const b = squash * Math.sin(r)
  const c = -Math.sin(r)
  const d = squash * Math.cos(r)
  const det = a * d - b * c
  const inv = [d / det, -b / det, -c / det, a / det].map(round)
  return {
    rotate,
    elevation,
    a,
    b,
    c,
    d,
    lift: Math.cos(e),
    matrix: `matrix(${round(a)} ${round(b)} ${round(c)} ${round(d)} 0 0)`,
    upright: `matrix(${inv.join(' ')} 0 0)`,
  }
}

/**
 * 기본 시점. 팀 검토(2026-11-11): 2:1(45°·30°)은 바닥 글자가 많이 기울고 납작해 읽기 어렵다는 의견.
 * 45·30 / 30·45 / 30·55 / 25·50 / 20·55 / 15·60 / 0·55 를 비교해, 벽 입체감이 남으면서 바닥 글자가 덜 기우는 25°·50° 로 정했다.
 * 화면에서 ?view=회전,내려다보는각 으로 바꿔 볼 수 있다
 */
export const DEFAULT_VIEW = isoView(25, 50)

export function isoPoint(p: Point, view: IsoView = DEFAULT_VIEW): Point {
  return { x: view.a * p.x + view.c * p.y, y: view.b * p.x + view.d * p.y }
}

/**
 * 위에서 본 w×h(m) 도면을 쿼터뷰로 그릴 viewBox. top 은 바닥 위로 솟는 높이(m, 벽),
 * padding 은 둘레 여백, padTop 은 위쪽 여백(화면 단위. 위에 뜬 카드를 피할 때)
 */
export function isoViewBoxOf(
  w: number,
  h: number,
  top = 0,
  padding = 0,
  padTop = padding,
  view: IsoView = DEFAULT_VIEW,
): string {
  const corners = [
    { x: 0, y: 0 },
    { x: w, y: 0 },
    { x: 0, y: h },
    { x: w, y: h },
  ].map((p) => isoPoint(p, view))
  const xs = corners.map((p) => p.x)
  const ys = corners.map((p) => p.y)
  const minX = Math.min(...xs) - padding
  const maxX = Math.max(...xs) + padding
  const minY = Math.min(...ys) - top * view.lift - padTop
  const maxY = Math.max(...ys) + padding
  return `${round(minX)} ${round(minY)} ${round(maxX - minX)} ${round(maxY - minY)}`
}

export interface IsoWallFace {
  id: string
  /** 세운 면 다각형(화면 좌표) */
  face: string
  /** 윗면 선의 두 끝(화면 좌표) */
  top: [Point, Point]
  /** 면 밝기 구분. 위에서 본 가로벽(left)·세로벽(right) */
  facing: 'left' | 'right'
  height: number
  /** 화면 깊이(바닥 기준 화면 y). 작을수록 멀다. 벽·상자를 함께 정렬할 때 쓴다 */
  depth: number
}

/**
 * 벽 선분(위에서 본 SVG 좌표)을 높이 height(m)로 세운 면. 먼 것(화면 위쪽)부터 그리도록 정렬한다.
 * height 는 벽마다 정한다(바깥 뒤쪽 벽은 높게, 나머지는 낮게 — 안이 들여다보이는 컷어웨이)
 */
export function isoWallFaces(
  walls: { id: string; a: Point; b: Point; height: number }[],
  view: IsoView = DEFAULT_VIEW,
): IsoWallFace[] {
  return walls
    .map((w) => {
      const lift = w.height * view.lift
      const a = isoPoint(w.a, view)
      const b = isoPoint(w.b, view)
      const a2 = { x: a.x, y: a.y - lift }
      const b2 = { x: b.x, y: b.y - lift }
      const pts = [a, b, b2, a2].map((p) => `${round(p.x)},${round(p.y)}`).join(' ')
      const along = Math.abs(w.b.x - w.a.x) >= Math.abs(w.b.y - w.a.y)
      return {
        id: w.id,
        face: pts,
        top: [a2, b2] as [Point, Point],
        facing: along ? ('left' as const) : ('right' as const),
        height: w.height,
        depth: (a.y + b.y) / 2,
      }
    })
    .sort((p, q) => p.depth - q.depth)
}

function round(v: number) {
  return Math.round(v * 1000) / 1000
}
