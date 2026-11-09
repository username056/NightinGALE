// .env.example 의 VITE_ 변수. 값은 모두 문자열로 들어온다.
interface ImportMetaEnv {
  readonly VITE_API_BASE: string
  readonly VITE_USE_MOCK: string
  /** 목 실험실 모드 위치 출처. ng-relay --pos-ws 주소(예: ws://localhost:8765). 비우면 실제 서버 */
  readonly VITE_LAB_POS_URL?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
