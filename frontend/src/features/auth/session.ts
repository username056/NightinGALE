import { createContext, useContext } from 'react'
import type { IsoTime, LoginResponse, Nurse, Shift } from '../../api/types.ts'

// 공용 PC 로그인(계획서 2절 1번). 탭을 닫으면 풀린다. 토큰은 13시간 뒤 만료된다(API-01).
export const SESSION_KEY = 'nightingale.session'

export interface StoredSession {
  token: string
  expiresAt: IsoTime
  /** 토큰의 병동. 다른 병동 실시간 연결은 서버가 403 으로 막는다 */
  wardId: string
  shift: Shift
  /** id 는 EMR 직원 ID(staffId) */
  nurse: Nurse
}

export interface AuthSession {
  session: StoredSession | null
  nurse: Nurse | null
  /** 로그인 화면에 띄울 안내. 토큰이 만료되어 로그아웃됐을 때 */
  notice: string | null
  signIn(response: LoginResponse): void
  signOut(): void
}

export const AuthContext = createContext<AuthSession | null>(null)

export function useAuth(): AuthSession {
  const session = useContext(AuthContext)
  if (!session) throw new Error('AuthProvider 안에서만 쓸 수 있습니다')
  return session
}

export function toSession({ accessToken, expiresAt, nurse }: LoginResponse): StoredSession {
  return {
    token: accessToken,
    expiresAt,
    wardId: nurse.wardId,
    shift: nurse.shift,
    nurse: { id: nurse.staffId, name: nurse.name },
  }
}

/** 형식이 틀리거나 이미 만료된 세션은 버린다 */
export function parseSession(value: string | null, nowMs: number): StoredSession | null {
  if (!value) return null
  try {
    const s = JSON.parse(value) as Partial<StoredSession>
    const valid =
      typeof s.token === 'string' &&
      typeof s.expiresAt === 'string' &&
      typeof s.wardId === 'string' &&
      typeof s.nurse?.id === 'string' &&
      typeof s.nurse.name === 'string'
    if (!valid || Date.parse(s.expiresAt!) <= nowMs) return null
    return s as StoredSession
  } catch {
    return null
  }
}
