// 목 실험실 모드 켜기(?lab=1)와 실제 서버 주소. 목 기동(mocks/browser.ts)이 화면보다 먼저 부른다.
const LAB_FLAG = 'nightingale.lab'

/**
 * 주소에 ?lab=1 이 있으면 켜고 ?lab=0 이면 끈다. 탭을 닫기 전까지 기억한다(로그인 화면을 거쳐도 유지).
 * 배포 사이트 기본 화면(재생)은 그대로 두고, 필요한 사람만 실험실 평면도를 본다
 */
export function labModeRequested(): boolean {
  const q = new URLSearchParams(window.location.search).get('lab')
  try {
    if (q === '1') window.sessionStorage.setItem(LAB_FLAG, '1')
    if (q === '0') window.sessionStorage.removeItem(LAB_FLAG)
    return window.sessionStorage.getItem(LAB_FLAG) === '1'
  } catch {
    return q === '1'
  }
}

/** 지금 페이지의 출처(https://호스트). 실제 서버 REST·WebSocket 의 기준 */
export function pageOrigin(): string {
  return window.location.origin
}
