import { config } from '../config.ts'

/** WebSocket 에서 쓰는 부분만. 목·테스트는 같은 모양의 가짜를 넘긴다 */
export interface SocketLike {
  onopen: (() => void) | null
  onmessage: ((event: { data: unknown }) => void) | null
  onclose: (() => void) | null
  onerror: (() => void) | null
  close(): void
}

export type SocketFactory = (url: string) => SocketLike

export const browserSocketFactory: SocketFactory = (url) => {
  const ws = new WebSocket(url)
  const socket: SocketLike = {
    onopen: null,
    onmessage: null,
    onclose: null,
    onerror: null,
    close: () => ws.close(),
  }
  ws.onopen = () => socket.onopen?.()
  ws.onmessage = (e) => socket.onmessage?.({ data: e.data })
  ws.onclose = () => socket.onclose?.()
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
  onClose(): void
}

/** 끊기면 점진 대기 후 다시 연결한다. 연결되면 대기 시간을 처음으로 돌린다 */
export class ReconnectingSocket {
  private readonly url: string
  private readonly factory: SocketFactory
  private readonly handlers: SocketHandlers
  private socket: SocketLike | null = null
  private timer: ReturnType<typeof setTimeout> | null = null
  private attempt = 0
  private stopped = true

  constructor(url: string, factory: SocketFactory, handlers: SocketHandlers) {
    this.url = url
    this.factory = factory
    this.handlers = handlers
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
      socket = this.factory(this.url)
    } catch {
      this.scheduleReconnect()
      return
    }
    this.socket = socket
    socket.onopen = () => {
      this.attempt = 0
      this.handlers.onOpen()
    }
    socket.onmessage = (e) => {
      if (typeof e.data === 'string') this.handlers.onMessage(e.data)
    }
    // 오류 뒤에는 항상 close 가 온다. 재연결은 close 에서만 한다.
    socket.onerror = () => {}
    socket.onclose = () => {
      if (this.socket !== socket) return
      this.socket = null
      this.handlers.onClose()
      this.scheduleReconnect()
    }
  }

  private scheduleReconnect() {
    if (this.stopped) return
    this.timer = setTimeout(() => this.connect(), backoffDelay(this.attempt++))
  }
}
