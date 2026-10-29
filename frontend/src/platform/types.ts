// 브라우저 기능의 경계. 화면 코드는 이 인터페이스만 쓰고 window·navigator 를 직접 부르지 않는다.
// 나중에 Tauri·Electron 으로 감싸면 구현만 바꾼다(계획서 2절 8번).

export type SoundKind = 'alarm' | 'chime'

export interface AlertSound {
  /** 브라우저 자동 재생 제한이 풀렸는지. "근무 시작" 클릭 전에는 false */
  isUnlocked(): boolean
  /** 사용자 클릭 처리기 안에서 부른다. 풀렸으면 true */
  unlock(): Promise<boolean>
  /** 소리를 냈으면 true. 잠겨 있으면 false 를 돌려주고 화면이 표시한다 */
  play(kind: SoundKind): boolean
  subscribe(listener: () => void): () => void
}

/** copied: 복사됨, unavailable: HTTPS·localhost 가 아니라 API 없음(수동 복사로 대체), failed: 권한 거부 등 */
export type CopyResult = 'copied' | 'unavailable' | 'failed'

export interface Clipboard {
  copy(text: string): Promise<CopyResult>
}

export type NotifyPermission = 'granted' | 'denied' | 'default' | 'unsupported'

export interface Notifier {
  permission(): NotifyPermission
  requestPermission(): Promise<NotifyPermission>
  /** OS 알림을 띄웠으면 true */
  notify(title: string, body: string): boolean
}

export interface Fullscreen {
  isActive(): boolean
  toggle(): Promise<void>
  subscribe(listener: () => void): () => void
}

/** 탭을 닫으면 지워지는 저장소. 공용 PC 간이 로그인 상태를 둔다 */
export interface SessionStore {
  get(key: string): string | null
  set(key: string, value: string | null): void
}

export interface Platform {
  sound: AlertSound
  clipboard: Clipboard
  notifier: Notifier
  fullscreen: Fullscreen
  session: SessionStore
}
