// 앱 전체를 목 서버(MSW + 가짜 WebSocket)와 함께 띄우는 통합 테스트 도우미.
import { QueryClient } from '@tanstack/react-query'
import { render } from '@testing-library/react'
import { setupServer } from 'msw/node'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterAll, beforeAll, beforeEach } from 'vitest'
import { AppProviders } from '../app/AppProviders.tsx'
import { routes } from '../app/routes.ts'
import { SESSION_KEY, toSession, type StoredSession } from '../features/auth/session.ts'
import { createHandlers } from '../mocks/handlers.ts'
import { createMockSocketFactory } from '../mocks/socket.ts'
import { MockWard } from '../mocks/ward.ts'
import { createFakePlatform, type FakeOptions } from '../platform/index.ts'
import { useWardStore } from '../realtime/index.ts'

/** 테스트 파일 맨 위에서 부른다. 테스트마다 새 MockWard 를 만든다 */
export function setupMockApp() {
  const server = setupServer()
  const ctx = { ward: new MockWard() }

  beforeAll(() => server.listen({ onUnhandledFrame: 'error' }))
  afterAll(() => server.close())
  beforeEach(() => {
    ctx.ward = new MockWard()
    server.resetHandlers(...createHandlers(ctx.ward))
    useWardStore.setState({ ward: null, status: 'stopped' })
  })

  function renderApp(
    path: string,
    {
      signedIn = false,
      session,
      platform: platformOptions,
    }: {
      signedIn?: boolean
      /** 세션을 직접 넣을 때(만료 임박·위조 토큰 등) */
      session?: (issued: StoredSession) => StoredSession
      platform?: FakeOptions
    } = {},
  ) {
    const platform = createFakePlatform(platformOptions)
    // 목에서 실제로 로그인해 받은 토큰을 세션에 넣는다. 이후 요청·연결이 이 토큰을 싣는다
    if (signedIn || session) {
      const issued = toSession(ctx.ward.login({ loginId: 'nurse01', password: 'demo1234' })!)
      platform.session.set(SESSION_KEY, JSON.stringify(session ? session(issued) : issued))
    }
    const router = createMemoryRouter(routes, { initialEntries: [path] })
    render(
      <AppProviders
        platform={platform}
        socketFactory={createMockSocketFactory(ctx.ward)}
        queryClient={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
      >
        <RouterProvider router={router} />
      </AppProviders>,
    )
    return { router, platform }
  }

  return { ctx, renderApp }
}
