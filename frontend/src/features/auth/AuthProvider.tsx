import { useMemo, useState, type ReactNode } from 'react'
import type { Nurse } from '../../api/types.ts'
import { usePlatform } from '../../platform/index.ts'
import { AuthContext, parseNurse, SESSION_KEY, type AuthSession } from './session.ts'

export function AuthProvider({ children }: { children: ReactNode }) {
  const { session } = usePlatform()
  const [nurse, setNurse] = useState<Nurse | null>(() => parseNurse(session.get(SESSION_KEY)))

  const value = useMemo<AuthSession>(
    () => ({
      nurse,
      signIn(next) {
        session.set(SESSION_KEY, JSON.stringify(next))
        setNurse(next)
      },
      signOut() {
        session.set(SESSION_KEY, null)
        setNurse(null)
      },
    }),
    [nurse, session],
  )

  return <AuthContext value={value}>{children}</AuthContext>
}
