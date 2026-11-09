import { describe, expect, test } from 'vitest'
import type { AnchorSignal } from '../../realtime/reducer.ts'
import { mergeSignals, summarizeSignal } from './anchorSignal.ts'

const T = Date.parse('2026-11-09T04:00:00Z')

/** 0.5초마다 ok/total 묶음 n개, 마지막 묶음이 T */
function signal(n: number, ok: number, total: number, distanceCm = 412): AnchorSignal {
  const batches: [number, number, number][] = Array.from({ length: n }, (_, i) => [
    T - (n - 1 - i) * 500,
    ok,
    total,
  ])
  return { lastAt: T, batches, lastDistanceCm: distanceCm }
}

describe('summarizeSignal', () => {
  test('받은 적 없으면 수신 없음', () => {
    expect(summarizeSignal(undefined, T).level).toBe('none')
  })

  test('5초 동안 0.5초마다 4~5개 성공이면 양호(약 9 Hz)', () => {
    const s = summarizeSignal(signal(10, 5, 5), T + 200)
    expect(s.level).toBe('good')
    expect(s.hz).toBeCloseTo(10, 0)
    expect(s.okRatio).toBe(1)
    expect(s.distanceM).toBeCloseTo(4.12)
  })

  test('빈도가 낮거나 실패가 많으면 약함', () => {
    expect(summarizeSignal(signal(10, 1, 1), T).level).toBe('weak') // 2 Hz
    expect(summarizeSignal(signal(10, 3, 5), T).level).toBe('weak') // 성공 60%
  })

  test('서버 시각이 화면보다 늦어도 빈도는 서버 시각끼리 잰다', () => {
    const s = summarizeSignal(signal(10, 5, 5), T + 2000, T + 2000)
    expect(s.level).toBe('good')
    expect(s.hz).toBeCloseTo(10, 0)
    expect(s.ageMs).toBe(0)
  })

  test('3초 넘게 안 오면 끊김', () => {
    const s = summarizeSignal(signal(10, 5, 5), T + 3500)
    expect(s.level).toBe('lost')
    expect(s.ageMs).toBe(3500)
  })
})

describe('mergeSignals', () => {
  test('별칭(c33-02)으로 온 기록도 앵커 A 로 본다', () => {
    const merged = mergeSignals({ 'c33-02': signal(4, 5, 5, 120) }, ['A', 'c33-02'])
    expect(merged?.lastDistanceCm).toBe(120)
    expect(mergeSignals({}, ['A'])).toBeUndefined()
  })
})
