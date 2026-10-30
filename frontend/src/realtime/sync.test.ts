import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'
import type { WardSnapshot } from '../api/types.ts'
import { createFakeSockets } from '../test/fakeSocket.ts'
import { envelope, positionFixture, snapshotFixture } from '../test/fixtures.ts'
import type { WardState } from './reducer.ts'
import { WardSync, type ConnectionStatus } from './sync.ts'

/** 테스트가 직접 resolve·reject 하는 스냅샷 요청 */
function controllableSnapshots() {
  const calls: {
    resolve: (s: WardSnapshot) => void
    reject: (e: unknown) => void
    signal: AbortSignal
  }[] = []
  const fetchSnapshot = (_wardId: string, signal: AbortSignal) =>
    new Promise<WardSnapshot>((resolve, reject) => calls.push({ resolve, reject, signal }))
  return { calls, fetchSnapshot }
}

function setup() {
  const fake = createFakeSockets()
  const snapshots = controllableSnapshots()
  const states: WardState[] = []
  const statuses: ConnectionStatus[] = []
  const sync = new WardSync({
    wardId: '1',
    url: 'ws://x/ws/wards/1',
    socketFactory: fake.factory,
    fetchSnapshot: snapshots.fetchSnapshot,
    onState: (s) => states.push(s),
    onStatus: (s) => statuses.push(s),
    retryDelayMs: 1000,
  })
  const latest = () => states[states.length - 1]
  return { fake, snapshots, states, statuses, sync, latest }
}

const flush = () => vi.advanceTimersByTimeAsync(0)
const pos = (seq: number, x: number) => envelope(seq, 'position.updated', positionFixture({ x }))

