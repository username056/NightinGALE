// uwb_sim 결과(truth.csv)를 position.updated 재생 타임라인으로 바꾸는 순수 함수(계획서 7절).
// truth.csv 는 앵커별 측거 시도 행이라 같은 sequence 를 한 위치로 묶는다.
// 지도 표시를 확인하려고 일부 구간을 degraded·stale·unknown 으로 바꾼다. 실제로는 서버가 정한다.
import type { PositionState } from '../api/types.ts'

export interface Pose {
  sequence: number
  tMs: number
  x: number
  y: number
  zoneId: string
  /** 이 sequence 에서 측거에 성공한 앵커 수 */
  delivered: number
  attempts: number
}

export interface Frame {
  /** 재생 시작부터 이 시각에 보낸다 */
  atMs: number
  state: PositionState
  x: number | null
  y: number | null
  zoneId: string
  /** 마지막으로 측정한 시각(재생 시작 기준). stale·unknown 이면 atMs 보다 이르다 */
  measuredAtMs: number
}

export interface Window {
  fromMs: number
  toMs: number
  state: 'degraded' | 'stale' | 'unknown'
}

/**
 * room-to-exit-seed1 기준 구간. 병실 문을 지날 때 부정확(degraded), 복도 중간에서 측정이 끊겨
 * 오래됨(stale), 이어서 위치 미상(unknown)이 된 뒤 출입문 앞에서 다시 잡힌다.
 */
export const ROOM_TO_EXIT_WINDOWS: Window[] = [
  { fromMs: 12_600, toMs: 15_400, state: 'degraded' },
  { fromMs: 19_000, toMs: 25_000, state: 'stale' },
  { fromMs: 25_000, toMs: 28_000, state: 'unknown' },
]

export function parseTruth(csv: string): Pose[] {
  const [header, ...rows] = csv.trim().split(/\r?\n/)
  const col = Object.fromEntries(header.split(',').map((name, i) => [name.trim(), i]))
  const bySequence = new Map<number, Pose>()

  for (const row of rows) {
    const c = row.split(',').map((v) => v.trim())
    const sequence = Number(c[col.sequence])
    const tMs = Number(c[col.t_ms])
    const ok = c[col.delivery] === 'delivered' ? 1 : 0
    const pose = bySequence.get(sequence)
    if (pose) {
      pose.tMs = Math.min(pose.tMs, tMs)
      pose.delivered += ok
      pose.attempts += 1
    } else {
      bySequence.set(sequence, {
        sequence,
        tMs,
        x: Number(c[col.x_m]),
        y: Number(c[col.y_m]),
        zoneId: c[col.zone_id],
        delivered: ok,
        attempts: 1,
      })
    }
  }
  return [...bySequence.values()].sort((a, b) => a.sequence - b.sequence)
}

export function planReplay(poses: Pose[], windows: Window[] = []): Frame[] {
  const frames: Frame[] = []
  let last: Frame | null = null
  const opened = new Set<Window>()

  for (const pose of poses) {
    const window = windows.find((w) => pose.tMs >= w.fromMs && pose.tMs < w.toMs)

    if (window && window.state !== 'degraded') {
      // 측정이 끊긴 구간: 들어설 때 한 번만 알리고, 위치는 마지막 측정값을 쓴다
      if (!opened.has(window) && last) {
        opened.add(window)
        frames.push({
          atMs: pose.tMs,
          state: window.state,
          x: window.state === 'stale' ? last.x : null,
          y: window.state === 'stale' ? last.y : null,
          zoneId: last.zoneId,
          measuredAtMs: last.measuredAtMs,
        })
      }
      continue
    }

    // 앵커 하나라도 실패했거나 부정확 구간이면 degraded
    const degraded = window?.state === 'degraded' || pose.delivered < pose.attempts
    last = {
      atMs: pose.tMs,
      state: degraded ? 'degraded' : 'valid',
      x: pose.x,
      y: pose.y,
      zoneId: pose.zoneId,
      measuredAtMs: pose.tMs,
    }
    frames.push(last)
  }
  return frames
}
