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

/** 이보다 깊은 실(m)은 이름을 위쪽 벽에서 LABEL_TOP_INSET_M 안쪽에 둔다 */
const LABEL_TOP_MIN_M = 4
const LABEL_TOP_INSET_M = 1.1

/**
 * 지도에 구역 이름을 실제로 그리는 자리. 평면도(plan)가 있으면 모든 실을 가운데 정렬로,
 * 깊은 실은 화면 위쪽 벽 가까이에 둔다(가운데에 두면 환자 이름판에 가렸다). labelAt 을 정한 구역은 그 자리 그대로.
 * 평면도가 없으면 zoneLabelPoint. 위치 미상 글자도 이 자리 아래에 쌓는다
 */
export function zoneNamePoint(
  projection: Projection,
  zone: Zone,
  plan: boolean,
): Point & { anchor: 'start' | 'middle' } {
  if (!plan) return zoneLabelPoint(projection, zone)
  const mid = zone.labelAt ? { x: zone.labelAt[0], y: zone.labelAt[1] } : centroid(zone.polygon)
  const c = svgPoint(projection, mid.x, mid.y)
  const ys = zone.polygon.map(([, y]) => svgPoint(projection, mid.x, y).y)
  const [top, bottom] = [Math.min(...ys), Math.max(...ys)]
  const y = !zone.labelAt && bottom - top > LABEL_TOP_MIN_M ? top + LABEL_TOP_INSET_M : c.y
  return { x: c.x, y, anchor: 'middle' }
}
