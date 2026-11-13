// 로그인 토큰(API-01)과 실시간 연결 보안(COM-02). 서버가 토큰을 받지 않으면 다시 로그인하게 한다.
import { fireEvent, screen } from '@testing-library/react'
import { expect, test } from 'vitest'
import { api } from '../../api/endpoints.ts'
import { setupMockApp } from '../../test/mockApp.tsx'
import { SESSION_KEY } from './session.ts'

const { ctx, renderApp } = setupMockApp()

const EXPIRED = '로그인이 만료되었습니다. 다시 로그인하세요.'

test('/ 는 병원 건물 화면이고, 내 병동 층을 누르면 내 병동으로, 다른 병동 주소는 내 병동으로 보낸다(쿼리는 유지)', async () => {
  const { router } = renderApp('/', { signedIn: true })
  fireEvent.click(await screen.findByRole('button', { name: '2F 2병동 들어가기' }))
  await screen.findByText('실시간')
  expect(router.state.location.pathname).toBe('/wards/1')

  await router.navigate('/wards/ward-9?view=0,90')
  await expect
    .poll(() => router.state.location.pathname + router.state.location.search)
    .toBe('/wards/1?view=0,90')
  await screen.findByText('실시간')
})

test('로그인하면 REST 요청에 토큰을 싣는다(/me 는 토큰이 없으면 401)', async () => {
  renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')
  await expect(api.me()).resolves.toMatchObject({ staffId: 'nurse-a', wardId: '1' })
})

test('연결 중 토큰이 만료되면(4401) 로그아웃하고 만료 안내를 보인다', async () => {
  const { router, platform } = renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')

  ctx.ward.expireTokens()

  expect(await screen.findByText(EXPIRED)).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/login')
  expect(platform.session.get(SESSION_KEY)).toBeNull()
})

test('서버가 모르는 토큰이면(서명 키 변경 등) 연결이 거부되고 /me 확인에서 401 을 받아 로그아웃한다', async () => {
  const { router } = renderApp('/wards/1', {
    session: (issued) => ({ ...issued, token: 'forged' }),
  })

  expect(await screen.findByText(EXPIRED)).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/login')
})

test('만료 시각이 되면 서버보다 먼저 로그아웃한다', async () => {
  renderApp('/wards/1', {
    session: (issued) => ({ ...issued, expiresAt: new Date(Date.now() + 300).toISOString() }),
  })
  await screen.findByText('실시간')

  expect(await screen.findByText(EXPIRED, {}, { timeout: 2000 })).toBeInTheDocument()
})

test('이미 만료된 세션은 처음부터 버리고 로그인 화면을 보인다', async () => {
  const { router } = renderApp('/wards/1', {
    session: (issued) => ({ ...issued, expiresAt: '2000-01-01T00:00:00Z' }),
  })
  expect(await screen.findByRole('button', { name: '로그인' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/login')
  // 스스로 만료를 알아챈 경우가 아니라 처음부터 로그인이 없던 것이다
  expect(screen.queryByText(EXPIRED)).not.toBeInTheDocument()
})
