// 로그인 토큰. REST(Authorization 헤더)와 WebSocket(서브프로토콜)이 같이 쓴다.
// 저장·로그아웃은 AuthProvider 가 하고, 여기는 지금 토큰과 "인증이 풀렸다" 신호만 들고 있다.

let token: string | null = null
let onExpired: () => void = () => {}

export const authToken = {
  get: () => token,
  set(next: string | null) {
    token = next
  },
  /** 서버가 토큰을 받지 않을 때(401 COMMON_UNAUTHORIZED, WebSocket 4401) 부를 함수 */
  onExpired(listener: () => void) {
    onExpired = listener
  },
  expired() {
    onExpired()
  },
}

/** 브라우저 WebSocket 은 헤더를 못 붙이고 URL 은 접속 기록에 남아서 서브프로토콜로 보낸다(COM-02) */
export function socketProtocols(): string[] | undefined {
  return token ? ['bearer', token] : undefined
}

/** 연결 뒤 토큰이 만료되면 서버가 이 코드로 끊는다. 다시 로그인해야 한다 */
export const TOKEN_EXPIRED_CLOSE_CODE = 4401
