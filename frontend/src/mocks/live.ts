// 목 실험실 모드의 실측 입력. 출처는 둘이다(S15P31C101-619, 625).
//   ng-relay(--pos --pos-ws, 로컬):  위치 {"x", "y", "state", "measuredAt"}(지도 좌표) + 서버 봉투를 넘긴 {"type", "payload"}
//   서버 병동 WebSocket(배포·?lab=1): 봉투 {"type", "seq", "ts", "payload"}. 위치 서버가 계산한 position.updated 와
//                                    uwb.range(앵커 신호), safety.event.*(낙상 → 마커가 경보 모양) 를 쓴다
// 받은 것을 MockWard 에 넣으면 목의 박OO(실험 태그를 단 환자)에게 그대로 보인다. 나머지 화면 데이터는 목 그대로다.
import { bypass } from 'msw'
import type { LoginRequest, PositionState, UwbRangePayload } from '../api/types.ts'
import type { MockWard, ServerEvent } from './ward.ts'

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

/** 서버 uwb.range 를 넘겨받은 메시지면 payload, 아니면 null */
export function parseRangeMessage(text: string): UwbRangePayload | null {
  try {
    const m = JSON.parse(text) as { type?: unknown; payload?: Partial<UwbRangePayload> }
    const p = m.payload
    if (m.type !== 'uwb.range' || !p || typeof p.anchorId !== 'string') return null
    if (typeof p.receivedAt !== 'string' || !Array.isArray(p.ranges)) return null
    return p as UwbRangePayload
  } catch {
    return null
  }
}

/** 실측 메시지 하나를 MockWard 에 넣는다. 형식을 모르면 무시한다 */
export function applyLiveText(ward: MockWard, tagId: string, text: string): void {
  let m: { type?: unknown; payload?: unknown }
  try {
    m = JSON.parse(text) as typeof m
  } catch {
    return
  }
  if (typeof m.type !== 'string') {
    const position = parseLiveMessage(text) // ng-relay 의 위치
    if (position) ward.pushLivePosition(tagId, position)
    return
  }
  const p = m.payload as Record<string, unknown> | null
  if (!p || typeof p !== 'object') return
  switch (m.type) {
    case 'uwb.range': {
      const range = parseRangeMessage(text)
      if (range) ward.pushUwbRange(range)
      return
    }
    case 'position.updated': {
      // 서버 위치 서버가 계산한 위치. 같은 지도 좌표(공통 도면)라 그대로 쓴다
      if (p.targetId !== tagId) return
      const position = parseLiveMessage(
        JSON.stringify({ x: p.x, y: p.y, state: p.state, measuredAt: p.measuredAt }),
      )
      if (position) ward.pushLivePosition(tagId, position, (p.emrPatientId as string) ?? null)
      return
    }
    case 'safety.event.created':
    case 'safety.event.updated':
      if (typeof p.id === 'string' && typeof p.kind === 'string') {
        ward.mirrorServerEvent(tagId, p as unknown as ServerEvent)
      }
      return
  }
}

interface Feed {
  /** 붙을 주소. 실패하면 null(다음 시도에서 다시 부른다) */
  connect(): Promise<{ url: string; protocols?: string[] } | null>
}

/** 끊기면 위치 미상으로 두고 2초마다 다시 붙는다. 돌려준 함수로 멈춘다 */
function run(ward: MockWard, tagId: string, feed: Feed): () => void {
  let socket: WebSocket | null = null
  let timer: ReturnType<typeof setTimeout> | null = null
  let stopped = false

  const retry = () => {
    if (stopped) return
    ward.pushLivePosition(tagId, {
      x: null,
      y: null,
      state: 'unknown',
      measuredAt: new Date().toISOString(),
    })
    timer = setTimeout(open, RETRY_MS)
  }
  const open = async () => {
    const target = await feed.connect().catch(() => null)
    if (stopped) return
    if (!target) return retry()
    socket = new WebSocket(target.url, target.protocols)
    socket.onmessage = (e) => applyLiveText(ward, tagId, String(e.data))
    socket.onclose = retry
  }
  void open()

  return () => {
    stopped = true
    if (timer) clearTimeout(timer)
    socket?.close()
  }
}

/** 로컬: ng-relay(--pos-ws) 주소에 붙는다 */
export function startLiveFeed(ward: MockWard, url: string, tagId: string): () => void {
  return run(ward, tagId, { connect: async () => ({ url }) })
}

/**
 * 배포·?lab=1: 실제 서버에 같은 계정으로 로그인해 병동 WebSocket 에 붙는다. 목 로그인 화면에서 넣은 아이디·비밀번호를 쓴다
 * (목 계정은 서버 시드 계정과 같다). 로그인 요청은 목(MSW)을 건너뛰어 실제 서버로 보낸다. origin 은 http(s)://호스트
 */
export function startServerFeed(
  ward: MockWard,
  credentials: LoginRequest,
  tagId: string,
  origin: string,
): () => void {
  return run(ward, tagId, {
    connect: async () => {
      const res = await fetch(
        bypass(
          new Request(`${origin}/api/auth/login`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(credentials),
          }),
        ),
      )
      if (!res.ok) return null
      const login = (await res.json()) as { accessToken?: string; nurse?: { wardId?: string } }
      if (!login.accessToken || !login.nurse?.wardId) return null
      const ws = origin.replace(/^http/, 'ws')
      return {
        url: `${ws}/ws/wards/${encodeURIComponent(login.nurse.wardId)}`,
        protocols: ['bearer', login.accessToken],
      }
    },
  })
}
