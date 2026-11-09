// .env 값을 한 곳에서 읽는다. 화면 코드는 import.meta.env 를 직접 보지 않는다.
const env = import.meta.env

export const config = {
  /** REST 기준 주소. 비우면 같은 출처(개발은 Vite 프록시, 운영은 Nginx). */
  apiBase: env.VITE_API_BASE ?? '',
  /** 기본은 목. 'false' 일 때만 실제 서버를 쓴다. */
  useMock: env.VITE_USE_MOCK !== 'false',
  /** 목 실험실 모드 위치 출처: ng-relay(--pos-ws) 주소. 비우면 실제 서버 병동 WebSocket(?lab=0 이면 재생) */
  labPositionUrl: env.VITE_LAB_POS_URL ?? '',
}
