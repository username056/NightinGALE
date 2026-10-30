import { redirect, type RouteObject } from 'react-router'
import { LoginPage } from '../features/auth/LoginPage.tsx'
import { MyWard, RequireAuth } from '../features/auth/RequireAuth.tsx'
import { WardPage } from '../features/ward/WardPage.tsx'

// /login, /wards/:wardId 두 개(계획서 4절). / 는 로그인한 간호사의 병동으로 보낸다
export const routes: RouteObject[] = [
  { path: '/login', Component: LoginPage },
  {
    Component: RequireAuth,
    children: [
      { path: '/', Component: MyWard },
      { path: '/wards/:wardId', Component: WardPage },
    ],
  },
  { path: '*', loader: () => redirect('/') },
]
