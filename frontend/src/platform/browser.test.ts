import { afterEach, describe, expect, test, vi } from 'vitest'
import { createBrowserClipboard, createBrowserSession, createBrowserSound } from './browser.ts'

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('클립보드', () => {
  test('보안 출처가 아니면 unavailable 을 돌려준다', async () => {
    vi.stubGlobal('isSecureContext', false)
    await expect(createBrowserClipboard().copy('x')).resolves.toBe('unavailable')
  })

  test('보안 출처면 writeText 로 복사한다', async () => {
    const writeText = vi.fn(async () => {})
    vi.stubGlobal('isSecureContext', true)
    vi.stubGlobal('navigator', { clipboard: { writeText } })

    await expect(createBrowserClipboard().copy('D: 낙상 의심')).resolves.toBe('copied')
    expect(writeText).toHaveBeenCalledWith('D: 낙상 의심')
  })

  test('권한 거부는 failed 다', async () => {
    vi.stubGlobal('isSecureContext', true)
    vi.stubGlobal('navigator', {
      clipboard: {
        writeText: async () => {
          throw new DOMException('denied', 'NotAllowedError')
        },
      },
    })
    await expect(createBrowserClipboard().copy('x')).resolves.toBe('failed')
  })
})

describe('경보음', () => {
  test('풀기 전에는 소리를 내지 않는다', () => {
    expect(createBrowserSound().play('alarm')).toBe(false)
  })

  test('AudioContext 가 없으면 풀리지 않는다', async () => {
    vi.stubGlobal('AudioContext', undefined)
    await expect(createBrowserSound().unlock()).resolves.toBe(false)
  })

  test('resume 이 되면 풀리고 구독자에게 알린다', async () => {
    class FakeAudioContext {
      state = 'suspended'
      onstatechange: (() => void) | null = null
      async resume() {
        this.state = 'running'
      }
    }
    vi.stubGlobal('AudioContext', FakeAudioContext)
    const sound = createBrowserSound()
    const listener = vi.fn()
    sound.subscribe(listener)

    await expect(sound.unlock()).resolves.toBe(true)
    expect(sound.isUnlocked()).toBe(true)
    expect(listener).toHaveBeenCalled()
  })
})

test('세션 저장소는 null 로 지운다', () => {
  const session = createBrowserSession()
  session.set('k', 'v')
  expect(session.get('k')).toBe('v')
  session.set('k', null)
  expect(session.get('k')).toBeNull()
})
