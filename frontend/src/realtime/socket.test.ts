import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'
import { createFakeSockets } from '../test/fakeSocket.ts'
import { backoffDelay, ReconnectingSocket, wardSocketUrl } from './socket.ts'

beforeEach(() => {
  vi.useFakeTimers()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('wardSocketUrl', () => {
  test('기준 주소가 비면 현재 출처를 ws 로 바꾼다', () => {
    expect(wardSocketUrl('1', '')).toBe(`ws://${location.host}/ws/wards/1`)
  })

  test('https 는 wss 로 바꾼다', () => {
    expect(wardSocketUrl('3 병동', 'https://example.com')).toBe(
      'wss://example.com/ws/wards/3%20%EB%B3%91%EB%8F%99',
    )
  })
})

test('backoffDelay 는 두 배씩 늘고 10초에서 멈춘다', () => {
  expect([0, 1, 2, 3, 4, 5, 10].map((n) => backoffDelay(n))).toEqual([
    500, 1000, 2000, 4000, 8000, 10000, 10000,
  ])
})

describe('ReconnectingSocket', () => {
  function setup() {
    const fake = createFakeSockets()
    const handlers = { onOpen: vi.fn(), onMessage: vi.fn(), onClose: vi.fn() }
    const socket = new ReconnectingSocket('ws://x/ws/wards/1', fake.factory, handlers)
    return { fake, handlers, socket }
  }

  test('문자열 메시지만 넘긴다', () => {
    const { fake, handlers, socket } = setup()
    socket.start()
    fake.last.open()
    fake.last.receive('{"a":1}')
    fake.last.onmessage?.({ data: new ArrayBuffer(1) })

    expect(handlers.onOpen).toHaveBeenCalledOnce()
    expect(handlers.onMessage).toHaveBeenCalledExactlyOnceWith('{"a":1}')
  })

  test('끊기면 점진 대기 후 다시 연결한다', () => {
    const { fake, handlers, socket } = setup()
    socket.start()
    fake.last.drop()
    expect(handlers.onClose).toHaveBeenCalledOnce()
    expect(fake.sockets).toHaveLength(1)

    vi.advanceTimersByTime(500)
    expect(fake.sockets).toHaveLength(2)

    fake.last.drop()
    vi.advanceTimersByTime(999)
    expect(fake.sockets).toHaveLength(2)
    vi.advanceTimersByTime(1)
    expect(fake.sockets).toHaveLength(3)
  })

  test('연결에 성공하면 대기 시간을 처음으로 돌린다', () => {
    const { fake, socket } = setup()
    socket.start()
    fake.last.drop()
    vi.advanceTimersByTime(500)
    fake.last.drop()
    vi.advanceTimersByTime(1000)
    fake.last.open()
    fake.last.drop()

    vi.advanceTimersByTime(500)
    expect(fake.sockets).toHaveLength(4)
  })

  test('stop 하면 닫고 다시 연결하지 않는다', () => {
    const { fake, handlers, socket } = setup()
    socket.start()
    fake.last.open()
    socket.stop()

    expect(fake.last.closed).toBe(true)
    expect(handlers.onClose).not.toHaveBeenCalled()
    vi.advanceTimersByTime(60_000)
    expect(fake.sockets).toHaveLength(1)
  })
})
