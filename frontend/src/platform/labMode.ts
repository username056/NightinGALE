// 목 실험실 모드 켜고 끄기(기본 켬, ?lab=0 이면 재생)와 실제 서버 주소. 목 기동(mocks/browser.ts)이 화면보다 먼저 부른다.
const LAB_FLAG = 'nightingale.lab'

/**
 * 실험실 모드가 기본이다(실험 방 실측 위치, 환자 박OO). 주소에 ?lab=0 을 붙이면 팀 시연용 재생 화면으로 바꾸고 ?lab=1 이면
 * 다시 실험실로 돌린다. 고른 것은 탭을 닫기 전까지 기억한다(로그인 화면을 거쳐도 유지)
 */
export function labModeEnabled(): boolean {
  const q = new URLSearchParams(window.location.search).get('lab')
  try {
    if (q === '0') window.sessionStorage.setItem(LAB_FLAG, '0')
    if (q === '1') window.sessionStorage.removeItem(LAB_FLAG)
    return window.sessionStorage.getItem(LAB_FLAG) !== '0'
  } catch {
    return q !== '0'
  }
}

/** 지금 페이지의 출처(https://호스트). 실제 서버 REST·WebSocket 의 기준 */
export function pageOrigin(): string {
  return window.location.origin
}
