import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { authToken } from '../../api/auth.ts'
import { usePlatform } from '../../platform/index.ts'
import {
  AuthContext,
  parseSession,
  SESSION_KEY,
  toSession,
  type AuthSession,
  type StoredSession,
} from './session.ts'

const EXPIRED_NOTICE = '로그인이 만료되었습니다. 다시 로그인하세요.'

export function AuthProvider({ children }: { children: ReactNode }) {
  const { session: store } = usePlatform()
  const [session, setSession] = useState<StoredSession | null>(() => {
    const restored = parseSession(store.get(SESSION_KEY), Date.now())
    // 첫 렌더의 요청부터 토큰이 붙도록 여기서 바로 넣는다
    authToken.set(restored?.token ?? null)
    return restored
  })
  const [notice, setNotice] = useState<string | null>(null)

  const end = useCallback(
    (reason: string | null) => {
      store.set(SESSION_KEY, null)
      authToken.set(null)
      setSession(null)
      setNotice(reason)
    },
    [store],
  )

  // 서버가 토큰을 받지 않으면(401 COMMON_UNAUTHORIZED, WebSocket 4401) 다시 로그인하게 한다
  useEffect(() => {
    authToken.onExpired(() => end(EXPIRED_NOTICE))
    return () => authToken.onExpired(() => {})
  }, [end])

  // 서버보다 먼저 만료 시각에 맞춰 로그아웃한다. 만료 뒤 실시간 연결은 서버가 401 로 거부해 재연결만 되풀이된다
  useEffect(() => {
    if (!session) return
    const timer = setTimeout(
      () => end(EXPIRED_NOTICE),
      Math.max(0, Date.parse(session.expiresAt) - Date.now()),
    )
    return () => clearTimeout(timer)
  }, [session, end])

  const value = useMemo<AuthSession>(
    () => ({
      session,
      nurse: session?.nurse ?? null,
      notice,
      signIn(response) {
        const next = toSession(response)
        store.set(SESSION_KEY, JSON.stringify(next))
        authToken.set(next.token)
        setSession(next)
        setNotice(null)
      },
      signOut: () => end(null),
    }),
    [session, notice, store, end],
  )

  return <AuthContext value={value}>{children}</AuthContext>
}
