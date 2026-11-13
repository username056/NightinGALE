// .env 값을 한 곳에서 읽는다. 화면 코드는 import.meta.env 를 직접 보지 않는다.
const env = import.meta.env

export const config = {
  /** REST 기준 주소. 비우면 같은 출처(개발은 Vite 프록시, 운영은 Nginx). */
  apiBase: env.VITE_API_BASE ?? '',
  /** 기본은 목. 'false' 일 때만 실제 서버를 쓴다. */
  useMock: env.VITE_USE_MOCK !== 'false',
  /**
   * 시연용 목 마커(태그 없는 환자를 정해 둔 자리에 세움, features/map/demoPositions.ts). 실제 서버 모드에서만,
   * 'false' 로 끈다. 목 모드는 위치 재생이 있어 쓰지 않는다
   */
  demoMarkers: env.VITE_USE_MOCK === 'false' && env.VITE_DEMO_MARKERS !== 'false',
}
