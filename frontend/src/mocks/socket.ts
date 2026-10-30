import type { SocketFactory, SocketLike } from '../realtime/socket.ts'
import type { MockWard } from './ward.ts'

/**
 * MockWard 에 붙는 가짜 WebSocket. 실제처럼 열림·수신·닫힘을 비동기로 알린다.
 * 서브프로토콜 ['bearer', 토큰]의 토큰이 틀리면 서버처럼 연결을 거부한다(브라우저에는 1006 으로 보인다)
 */
export function createMockSocketFactory(ward: MockWard): SocketFactory {
  return (_url, protocols) => {
    const token = protocols?.[0] === 'bearer' ? (protocols[1] ?? null) : null
    const rejected = ward.checkToken(token) === 'invalid'
    let closed = false
    let disconnect: (() => void) | null = null

    const socket: SocketLike = {
      onopen: null,
      onmessage: null,
      onclose: null,
      onerror: null,
      close() {
        if (closed) return
        closed = true
        disconnect?.()
        setTimeout(() => socket.onclose?.({ code: 1000 }), 0)
      },
    }

    setTimeout(() => {
      if (closed) return
      if (rejected) {
        closed = true
        socket.onclose?.({ code: 1006 })
        return
      }
      disconnect = ward.connect(
        (message) => {
          setTimeout(() => {
            if (!closed) socket.onmessage?.({ data: message })
          }, 0)
        },
        // 서버가 끊음: 리셋(1012), 토큰 만료(4401)
        (code) => {
          if (closed) return
          closed = true
          setTimeout(() => socket.onclose?.({ code }), 0)
        },
      )
      socket.onopen?.()
    }, 0)

    return socket
  }
}
