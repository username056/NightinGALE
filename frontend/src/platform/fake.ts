import type { CopyResult, NotifyPermission, Platform, SoundKind } from './types.ts'

/** 테스트용 가짜 구현. 부른 기록을 남기고, 결과는 옵션으로 정한다 */
export interface FakePlatform extends Platform {
  played: SoundKind[]
  copied: string[]
  notified: { title: string; body: string }[]
}

export interface FakeOptions {
  soundUnlocked?: boolean
  copyResult?: CopyResult
  notifyPermission?: NotifyPermission
}

export function createFakePlatform(options: FakeOptions = {}): FakePlatform {
  let unlocked = options.soundUnlocked ?? false
  let fullscreen = false
  let permission = options.notifyPermission ?? 'default'
  const soundListeners = new Set<() => void>()
  const fullscreenListeners = new Set<() => void>()
  const sessionData = new Map<string, string>()

  const fake: FakePlatform = {
    played: [],
    copied: [],
    notified: [],
    sound: {
      isUnlocked: () => unlocked,
      async unlock() {
        unlocked = true
        soundListeners.forEach((l) => l())
        return true
      },
      play(kind) {
        if (!unlocked) return false
        fake.played.push(kind)
        return true
      },
      subscribe(listener) {
        soundListeners.add(listener)
        return () => soundListeners.delete(listener)
      },
    },
    clipboard: {
      async copy(text) {
        const result = options.copyResult ?? 'copied'
        if (result === 'copied') fake.copied.push(text)
        return result
      },
    },
    notifier: {
      permission: () => permission,
      async requestPermission() {
        if (permission === 'default') permission = 'granted'
        return permission
      },
      notify(title, body) {
        if (permission !== 'granted') return false
        fake.notified.push({ title, body })
        return true
      },
    },
    fullscreen: {
      isActive: () => fullscreen,
      async toggle() {
        fullscreen = !fullscreen
        fullscreenListeners.forEach((l) => l())
      },
      subscribe(listener) {
        fullscreenListeners.add(listener)
        return () => fullscreenListeners.delete(listener)
      },
    },
    session: {
      get: (key) => sessionData.get(key) ?? null,
      set(key, value) {
        if (value === null) sessionData.delete(key)
        else sessionData.set(key, value)
      },
    },
  }
  return fake
}
