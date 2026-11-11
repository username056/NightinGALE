import { describe, expect, test } from 'vitest'
import {
  centroid,
  distance,
  isoPoint,
  isoView,
  isoViewBoxOf,
  isoWallFaces,
  pointInPolygon,
  polygonArea,
  toSvgPoint,
  toSvgPolygon,
  viewBoxOf,
  type Bounds,
} from './geometry.ts'

const bounds: Bounds = [0, 0, 12, 7.4]

describe('toSvgPoint', () => {
  test('flipY=false 면 좌표를 그대로 쓴다', () => {
    expect(toSvgPoint({ x: 2, y: 5 }, { bounds, flipY: false })).toEqual({ x: 2, y: 5 })
  })

  test('flipY=true 면 y 를 뒤집는다', () => {
    const p = toSvgPoint({ x: 2, y: 5 }, { bounds, flipY: true })
    expect(p.x).toBe(2)
    expect(p.y).toBeCloseTo(2.4)
  })

  test('원점이 0 이 아니면 옮긴다', () => {
    expect(toSvgPoint({ x: 3, y: 4 }, { bounds: [1, 2, 10, 10], flipY: false })).toEqual({
      x: 2,
      y: 2,
    })
  })
})

test('toSvgPolygon 은 points 문자열을 만든다', () => {
  const polygon: [number, number][] = [
    [0, 2.4],
    [4, 2.4],
    [4, 7.4],
  ]
  expect(toSvgPolygon(polygon, { bounds, flipY: true })).toBe('0,5 4,5 4,0')
})

test('viewBoxOf 는 여백을 넣는다', () => {
  expect(viewBoxOf(bounds, 0.5)).toBe('-0.5 -0.5 13 8.4')
})

test('centroid 는 꼭짓점 평균이다', () => {
  expect(
    centroid([
      [0, 0],
      [4, 0],
      [4, 2],
      [0, 2],
    ]),
  ).toEqual({ x: 2, y: 1 })
})

test('distance', () => {
  expect(distance({ x: 0, y: 0 }, { x: 3, y: 4 })).toBe(5)
})

describe('pointInPolygon', () => {
  const square: [number, number][] = [
    [0, 0],
    [2, 0],
    [2, 2],
    [0, 2],
  ]
  test('안과 밖을 가른다', () => {
    expect(pointInPolygon({ x: 1, y: 1 }, square)).toBe(true)
    expect(pointInPolygon({ x: 3, y: 1 }, square)).toBe(false)
    expect(pointInPolygon({ x: 1, y: -0.1 }, square)).toBe(false)
  })
})

describe('polygonArea', () => {
  test('사각형 넓이', () => {
    expect(
      polygonArea([
        [0, 0],
        [7.3, 0],
        [7.3, 8.1],
        [0, 8.1],
      ]),
    ).toBeCloseTo(59.13, 2)
  })
})

describe('viewBoxOf 아래 여백', () => {
  test('아래에만 더한다', () => {
    expect(viewBoxOf([0, 0, 10, 5], 0.5, 1)).toBe('-0.5 -0.5 11 7')
  })
})

describe('쿼터뷰', () => {
  const game = isoView(45, 30)

  test('45°·30° 는 45° 돌리고 세로를 절반으로 누른다(2:1)', () => {
    const right = isoPoint({ x: 1, y: 0 }, game)
    const down = isoPoint({ x: 0, y: 1 }, game)
    expect(right.x).toBeCloseTo(Math.SQRT1_2)
    expect(right.y).toBeCloseTo(Math.SQRT1_2 / 2)
    expect(down.x).toBeCloseTo(-Math.SQRT1_2)
    expect(down.y).toBeCloseTo(Math.SQRT1_2 / 2)
  })

  test('0°·90° 는 위에서 본 평면도 그대로다', () => {
    const top = isoView(0, 90)
    const p = isoPoint({ x: 3, y: 2 }, top)
    expect(p.x).toBeCloseTo(3)
    expect(p.y).toBeCloseTo(2)
    expect(top.lift).toBeCloseTo(0)
  })

  test('upright 는 바닥 변환을 되돌린다', () => {
    const v = isoView(30, 50)
    const inv = v.upright.match(/-?[\d.]+/g)!.map(Number)
    // M · M⁻¹ 의 (0,0) 성분
    expect(v.a * inv[0] + v.c * inv[1]).toBeCloseTo(1, 2)
    expect(v.b * inv[0] + v.d * inv[1]).toBeCloseTo(0, 2)
  })

  test('viewBox 는 돌린 도면 전체와 벽 높이를 담는다', () => {
    const [x, y, w, h] = isoViewBoxOf(12, 7.4, 1, 0, 0, game).split(' ').map(Number)
    expect(x).toBeCloseTo(-7.4 * Math.SQRT1_2, 2)
    expect(y).toBeCloseTo(-game.lift, 2)
    expect(w).toBeCloseTo(19.4 * Math.SQRT1_2, 2)
    expect(h).toBeCloseTo((19.4 * Math.SQRT1_2) / 2 + game.lift, 2)
  })

  test('벽은 먼 것부터, 높이만큼 위로 세운다', () => {
    const faces = isoWallFaces(
      [
        { id: 'near', a: { x: 0, y: 7 }, b: { x: 5, y: 7 }, height: 0.3 },
        { id: 'far', a: { x: 0, y: 0 }, b: { x: 0, y: 7 }, height: 1 },
      ],
      game,
    )
    expect(faces.map((f) => f.id)).toEqual(['far', 'near'])
    expect(faces[0].facing).toBe('right')
    expect(faces[1].facing).toBe('left')
    const base = isoPoint({ x: 0, y: 0 }, game)
    expect(faces[0].top[0].y).toBeCloseTo(base.y - game.lift)
  })
})
