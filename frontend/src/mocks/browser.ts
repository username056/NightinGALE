import { setupWorker } from 'msw/browser'
import { config } from '../config.ts'
import type { SocketFactory } from '../realtime/socket.ts'
import truth from './data/room-to-exit-seed1.truth.csv?raw'
import { createHandlers } from './handlers.ts'
import { labLayout } from './labLayout.ts'
import { startLiveFeed } from './live.ts'
import { parseTruth, planReplay, ROOM_TO_EXIT_WINDOWS } from './replay.ts'
import { createMockSocketFactory } from './socket.ts'
import { MockWard } from './ward.ts'

/** VITE_USE_MOCK=true 일 때 main.tsx 가 부른다. REST 는 MSW 가, WebSocket 은 가짜 소켓이 받는다 */
export async function enableMocks(): Promise<{ ward: MockWard; socketFactory: SocketFactory }> {
  const ward = new MockWard()
  const worker = setupWorker(...createHandlers(ward))
  // /actuator 등 핸들러가 없는 요청은 그대로 서버로 보낸다.
  await worker.start({ onUnhandledFrame: 'bypass', quiet: true })

  if (config.labPositionUrl) {
    // 실험실 모드: 실험실 도면에 박OO 태그(patient-tag-01, 실제 태그와 같은 id)의 실측 위치를 띄운다
    ward.useLab(labLayout, 'patient-tag-01')
    startLiveFeed(ward, config.labPositionUrl, 'patient-tag-01')
  } else {
    // 박OO 태그가 305호에서 출입문까지 가는 장면을 계속 되풀이한다. 시연 패널의 리셋과 상관없이 돈다
    const frames = planReplay(parseTruth(truth), ROOM_TO_EXIT_WINDOWS)
    ward.startReplay(frames, 'patient-tag-01', { loop: true })
  }

  return { ward, socketFactory: createMockSocketFactory(ward) }
}
