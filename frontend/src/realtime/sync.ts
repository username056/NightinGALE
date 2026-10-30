// 계획서 5절 동기화 순서.
// 1. WebSocket 연결, 받은 봉투는 버퍼에 모은다
// 2. 스냅샷 조회 → seq = N
// 3. 버퍼에서 seq > N 만 적용
// 4. 이후 마지막+1 이면 적용, 이하면 무시, 건너뛰면 2번부터
// 5. 끊기면 점진 대기 후 재연결하고 1번부터
import { TOKEN_EXPIRED_CLOSE_CODE } from '../api/auth.ts'
import type { WardSnapshot } from '../api/types.ts'
import { parseEnvelope, type Envelope } from './envelope.ts'
import { fromSnapshot, ingest, type WardState } from './reducer.ts'
import { ReconnectingSocket, type SocketFactory } from './socket.ts'

/**
 * connecting: 첫 연결 중, syncing: 스냅샷 맞추는 중, live: 실시간 반영 중,
 * reconnecting: 끊겨서 다시 연결 중(마지막 화면은 남아 있다), stopped: 멈춤
 */
export type ConnectionStatus = 'connecting' | 'syncing' | 'live' | 'reconnecting' | 'stopped'

export interface WardSyncOptions {
  wardId: string
  url: string
  socketFactory: SocketFactory
  fetchSnapshot(wardId: string, signal: AbortSignal): Promise<WardSnapshot>
  onState(state: WardState): void
  onStatus(status: ConnectionStatus): void
  /** 연결할 때마다 부른다. 로그인 토큰을 서브프로토콜로 싣는다(COM-02) */
  protocols?(): string[] | undefined
  /** 서버가 토큰 만료(4401)로 끊음. 다시 연결하지 않는다 */
  onTokenExpired?(): void
  /** 연결이 열리지도 못하고 닫힘. 토큰 거부(401)일 수 있어 부른 쪽이 토큰을 확인한다 */
  onConnectFailed?(): void
  /** 스냅샷 조회 실패·버퍼 건너뜀 뒤 다시 시도할 때까지 */
  retryDelayMs?: number
}

export class WardSync {
  private readonly options: WardSyncOptions
  private readonly socket: ReconnectingSocket
  private phase: 'down' | 'syncing' | 'live' = 'down'
  private state: WardState | null = null
  private buffer: Envelope[] = []
  private loading: AbortController | null = null
  private retryTimer: ReturnType<typeof setTimeout> | null = null

  constructor(options: WardSyncOptions) {
    this.options = options
    this.socket = new ReconnectingSocket(
      options.url,
      options.socketFactory,
      {
        onOpen: () => this.resync(),
        onMessage: (data) => this.receive(data),
        onClose: (code, opened) => {
          this.disconnected(code)
          if (!opened) options.onConnectFailed?.()
        },
      },
      () => options.protocols?.(),
    )
  }

  start() {
    this.options.onStatus('connecting')
    this.socket.start()
  }

  stop() {
    this.cancelLoad()
    this.socket.stop()
    this.phase = 'down'
    this.options.onStatus('stopped')
  }

  private resync() {
    this.phase = 'syncing'
    this.buffer = []
    this.options.onStatus('syncing')
    void this.loadSnapshot()
  }

  private async loadSnapshot() {
    this.cancelLoad()
    const controller = new AbortController()
    this.loading = controller

    let snapshot: WardSnapshot
    try {
      snapshot = await this.options.fetchSnapshot(this.options.wardId, controller.signal)
    } catch {
      if (!controller.signal.aborted) this.retryLater()
      return
    }
    if (controller.signal.aborted) return
    this.loading = null

    let next = fromSnapshot(snapshot)
    const buffered = this.buffer.sort((a, b) => a.seq - b.seq)
    this.buffer = []
    for (const env of buffered) {
      const result = ingest(next, env)
      if (result.kind === 'gap') {
        // 버퍼와 스냅샷 사이가 비었다. 잠시 뒤 스냅샷부터 다시 맞춘다.
        this.retryLater()
        return
      }
      if (result.kind === 'applied') next = result.state
    }

    this.state = next
    this.phase = 'live'
    this.options.onState(next)
    this.options.onStatus('live')
  }

  private receive(data: string) {
    const env = parseEnvelope(data)
    if (!env) return
    if (this.phase === 'syncing') {
      this.buffer.push(env)
      return
    }
    if (this.phase !== 'live' || !this.state) return

    const result = ingest(this.state, env)
    if (result.kind === 'applied') {
      this.state = result.state
      this.options.onState(result.state)
    } else if (result.kind === 'gap') {
      this.resync()
      this.buffer.push(env)
    }
  }

  private disconnected(code: number) {
    this.cancelLoad()
    this.phase = 'down'
    if (code === TOKEN_EXPIRED_CLOSE_CODE) {
      this.options.onStatus('stopped')
      this.options.onTokenExpired?.()
      return
    }
    this.options.onStatus('reconnecting')
  }

  private retryLater() {
    this.retryTimer = setTimeout(() => {
      this.retryTimer = null
      void this.loadSnapshot()
    }, this.options.retryDelayMs ?? 2000)
  }

  private cancelLoad() {
    this.loading?.abort()
    this.loading = null
    if (this.retryTimer) clearTimeout(this.retryTimer)
    this.retryTimer = null
  }
}
