import { setupWorker } from 'msw/browser'
import { config } from '../config.ts'
import { labModeEnabled, pageOrigin } from '../platform/labMode.ts'
import type { SocketFactory } from '../realtime/socket.ts'
import truth from './data/room-to-exit-seed1.truth.csv?raw'
import { createHandlers } from './handlers.ts'
import { labLayout } from './labLayout.ts'
import { startLiveFeed, startServerFeed } from './live.ts'
import { parseTruth, planReplay, ROOM_TO_EXIT_WINDOWS } from './replay.ts'
import { createMockSocketFactory } from './socket.ts'
import { MockWard } from './ward.ts'

/** 실험 방의 실제 태그. 목 박OO 가 단 태그와 같은 id 다 */
const LAB_TAG = 'patient-tag-01'

/** VITE_USE_MOCK=true 일 때 main.tsx 가 부른다. REST 는 MSW 가, WebSocket 은 가짜 소켓이 받는다 */
export async function enableMocks(): Promise<{ ward: MockWard; socketFactory: SocketFactory }> {
  const ward = new MockWard()
  const worker = setupWorker(...createHandlers(ward))
  // /actuator 등 핸들러가 없는 요청은 그대로 서버로 보낸다.
  await worker.start({ onUnhandledFrame: 'bypass', quiet: true })

  if (config.labPositionUrl) {
    // 실험실 모드(로컬): 실험실 도면에 실험 태그의 실측 위치를 노트북 ng-relay 에서 받는다
    ward.useLab(labLayout, LAB_TAG)
    startLiveFeed(ward, config.labPositionUrl, LAB_TAG)
  } else if (labModeEnabled()) {
    // 실험실 모드(기본): 실험실 도면에 오OO(실험 태그) 한 명. 서버 위치 서버가 계산한 위치·앵커 신호·낙상 경보를 실제 서버
    // 병동 WebSocket 에서 받는다. 목 로그인 화면에서 넣은 계정으로 실제 서버에도 로그인한다(목 계정 = 서버 시드 계정)
    ward.useLab(labLayout, LAB_TAG)
    const mockLogin = ward.login.bind(ward)
    let stop: (() => void) | null = null
    ward.login = (request) => {
      const result = mockLogin(request)
      if (result) {
        stop?.()
        stop = startServerFeed(ward, request, LAB_TAG, config.apiBase || pageOrigin())
      }
      return result
    }
  } else {
    // ?lab=0: 팀 시연용 재생. 박OO 태그가 305호에서 출입문까지 가는 장면을 계속 되풀이한다
    const frames = planReplay(parseTruth(truth), ROOM_TO_EXIT_WINDOWS)
    ward.startReplay(frames, LAB_TAG, { loop: true })
  }

  return { ward, socketFactory: createMockSocketFactory(ward) }
}
