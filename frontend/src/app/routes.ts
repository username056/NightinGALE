import { redirect, type RouteObject } from 'react-router'
import { LoginPage } from '../features/auth/LoginPage.tsx'
import { RequireAuth } from '../features/auth/RequireAuth.tsx'
import { BuildingPage } from '../features/building/BuildingPage.tsx'
import { DemoWardPage } from '../features/demo-ward/DemoWardPage.tsx'
import { WardPage } from '../features/ward/WardPage.tsx'

// /login, / (병원 건물), /wards/:wardId. 로그인하면 건물 화면에서 내 병동 층을 눌러 병동으로 들어간다
export const routes: RouteObject[] = [
  { path: '/login', Component: LoginPage },
  {
    Component: RequireAuth,
    children: [
      { path: '/', Component: BuildingPage },
      { path: '/wards/:wardId', Component: WardPage },
      // 시연용 병동(3·4병동, 목 환자)
      { path: '/demo-wards/:demoId', Component: DemoWardPage },
    ],
  },
  { path: '*', loader: () => redirect('/') },
]
