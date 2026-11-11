import { expect, test } from 'vitest'
import { stackPlates } from './plates.ts'

test('떨어진 이름판은 모두 0층이다', () => {
  const levels = stackPlates(
    [
      { id: 'a', x: 0, y: 0, w: 1 },
      { id: 'b', x: 5, y: 0, w: 1 },
    ],
    0.5,
  )
  expect([...levels.values()]).toEqual([0, 0])
})

test('겹치는 이름판은 먼(위) 쪽을 한 층 올린다', () => {
  const levels = stackPlates(
    [
      { id: 'far', x: 0.3, y: 0, w: 1 },
      { id: 'near', x: 0, y: 0.2, w: 1 },
    ],
    0.5,
  )
  expect(levels.get('near')).toBe(0)
  expect(levels.get('far')).toBe(1)
})

test('세 개가 겹치면 0·1·2층으로 쌓는다', () => {
  const levels = stackPlates(
    [
      { id: 'a', x: 0, y: 0, w: 1 },
      { id: 'b', x: 0, y: 0, w: 1 },
      { id: 'c', x: 0, y: 0, w: 1 },
    ],
    0.5,
  )
  expect([...levels.values()].sort()).toEqual([0, 1, 2])
})
