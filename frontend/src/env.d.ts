// .env.example 의 VITE_ 변수. 값은 모두 문자열로 들어온다.
interface ImportMetaEnv {
  readonly VITE_API_BASE: string
  readonly VITE_USE_MOCK: string
  readonly VITE_DEMO_MARKERS?: string
  readonly VITE_HOME_STRETCH?: string
  readonly VITE_HOME_SMOOTH?: string
  readonly VITE_ALERT_SOUND?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
