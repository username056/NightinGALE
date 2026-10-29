import { Navigate, Outlet, useLocation } from 'react-router'
import { useAuth } from './session.ts'

/** 로그인 전이면 /login 으로 보내고, 로그인 뒤 원래 주소로 돌아온다 */
export function RequireAuth() {
  const { nurse } = useAuth()
  const location = useLocation()
  if (!nurse) return <Navigate to="/login" replace state={{ from: location.pathname }} />
  return <Outlet />
}
