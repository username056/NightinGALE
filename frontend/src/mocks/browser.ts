import { setupWorker } from 'msw/browser'
import type { SocketFactory } from '../realtime/socket.ts'
import { createHandlers } from './handlers.ts'
import { createMockSocketFactory } from './socket.ts'
import { MockWard } from './ward.ts'

/** VITE_USE_MOCK=true 일 때 main.tsx 가 부른다. REST 는 MSW 가, WebSocket 은 가짜 소켓이 받는다 */
export async function enableMocks(): Promise<{ ward: MockWard; socketFactory: SocketFactory }> {
  const ward = new MockWard()
  const worker = setupWorker(...createHandlers(ward))
  // /actuator 등 핸들러가 없는 요청은 그대로 서버로 보낸다.
  await worker.start({ onUnhandledFrame: 'bypass', quiet: true })
  return { ward, socketFactory: createMockSocketFactory(ward) }
}
