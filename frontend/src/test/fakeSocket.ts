import type { SocketLike } from '../realtime/socket.ts'

/** 서버 쪽 동작을 테스트에서 직접 일으키는 가짜 소켓 */
export class FakeSocket implements SocketLike {
  readonly url: string
  onopen: (() => void) | null = null
  onmessage: ((event: { data: unknown }) => void) | null = null
  onclose: (() => void) | null = null
  onerror: (() => void) | null = null
  closed = false

  constructor(url: string) {
    this.url = url
  }

  open() {
    this.onopen?.()
  }

  receive(message: unknown) {
    this.onmessage?.({ data: typeof message === 'string' ? message : JSON.stringify(message) })
  }

  /** 서버가 끊음 */
  drop() {
    this.closed = true
    this.onclose?.()
  }

  close() {
    if (this.closed) return
    this.closed = true
    this.onclose?.()
  }
}

export function createFakeSockets() {
  const sockets: FakeSocket[] = []
  return {
    sockets,
    factory: (url: string) => {
      const socket = new FakeSocket(url)
      sockets.push(socket)
      return socket
    },
    get last() {
      return sockets[sockets.length - 1]
    },
  }
}
