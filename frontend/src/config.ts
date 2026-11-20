// .env 값을 한 곳에서 읽는다. 화면 코드는 import.meta.env 를 직접 보지 않는다.
const env = import.meta.env

export const config = {
  /** REST 기준 주소. 비우면 같은 출처(개발은 Vite 프록시, 운영은 Nginx). */
  apiBase: env.VITE_API_BASE ?? '',
  /** 기본은 목. 'false' 일 때만 실제 서버를 쓴다. */
  useMock: env.VITE_USE_MOCK !== 'false',
  /**
   * 시연용 목 마커(태그 없는 환자를 정해 둔 자리에 세움, features/map/demoPositions.ts). 실제 서버 모드에서만 쓰고
   * 기본은 끔(태그를 찬 환자만 지도에 선다). 'true' 로 켠다. 목 모드는 위치 재생이 있어 쓰지 않는다
   */
  demoMarkers: env.VITE_USE_MOCK === 'false' && env.VITE_DEMO_MARKERS === 'true',
  /**
   * 2병동 지도 시연 표시(features/map/homeStretch.ts): 실험 방(앵커 범위)의 움직임을 지도 전체로 늘려 그린다.
   * 앵커도 같은 기준 자리에 그린다. 기본은 켬, 'false' 로 끈다
   */
  homeStretch: env.VITE_HOME_STRETCH !== 'false',
  /** 2병동 지도 마커를 1€ 필터로 부드럽게 거른다(늘리기를 켰을 때만). 기본은 켬, 'false' 로 끈다(서버 위치 그대로) */
  homeSmooth: env.VITE_HOME_SMOOTH !== 'false',
  /**
   * 새 경보에 경보음을 낼지. 실제 서버 모드는 기본 끔(시연 화면에서 소리 없이 경보 카드만), 'true' 로 켠다.
   * 목 모드는 기본 켬('false' 로 끈다)
   */
  alertSound:
    env.VITE_ALERT_SOUND === undefined || env.VITE_ALERT_SOUND === ''
      ? env.VITE_USE_MOCK !== 'false'
      : env.VITE_ALERT_SOUND === 'true',
}
