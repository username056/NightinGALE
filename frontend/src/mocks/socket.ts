import type { SocketFactory, SocketLike } from '../realtime/socket.ts'
import type { MockWard } from './ward.ts'

/** MockWard 에 붙는 가짜 WebSocket. 실제처럼 열림·수신·닫힘을 비동기로 알린다 */
export function createMockSocketFactory(ward: MockWard): SocketFactory {
  return () => {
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
        setTimeout(() => socket.onclose?.(), 0)
      },
    }

    setTimeout(() => {
      if (closed) return
      disconnect = ward.connect(
        (message) => {
          setTimeout(() => {
            if (!closed) socket.onmessage?.({ data: message })
          }, 0)
        },
        // 서버 재시작(시나리오 리셋)으로 끊김
        () => {
          if (closed) return
          closed = true
          setTimeout(() => socket.onclose?.(), 0)
        },
      )
      socket.onopen?.()
    }, 0)

    return socket
  }
}
