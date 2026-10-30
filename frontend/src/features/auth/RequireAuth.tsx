import { Navigate, Outlet, useLocation, useParams } from 'react-router'
import { useAuth } from './session.ts'

/** 로그인 전이면 /login 으로 보내고, 로그인 뒤 원래 주소로 돌아온다 */
export function RequireAuth() {
  const { session } = useAuth()
  const location = useLocation()
  const { wardId } = useParams()

  // ?demo=1 같은 쿼리도 로그인 뒤 그대로 돌려준다
  if (!session) {
    return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />
  }
  // 토큰은 한 병동 것이다. 다른 병동 실시간 연결은 서버가 403 으로 막으므로 내 병동으로 보낸다
  if (wardId !== undefined && wardId !== session.wardId) {
    return <Navigate to={wardPath(session.wardId) + location.search} replace />
  }
  return <Outlet />
}

/** / → 로그인한 간호사의 병동 */
export function MyWard() {
  const { session } = useAuth()
  return session && <Navigate to={wardPath(session.wardId)} replace />
}

const wardPath = (wardId: string) => `/wards/${encodeURIComponent(wardId)}`
