import { setupWorker } from 'msw/browser'
import type { SocketFactory } from '../realtime/socket.ts'
import truth from './data/room-to-exit-seed1.truth.csv?raw'
import { createHandlers } from './handlers.ts'
import { parseTruth, planReplay, ROOM_TO_EXIT_WINDOWS } from './replay.ts'
import { createMockSocketFactory } from './socket.ts'
import { MockWard } from './ward.ts'

/** 재생 경로를 따라 움직이는 태그. 목 박OO 가 단 태그다 */
const REPLAY_TAG = 'patient-tag-01'

/**
 * VITE_USE_MOCK=true 일 때 main.tsx 가 부른다. REST 는 MSW 가, WebSocket 은 가짜 소켓이 받는다.
 * 박OO 태그가 305호에서 출입문까지 가는 장면을 계속 되풀이한다. 실측은 실제 서버 모드(VITE_USE_MOCK=false)로 본다
 */
export async function enableMocks(): Promise<{ ward: MockWard; socketFactory: SocketFactory }> {
  const ward = new MockWard()
  const worker = setupWorker(...createHandlers(ward))
  // /actuator 등 핸들러가 없는 요청은 그대로 서버로 보낸다.
  await worker.start({ onUnhandledFrame: 'bypass', quiet: true })

  const frames = planReplay(parseTruth(truth), ROOM_TO_EXIT_WINDOWS)
  ward.startReplay(frames, REPLAY_TAG, { loop: true })

  return { ward, socketFactory: createMockSocketFactory(ward) }
}
