import { TOKEN_EXPIRED_CLOSE_CODE } from '../api/auth.ts'
import { config } from '../config.ts'

/** WebSocket 에서 쓰는 부분만. 목·테스트는 같은 모양의 가짜를 넘긴다 */
export interface SocketLike {
  onopen: (() => void) | null
  onmessage: ((event: { data: unknown }) => void) | null
  /** code 는 닫기 코드. 4401 은 토큰 만료 */
  onclose: ((event: { code: number }) => void) | null
  onerror: (() => void) | null
  close(): void
}

/** protocols 는 서브프로토콜. 토큰을 ['bearer', 토큰]으로 실어 보낸다 */
export type SocketFactory = (url: string, protocols?: string[]) => SocketLike

export const browserSocketFactory: SocketFactory = (url, protocols) => {
  const ws = new WebSocket(url, protocols)
  const socket: SocketLike = {
    onopen: null,
    onmessage: null,
    onclose: null,
    onerror: null,
    close: () => ws.close(),
  }
  ws.onopen = () => socket.onopen?.()
  ws.onmessage = (e) => socket.onmessage?.({ data: e.data })
  ws.onclose = (e) => socket.onclose?.({ code: e.code })
  ws.onerror = () => socket.onerror?.()
  return socket
}

/** /ws/wards/{wardId}. 기준 주소가 비면 현재 출처(개발은 Vite 프록시)로 연결한다 */
export function wardSocketUrl(wardId: string, base = config.apiBase): string {
  const url = new URL(
    `/ws/wards/${encodeURIComponent(wardId)}`,
    base || globalThis.location?.origin || 'http://localhost',
  )
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
  return url.toString()
}

/** 0.5초에서 두 배씩, 최대 10초 */
export function backoffDelay(attempt: number, baseMs = 500, maxMs = 10_000): number {
  return Math.min(maxMs, baseMs * 2 ** attempt)
}

export interface SocketHandlers {
  onOpen(): void
  onMessage(data: string): void
  /**
   * code 가 4401(토큰 만료)이면 다시 연결하지 않는다. opened 가 false 면 연결 자체가 안 된 것이다
   * (서버 꺼짐, 또는 핸드셰이크 거부 401·403. 브라우저는 둘을 구별해 주지 않는다)
   */
  onClose(code: number, opened: boolean): void
}

/**
 * 끊기면 점진 대기 후 다시 연결한다. 연결되면 대기 시간을 처음으로 돌린다.
 * 서브프로토콜(토큰)은 연결할 때마다 다시 읽는다. 토큰 만료(4401)로 끊기면 같은 토큰으로는 소용없어 멈춘다
 */
export class ReconnectingSocket {
  private readonly url: string
  private readonly factory: SocketFactory
  private readonly handlers: SocketHandlers
  private readonly protocols: () => string[] | undefined
  private socket: SocketLike | null = null
  private timer: ReturnType<typeof setTimeout> | null = null
  private attempt = 0
  private stopped = true

  constructor(
    url: string,
    factory: SocketFactory,
    handlers: SocketHandlers,
    protocols: () => string[] | undefined = () => undefined,
  ) {
    this.url = url
    this.factory = factory
    this.handlers = handlers
    this.protocols = protocols
  }

  start() {
    if (!this.stopped) return
    this.stopped = false
    this.connect()
  }

  stop() {
    this.stopped = true
    if (this.timer) clearTimeout(this.timer)
    this.timer = null
    const socket = this.socket
    this.socket = null
    if (socket) {
      socket.onopen = socket.onmessage = socket.onclose = socket.onerror = null
      socket.close()
    }
  }

  private connect() {
    this.timer = null
    let socket: SocketLike
    try {
      socket = this.factory(this.url, this.protocols())
    } catch {
      this.scheduleReconnect()
      return
    }
    this.socket = socket
    let opened = false
    socket.onopen = () => {
      opened = true
      this.attempt = 0
      this.handlers.onOpen()
    }
    socket.onmessage = (e) => {
      if (typeof e.data === 'string') this.handlers.onMessage(e.data)
    }
    // 오류 뒤에는 항상 close 가 온다. 재연결은 close 에서만 한다.
    socket.onerror = () => {}
    socket.onclose = ({ code }) => {
      if (this.socket !== socket) return
      this.socket = null
      if (code === TOKEN_EXPIRED_CLOSE_CODE) this.stopped = true
      this.handlers.onClose(code, opened)
      this.scheduleReconnect()
    }
  }

  private scheduleReconnect() {
    if (this.stopped) return
    this.timer = setTimeout(() => this.connect(), backoffDelay(this.attempt++))
  }
}
