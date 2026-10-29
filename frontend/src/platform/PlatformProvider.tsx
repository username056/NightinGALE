import type { ReactNode } from 'react'
import { PlatformContext } from './context.ts'
import type { Platform } from './types.ts'

export function PlatformProvider({
  platform,
  children,
}: {
  platform: Platform
  children: ReactNode
}) {
  return <PlatformContext value={platform}>{children}</PlatformContext>
}
