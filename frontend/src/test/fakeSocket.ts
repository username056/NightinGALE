import type { SocketLike } from '../realtime/socket.ts'

/** 서버 쪽 동작을 테스트에서 직접 일으키는 가짜 소켓 */
export class FakeSocket implements SocketLike {
  readonly url: string
  readonly protocols: string[] | undefined
  onopen: (() => void) | null = null
  onmessage: ((event: { data: unknown }) => void) | null = null
  onclose: ((event: { code: number }) => void) | null = null
  onerror: (() => void) | null = null
  closed = false

  constructor(url: string, protocols?: string[]) {
    this.url = url
    this.protocols = protocols
  }

  open() {
    this.onopen?.()
  }

  receive(message: unknown) {
    this.onmessage?.({ data: typeof message === 'string' ? message : JSON.stringify(message) })
  }

  /** 서버가 끊음. 기본은 비정상 종료(1006) */
  drop(code = 1006) {
    this.closed = true
    this.onclose?.({ code })
  }

  close() {
    if (this.closed) return
    this.closed = true
    this.onclose?.({ code: 1000 })
  }
}

export function createFakeSockets() {
  const sockets: FakeSocket[] = []
  return {
    sockets,
    factory: (url: string, protocols?: string[]) => {
      const socket = new FakeSocket(url, protocols)
      sockets.push(socket)
      return socket
    },
    get last() {
      return sockets[sockets.length - 1]
    },
  }
}
