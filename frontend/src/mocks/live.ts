// 목 실험실 모드의 위치 입력. ng-relay(--pos --pos-ws)가 보내는 지도 좌표 위치를 받아 MockWard 에 넣는다.
// 메시지: {"x": number|null, "y": number|null, "state": "valid"|"degraded"|"stale"|"unknown", "measuredAt": ISO}
import type { PositionState } from '../api/types.ts'
import type { MockWard } from './ward.ts'

const RETRY_MS = 2000
const STATES: PositionState[] = ['valid', 'degraded', 'stale', 'unknown']

export interface LiveMessage {
  x: number | null
  y: number | null
  state: PositionState
  measuredAt: string
}

/** 받은 글을 위치로 바꾼다. 형식이 틀리면 null */
export function parseLiveMessage(text: string): LiveMessage | null {
  try {
    const m = JSON.parse(text) as Partial<LiveMessage>
    const num = (v: unknown) => (typeof v === 'number' && Number.isFinite(v) ? v : null)
    if (!STATES.includes(m.state as PositionState) || typeof m.measuredAt !== 'string') return null
    const x = num(m.x)
    const y = num(m.y)
    if (m.state !== 'unknown' && (x === null || y === null)) return null
    return { x, y, state: m.state as PositionState, measuredAt: m.measuredAt }
  } catch {
    return null
  }
}

/** url 에 붙어 위치를 계속 받는다. 끊기면 위치 미상으로 두고 다시 붙는다. 돌려준 함수로 멈춘다 */
export function startLiveFeed(ward: MockWard, url: string, tagId: string): () => void {
  let socket: WebSocket | null = null
  let timer: ReturnType<typeof setTimeout> | null = null
  let stopped = false

  const open = () => {
    socket = new WebSocket(url)
    socket.onmessage = (e) => {
      const m = parseLiveMessage(String(e.data))
      if (m) ward.pushLivePosition(tagId, m)
    }
    socket.onclose = () => {
      if (stopped) return
      ward.pushLivePosition(tagId, {
        x: null,
        y: null,
        state: 'unknown',
        measuredAt: new Date().toISOString(),
      })
      timer = setTimeout(open, RETRY_MS)
    }
  }
  open()

  return () => {
    stopped = true
    if (timer) clearTimeout(timer)
    socket?.close()
  }
}
