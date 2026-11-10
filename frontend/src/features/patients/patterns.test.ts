import { expect, test } from 'vitest'
import { fromSnapshot } from '../../realtime/reducer.ts'
import { patternFixture, snapshotFixture } from '../../test/fixtures.ts'
import { patternsOf } from './patterns.ts'

// 서울 2026-11-10 12:00 에 스냅샷을 받았다
const RECEIVED_AT = '2026-11-10T03:00:00Z'
const ward = fromSnapshot(
  snapshotFixture({
    patterns: [
      patternFixture({ item: 'activity_range', summary: '활동 반경 420 → 260 m, 3일째' }),
      patternFixture({ level: 'recovered', summary: '보행 속도 회복' }),
    ],
  }),
  RECEIVED_AT,
)

test('항목 순(보행 속도 → 활동 반경)으로 준다', () => {
  const now = Date.parse('2026-11-10T05:00:00Z')
  expect(patternsOf(ward, 'p-kim', now).map((f) => f.item)).toEqual([
    'gait_speed',
    'activity_range',
  ])
  expect(patternsOf(ward, 'p-lee', now)).toEqual([])
})

test('회복은 받은 날(서울)이 지나면 빠진다', () => {
  // 서울 11-11 00:10
  const nextDay = Date.parse('2026-11-10T15:10:00Z')
  expect(patternsOf(ward, 'p-kim', nextDay).map((f) => f.level)).toEqual(['watch'])
})
