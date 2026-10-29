import { createContext, useContext } from 'react'
import type { Nurse } from '../../api/types.ts'

// 공용 PC 간이 로그인(계획서 2절 1번). 탭을 닫으면 풀린다.
export const SESSION_KEY = 'nightingale.nurse'

export interface AuthSession {
  nurse: Nurse | null
  signIn(nurse: Nurse): void
  signOut(): void
}

export const AuthContext = createContext<AuthSession | null>(null)

export function useAuth(): AuthSession {
  const session = useContext(AuthContext)
  if (!session) throw new Error('AuthProvider 안에서만 쓸 수 있습니다')
  return session
}

export function parseNurse(value: string | null): Nurse | null {
  if (!value) return null
  try {
    const nurse = JSON.parse(value) as Partial<Nurse>
    return typeof nurse.id === 'string' && typeof nurse.name === 'string'
      ? { id: nurse.id, name: nurse.name }
      : null
  } catch {
    return null
  }
}