beforeEach(() => {
  vi.useFakeTimers()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('WardSync', () => {
  test('WebSocket 을 먼저 열고 나서 스냅샷을 부른다', async () => {
    const { fake, snapshots, statuses, sync } = setup()
    sync.start()
    expect(statuses).toEqual(['connecting'])
    expect(snapshots.calls).toHaveLength(0)

    fake.last.open()
    expect(statuses).toEqual(['connecting', 'syncing'])
    expect(snapshots.calls).toHaveLength(1)
  })

  test('스냅샷을 받는 동안 온 봉투는 seq > N 만 적용한다', async () => {
    const { fake, snapshots, statuses, sync, latest } = setup()
    sync.start()
    fake.last.open()

    fake.last.receive(pos(10, 1)) // 스냅샷에 이미 반영됨
    fake.last.receive(pos(12, 3)) // 순서가 바뀌어 도착
    fake.last.receive(pos(11, 2))
    snapshots.calls[0].resolve(snapshotFixture({ seq: 10 }))
    await flush()

    expect(statuses.at(-1)).toBe('live')
    expect(latest().seq).toBe(12)
    expect(latest().positions['tag-01'].x).toBe(3)
  })

  test('live 에서 중복은 무시하고 다음 순번만 적용한다', async () => {
    const { fake, snapshots, states, sync, latest } = setup()
    sync.start()
    fake.last.open()
    snapshots.calls[0].resolve(snapshotFixture({ seq: 10 }))
    await flush()

    fake.last.receive(pos(11, 5))
    fake.last.receive(pos(11, 6))
    fake.last.receive(pos(9, 7))

    expect(states).toHaveLength(2)
    expect(latest().positions['tag-01'].x).toBe(5)
  })

  test('건너뜀이 오면 스냅샷부터 다시 맞춘다', async () => {
    const { fake, snapshots, statuses, sync, latest } = setup()
    sync.start()
    fake.last.open()
    snapshots.calls[0].resolve(snapshotFixture({ seq: 10 }))
    await flush()

    fake.last.receive(pos(13, 9))
    expect(statuses.at(-1)).toBe('syncing')
    expect(snapshots.calls).toHaveLength(2)

    snapshots.calls[1].resolve(snapshotFixture({ seq: 12 }))
    await flush()
    expect(statuses.at(-1)).toBe('live')
    expect(latest().seq).toBe(13)
    expect(latest().positions['tag-01'].x).toBe(9)
  })

  test('스냅샷 조회가 실패하면 잠시 뒤 다시 부른다', async () => {
    const { fake, snapshots, sync } = setup()
    sync.start()
    fake.last.open()
    snapshots.calls[0].reject(new Error('502'))
    await flush()
    expect(snapshots.calls).toHaveLength(1)

    await vi.advanceTimersByTimeAsync(1000)
    expect(snapshots.calls).toHaveLength(2)
  })

  test('버퍼와 스냅샷 사이가 비면 다시 맞춘다', async () => {
    const { fake, snapshots, statuses, sync } = setup()
    sync.start()
    fake.last.open()
    fake.last.receive(pos(13, 1))
    snapshots.calls[0].resolve(snapshotFixture({ seq: 10 }))
    await flush()

    expect(statuses.at(-1)).toBe('syncing')
    await vi.advanceTimersByTimeAsync(1000)
    expect(snapshots.calls).toHaveLength(2)
  })

  test('끊기면 reconnecting 이 되고, 다시 연결되면 스냅샷부터 맞춘다', async () => {
    const { fake, snapshots, statuses, sync, latest } = setup()
    sync.start()
    fake.last.open()
    snapshots.calls[0].resolve(snapshotFixture({ seq: 10 }))
    await flush()

    fake.last.drop()
    expect(statuses.at(-1)).toBe('reconnecting')

    await vi.advanceTimersByTimeAsync(500)
    expect(fake.sockets).toHaveLength(2)
    fake.last.open()
    // 서버가 재시작해서 seq 가 0 부터 다시 시작한 경우
    snapshots.calls[1].resolve(snapshotFixture({ seq: 0 }))
    await flush()
    fake.last.receive(pos(1, 4))

    expect(statuses.at(-1)).toBe('live')
    expect(latest().seq).toBe(1)
    expect(latest().positions['tag-01'].x).toBe(4)
  })

  test('끊긴 동안 진행 중이던 스냅샷 조회는 취소한다', async () => {
    const { fake, snapshots, states, sync } = setup()
    sync.start()
    fake.last.open()
    fake.last.drop()

    expect(snapshots.calls[0].signal.aborted).toBe(true)
    snapshots.calls[0].resolve(snapshotFixture())
    await flush()
    expect(states).toHaveLength(0)
  })

  test('토큰을 서브프로토콜로 싣고, 토큰 만료(4401)로 끊기면 알리고 멈춘다', async () => {
    const fake = createFakeSockets()
    const statuses: ConnectionStatus[] = []
    const onTokenExpired = vi.fn()
    const sync = new WardSync({
      wardId: '1',
      url: 'ws://x/ws/wards/1',
      socketFactory: fake.factory,
      fetchSnapshot: controllableSnapshots().fetchSnapshot,
      onState: () => {},
      onStatus: (s) => statuses.push(s),
      protocols: () => ['bearer', 'token-1'],
      onTokenExpired,
    })
    sync.start()
    expect(fake.last.protocols).toEqual(['bearer', 'token-1'])

    fake.last.open()
    fake.last.drop(4401)
    expect(onTokenExpired).toHaveBeenCalledOnce()
    expect(statuses.at(-1)).toBe('stopped')
    await vi.advanceTimersByTimeAsync(60_000)
    expect(fake.sockets).toHaveLength(1)
  })

  test('stop 하면 소켓을 닫고 stopped 를 알린다', async () => {
    const { fake, statuses, sync } = setup()
    sync.start()
    fake.last.open()
    sync.stop()

    expect(fake.last.closed).toBe(true)
    expect(statuses.at(-1)).toBe('stopped')
  })

  test('형식이 틀린 메시지는 버린다', async () => {
    const { fake, snapshots, states, sync } = setup()
    sync.start()
    fake.last.open()
    snapshots.calls[0].resolve(snapshotFixture({ seq: 10 }))
    await flush()

    fake.last.receive('not json')
    fake.last.receive({ type: 'position.updated' })
    expect(states).toHaveLength(1)
  })
})
