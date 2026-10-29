import { expect, test } from 'vitest'
import truth from './data/room-to-exit-seed1.truth.csv?raw'
import { parseTruth, planReplay, ROOM_TO_EXIT_WINDOWS } from './replay.ts'

const poses = parseTruth(truth)

test('앵커별 행을 sequence 하나의 위치로 묶는다', () => {
  expect(poses).toHaveLength(174)
  expect(poses[0]).toMatchObject({ tMs: 0, x: 2, y: 5, zoneId: 'room-101', attempts: 3 })
  expect(poses.at(-1)).toMatchObject({ x: 11.5, y: 1.2, zoneId: 'exit-door' })
  // 실패 행이 있는 sequence
  expect(poses[8]).toMatchObject({ delivered: 2, attempts: 3 })
})

test('구간 없이 재생하면 모두 측정값이고 실패한 sequence 만 degraded', () => {
  const frames = planReplay(poses)
  expect(frames).toHaveLength(174)
  expect(frames.filter((f) => f.state === 'degraded').map((f) => f.atMs)).toEqual([
    1600, 17800, 21400, 31800,
  ])
})

test('끊긴 구간은 들어설 때 한 번 stale·unknown 을 보내고 마지막 측정 시각을 유지한다', () => {
  const frames = planReplay(poses, ROOM_TO_EXIT_WINDOWS)
  const stale = frames.filter((f) => f.state === 'stale')
  const unknown = frames.filter((f) => f.state === 'unknown')

  expect(stale).toHaveLength(1)
  expect(stale[0].x).not.toBeNull()
  expect(stale[0].measuredAtMs).toBeLessThan(stale[0].atMs)
  expect(unknown).toHaveLength(1)
  expect(unknown[0]).toMatchObject({ x: null, y: null, zoneId: 'corridor' })
  expect(unknown[0].measuredAtMs).toBe(stale[0].measuredAtMs)

  // 구간 안의 다른 위치는 보내지 않고, 끝나면 다시 측정값이 온다
  expect(frames.some((f) => f.atMs > 19_000 && f.atMs < 28_000 && f.state === 'valid')).toBe(false)
  expect(frames.at(-1)).toMatchObject({ state: 'valid', zoneId: 'exit-door' })
  expect(
    frames.filter((f) => f.atMs >= 12_600 && f.atMs < 15_400).every((f) => f.state === 'degraded'),
  ).toBe(true)
})
