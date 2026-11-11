import { expect, test } from 'vitest'
import { NO_ZOOM, wheelFactor, zoomAt, ZOOM_MAX, ZOOM_MIN } from './zoom.ts'

test('가리킨 점은 확대해도 화면에서 제자리에 남는다', () => {
  const p = { x: 4, y: 2 }
  const z = zoomAt(NO_ZOOM, p, 2)
  expect(z.k).toBe(2)
  // 화면 좌표 = 이동 + 배율 × 점
  expect(z.x + z.k * p.x).toBeCloseTo(p.x)
  expect(z.y + z.k * p.y).toBeCloseTo(p.y)
})

test('기본 크기 이하로 줄이면 가운데로 돌아온다', () => {
  const zoomed = zoomAt(NO_ZOOM, { x: 4, y: 2 }, 2)
  const back = zoomAt(zoomed, { x: 9, y: 9 }, 0.4)
  expect(back).toEqual({ k: 0.8, x: 0, y: 0 })
})

test('배율은 정해진 범위 안에 머문다', () => {
  expect(zoomAt(NO_ZOOM, { x: 0, y: 0 }, 100).k).toBe(ZOOM_MAX)
  expect(zoomAt(NO_ZOOM, { x: 0, y: 0 }, 0.01).k).toBe(ZOOM_MIN)
})

test('휠을 아래로 굴리면 줄고 위로 굴리면 커진다', () => {
  expect(wheelFactor(100)).toBeLessThan(1)
  expect(wheelFactor(-100)).toBeGreaterThan(1)
})

test('기본 크기보다 작게 줄일 때는 화면 가운데를 중심으로 줄인다', () => {
  const center = { x: 10, y: 6 }
  const z = zoomAt(NO_ZOOM, { x: 0, y: 0 }, 0.8, center)
  expect(z.x + z.k * center.x).toBeCloseTo(center.x)
  expect(z.y + z.k * center.y).toBeCloseTo(center.y)
})
