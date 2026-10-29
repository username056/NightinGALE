// 병동 좌표(m) → SVG 좌표 변환을 이 파일 한 곳에서만 정한다.
// y 축 방향은 UWB 팀과 확인 전 임시 가정이다(계획서 2절 4번). uwb_sim 의 plot.svg 처럼
// y 가 위로 커지는 수학 좌표로 본다. 확인 결과가 다르면 FLIP_Y 만 바꾼다.
import type { Coord, WardLayout, Zone } from '../../api/types.ts'
import {
  centroid,
  toSvgPoint,
  toSvgPolygon,
  type Point,
  type Projection,
} from '../../lib/geometry.ts'

export const FLIP_Y = true

export function projectionOf(layout: WardLayout): Projection {
  return { bounds: layout.bounds, flipY: FLIP_Y }
}

export function svgPoint(projection: Projection, x: number, y: number): Point {
  return toSvgPoint({ x, y }, projection)
}

export function svgPolygon(projection: Projection, polygon: Coord[]): string {
  return toSvgPolygon(polygon, projection)
}

/**
 * 구역 이름을 둘 SVG 좌표. 병실·화장실은 가운데에 침상·센서가 있어 화면상 왼쪽 위 모서리에,
 * 좁은 출입문은 위쪽에, 나머지는 가운데에 둔다. anchor 는 text-anchor 값
 */
export function zoneLabelPoint(
  projection: Projection,
  zone: Zone,
): Point & { anchor: 'start' | 'middle' } {
  const corners = zone.polygon.map(([x, y]) => svgPoint(projection, x, y))
  const left = Math.min(...corners.map((q) => q.x))
  const top = Math.min(...corners.map((q) => q.y))
  const mid = centroid(zone.polygon)
  const c = svgPoint(projection, mid.x, mid.y)
  if (zone.kind === 'room' || zone.kind === 'toilet') {
    return { x: left + 0.25, y: top + 0.45, anchor: 'start' }
  }
  if (zone.kind === 'exit') return { x: c.x, y: top + 0.4, anchor: 'middle' }
  return { ...c, anchor: 'middle' }
}
