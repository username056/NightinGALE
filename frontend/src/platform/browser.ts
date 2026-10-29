import type {
  AlertSound,
  Clipboard,
  Fullscreen,
  Notifier,
  NotifyPermission,
  Platform,
  SessionStore,
  SoundKind,
} from './types.ts'

// 경보음은 파일 없이 발진기로 만든다. [주파수 Hz, 시작 s, 길이 s]
const PATTERNS: Record<SoundKind, [number, number, number][]> = {
  alarm: [
    [880, 0, 0.18],
    [880, 0.25, 0.18],
    [880, 0.5, 0.18],
  ],
  chime: [[660, 0, 0.15]],
}

export function createBrowserSound(): AlertSound {
  let ctx: AudioContext | null = null
  const listeners = new Set<() => void>()
  const emit = () => listeners.forEach((l) => l())
  const isUnlocked = () => ctx?.state === 'running'

  return {
    isUnlocked,
    async unlock() {
      if (typeof window.AudioContext !== 'function') return false
      if (!ctx) {
        ctx = new window.AudioContext()
        ctx.onstatechange = emit
      }
      try {
        await ctx.resume()
      } catch {
        // 사용자 동작 밖에서 부르면 거부될 수 있다. 상태로 판단한다.
      }
      emit()
      return isUnlocked()
    },
    play(kind) {
      if (!ctx || !isUnlocked()) return false
      const t0 = ctx.currentTime
      for (const [freq, start, length] of PATTERNS[kind]) {
        const osc = ctx.createOscillator()
        const gain = ctx.createGain()
        osc.frequency.value = freq
        gain.gain.setValueAtTime(0.3, t0 + start)
        gain.gain.exponentialRampToValueAtTime(0.001, t0 + start + length)
        osc.connect(gain).connect(ctx.destination)
        osc.start(t0 + start)
        osc.stop(t0 + start + length)
      }
      return true
    },
    subscribe(listener) {
      listeners.add(listener)
      return () => listeners.delete(listener)
    },
  }
}

export function createBrowserClipboard(): Clipboard {
  return {
    async copy(text) {
      // Clipboard API 는 HTTPS 나 localhost 에서만 있다. 없으면 화면이 텍스트를 선택 상태로 띄운다.
      if (!window.isSecureContext || !navigator.clipboard) return 'unavailable'
      try {
        await navigator.clipboard.writeText(text)
        return 'copied'
      } catch {
        return 'failed'
      }
    },
  }
}

export function createBrowserNotifier(): Notifier {
  const supported = () => typeof window.Notification === 'function'
  return {
    permission() {
      return supported() ? Notification.permission : 'unsupported'
    },
    async requestPermission(): Promise<NotifyPermission> {
      if (!supported()) return 'unsupported'
      return Notification.requestPermission()
    },
    notify(title, body) {
      if (!supported() || Notification.permission !== 'granted') return false
      new Notification(title, { body, tag: 'nightingale-alert' })
      return true
    },
  }
}

export function createBrowserFullscreen(): Fullscreen {
  return {
    isActive: () => document.fullscreenElement != null,
    async toggle() {
      if (document.fullscreenElement) await document.exitFullscreen()
      else await document.documentElement.requestFullscreen()
    },
    subscribe(listener) {
      document.addEventListener('fullscreenchange', listener)
      return () => document.removeEventListener('fullscreenchange', listener)
    },
  }
}

export function createBrowserSession(): SessionStore {
  // 사생활 보호 모드 등에서 sessionStorage 가 던질 수 있다. 그때는 저장 없이 동작한다.
  return {
    get(key) {
      try {
        return window.sessionStorage.getItem(key)
      } catch {
        return null
      }
    },
    set(key, value) {
      try {
        if (value === null) window.sessionStorage.removeItem(key)
        else window.sessionStorage.setItem(key, value)
      } catch {
        // 무시
      }
    },
  }
}

export function createBrowserPlatform(): Platform {
  return {
    sound: createBrowserSound(),
    clipboard: createBrowserClipboard(),
    notifier: createBrowserNotifier(),
    fullscreen: createBrowserFullscreen(),
    session: createBrowserSession(),
  }
}
