import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { useState, type ReactNode } from 'react'
import { AuthProvider } from '../features/auth/AuthProvider.tsx'
import { PlatformProvider, type Platform } from '../platform/index.ts'
import { SocketFactoryContext, type SocketFactory } from '../realtime/index.ts'

export interface AppServices {
  platform: Platform
  socketFactory: SocketFactory
  queryClient?: QueryClient
}

function createQueryClient() {
  // 실시간 갱신은 WebSocket 이 알려 준다. 창 포커스마다 다시 부르지 않는다.
  return new QueryClient({
    defaultOptions: { queries: { refetchOnWindowFocus: false, retry: 1 } },
  })
}

export function AppProviders({
  platform,
  socketFactory,
  queryClient,
  children,
}: AppServices & { children: ReactNode }) {
  const [client] = useState(() => queryClient ?? createQueryClient())
  return (
    <QueryClientProvider client={client}>
      <PlatformProvider platform={platform}>
        <SocketFactoryContext value={socketFactory}>
          <AuthProvider>{children}</AuthProvider>
        </SocketFactoryContext>
      </PlatformProvider>
    </QueryClientProvider>
  )
}
