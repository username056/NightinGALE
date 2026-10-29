import { redirect, type RouteObject } from 'react-router'
import { config } from '../config.ts'
import { LoginPage } from '../features/auth/LoginPage.tsx'
import { RequireAuth } from '../features/auth/RequireAuth.tsx'
import { WardPage } from '../features/ward/WardPage.tsx'

// /login, /wards/:wardId 두 개(계획서 4절)
export const routes: RouteObject[] = [
  { path: '/', loader: () => redirect(`/wards/${encodeURIComponent(config.wardId)}`) },
  { path: '/login', Component: LoginPage },
  { Component: RequireAuth, children: [{ path: '/wards/:wardId', Component: WardPage }] },
  { path: '*', loader: () => redirect('/') },
]
