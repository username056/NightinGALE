// 라우터·실시간 동기화·미처리 조회를 목 서버(MSW + 가짜 WebSocket)와 함께 끝까지 돌린다.
import { QueryClient } from '@tanstack/react-query'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { setupServer } from 'msw/node'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { afterAll, beforeAll, beforeEach, expect, test } from 'vitest'
import { SESSION_KEY } from '../features/auth/session.ts'
import { createHandlers } from '../mocks/handlers.ts'
import { createMockSocketFactory } from '../mocks/socket.ts'
import { MockWard } from '../mocks/ward.ts'
import { createFakePlatform } from '../platform/index.ts'
import { useWardStore } from '../realtime/index.ts'
import { AppProviders } from './AppProviders.tsx'
import { routes } from './routes.ts'

const server = setupServer()
let ward: MockWard

beforeAll(() => server.listen({ onUnhandledFrame: 'error' }))
afterAll(() => server.close())
beforeEach(() => {
  ward = new MockWard()
  server.resetHandlers(...createHandlers(ward))
  useWardStore.setState({ ward: null, status: 'stopped' })
})

function renderApp(path: string, { signedIn = false } = {}) {
  const platform = createFakePlatform()
  if (signedIn)
    platform.session.set(SESSION_KEY, JSON.stringify({ id: 'nurse-a', name: '간호사 A' }))
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(
    <AppProviders
      platform={platform}
      socketFactory={createMockSocketFactory(ward)}
      queryClient={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <RouterProvider router={router} />
    </AppProviders>,
  )
  return { router, platform }
}

test('로그인 전에는 로그인 화면으로 보낸다', async () => {
  const { router } = renderApp('/wards/1')
  expect(await screen.findByRole('button', { name: '로그인' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/login')
})

test('비밀번호가 틀리면 서버 오류 문구를 보여 준다', async () => {
  renderApp('/login')
  fireEvent.change(await screen.findByLabelText('아이디'), { target: { value: 'nurse-a' } })
  fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: 'wrong' } })
  fireEvent.click(screen.getByRole('button', { name: '로그인' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('아이디 또는 비밀번호가 맞지 않습니다')
})

test('로그인하면 원래 가려던 병동 화면으로 가고 실시간으로 붙는다', async () => {
  const { router, platform } = renderApp('/wards/1')
  fireEvent.change(await screen.findByLabelText('아이디'), { target: { value: 'nurse-a' } })
  fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: '1234' } })
  fireEvent.click(screen.getByRole('button', { name: '로그인' }))

  expect(await screen.findByRole('heading', { name: '3병동' })).toBeInTheDocument()
  expect(await screen.findByText('실시간')).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/wards/1')
  expect(platform.session.get(SESSION_KEY)).toContain('간호사 A')
})

test('병동 화면은 스냅샷의 환자와 미처리를 그린다', async () => {
  renderApp('/wards/1', { signedIn: true })

  const patients = await screen.findByRole('region', { name: '환자' })
  expect(within(patients).getByText('김OO')).toBeInTheDocument()
  expect(within(patients).getByText('이OO')).toBeInTheDocument()

  const pending = screen.getByRole('region', { name: '미처리' })
  expect(
    await within(pending).findByText('확인 필요 · "체위변경함" (2명 후보)'),
  ).toBeInTheDocument()
  expect(within(pending).getByText('초안 검토 대기 · 김OO')).toBeInTheDocument()
  expect(screen.getByText('열린 경보 없음')).toBeInTheDocument()
})

test('WebSocket 으로 온 경보가 배너와 미처리에 반영된다', async () => {
  renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')

  ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' })

  const banner = await screen.findByRole('alert')
  expect(banner).toHaveTextContent('낙상 의심')
  expect(banner).toHaveTextContent('305호 2번 침상')
  expect(banner).toHaveTextContent('수신 0대')
  expect(await screen.findByText('낙상 의심 확정 대기 · 김OO')).toBeInTheDocument()
  // 목은 1.5초 뒤 폰 2대 수신으로 바꾼다
  expect(await screen.findByText('수신 2대', {}, { timeout: 3000 })).toBeInTheDocument()

  ward.proximity({ nurseId: 'nurse-b', emrPatientId: 'p-kim' })
  expect(await screen.findByText('간호사 B 도착')).toBeInTheDocument()
})

test('근무 시작을 누르면 소리가 켜진다', async () => {
  const { platform } = renderApp('/wards/1', { signedIn: true })
  fireEvent.click(await screen.findByRole('button', { name: '근무 시작 · 소리 켜기' }))

  expect(await screen.findByText('소리 켜짐')).toBeInTheDocument()
  expect(platform.sound.isUnlocked()).toBe(true)
})

test('로그아웃하면 로그인 화면으로 간다', async () => {
  const { router } = renderApp('/wards/1', { signedIn: true })
  fireEvent.click(await screen.findByRole('button', { name: '로그아웃' }))

  expect(await screen.findByRole('button', { name: '로그인' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/login')
})
