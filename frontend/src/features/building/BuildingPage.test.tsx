// 병원 건물 화면: 층 안내로 내 병동에 들어가고, 권한 없는 층은 안내만 한다. 3D 는 jsdom 에 WebGL 이 없어 그리지 않는다
import { fireEvent, screen, within } from '@testing-library/react'
import { expect, test } from 'vitest'
import { setupMockApp } from '../../test/mockApp.tsx'
import { FLOORS, HOME_FLOOR } from './building.ts'

const { renderApp } = setupMockApp()

test('건물 구성: 내 병동 층은 하나이고 2층 2병동이다', () => {
  expect(FLOORS.filter((f) => f.home)).toHaveLength(1)
  expect(HOME_FLOOR).toMatchObject({ level: 2, name: '2병동', kind: 'ward' })
  expect(FLOORS.map((f) => f.level)).toEqual([1, 2, 3, 4, 5])
})

test('층 안내는 위층부터 보이고 내 병동만 들어가기, 다른 병동은 권한 없음', async () => {
  renderApp('/', { signedIn: true })
  const nav = await screen.findByRole('navigation', { name: '층 안내' })
  const rows = within(nav).getAllByRole('button')
  expect(rows.map((r) => r.textContent?.slice(0, 2))).toEqual(['5F', '4F', '3F', '2F', '1F'])
  // 내 병동(2)과 시연 병동(3·4)은 들어갈 수 있다(눈에 보이는 '들어가기' 글자는 없고, 버튼 이름으로만)
  expect(within(nav).getAllByRole('button', { name: /들어가기$/ })).toHaveLength(3)
  expect(within(nav).queryAllByText('권한 없음')).toHaveLength(0)
  expect(within(nav).getAllByText('요양 병동')).toHaveLength(2)
  expect(screen.getByRole('heading', { name: 'NightinGALE 요양병원' })).toBeInTheDocument()
})

test('병동이 아닌 층을 누르면 안내만 하고 머문다', async () => {
  const { router } = renderApp('/', { signedIn: true })
  const nav = await screen.findByRole('navigation', { name: '층 안내' })
  fireEvent.click(within(nav).getByText('재활 · 검사'))

  expect(await screen.findByRole('status')).toHaveTextContent('재활 · 검사는 병동이 아닙니다.')
  expect(router.state.location.pathname).toBe('/')
})

test('시연 병동(3병동)은 같은 지도에 목 환자 4명을 보인다', async () => {
  const { router } = renderApp('/', { signedIn: true })
  fireEvent.click(await screen.findByRole('button', { name: '3F 3병동 들어가기' }))
  await expect
    .poll(() => router.state.location.pathname, { timeout: 3000 })
    .toBe('/demo-wards/demo-3')
  expect(await screen.findByRole('heading', { name: '3병동' })).toBeInTheDocument()
  for (const name of ['강춘자', '윤덕희', '오분이', '송명자']) {
    expect((await screen.findAllByText(name)).length).toBeGreaterThan(0)
  }
})

test('병동 화면의 홈 버튼으로 건물 화면에 돌아온다', async () => {
  const { router } = renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')
  expect(screen.getByRole('heading', { name: '2병동' })).toBeInTheDocument()

  fireEvent.click(screen.getByRole('button', { name: '홈' }))
  await screen.findByRole('navigation', { name: '층 안내' })
  expect(router.state.location.pathname).toBe('/')
})

test('로그인 전에는 건물 화면도 로그인으로 보낸다', async () => {
  const { router } = renderApp('/')
  await screen.findByLabelText('아이디')
  expect(router.state.location.pathname).toBe('/login')
})

test('병동 이름 옆 아래 꺾쇠로 다른 병동을 펼쳐 2병동 ↔ 3·4병동을 바로 옮긴다', async () => {
  const { router } = renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')
  fireEvent.click(screen.getByRole('button', { name: /병동$/, expanded: false }))
  const menu = screen.getByRole('menu', { name: '병동 이동' })
  expect(
    within(menu)
      .getAllByRole('menuitem')
      .map((b) => b.textContent?.slice(0, 2)),
  ).toEqual(['2F', '3F', '4F'])

  fireEvent.click(within(menu).getByRole('menuitem', { name: /4병동/ }))
  await expect.poll(() => router.state.location.pathname).toBe('/demo-wards/demo-4')
  expect(await screen.findByRole('heading', { name: '4병동' })).toBeInTheDocument()

  fireEvent.click(screen.getByRole('button', { name: /병동$/, expanded: false }))
  fireEvent.click(screen.getByRole('menuitem', { name: /2병동/ }))
  await expect.poll(() => router.state.location.pathname).toBe('/wards/1')
})

test('안내 문구 조사: 받침 있으면 은, 없으면 는', async () => {
  const { topic } = await import('./building.ts')
  expect(`외래${topic('외래')}`).toBe('외래는')
  expect(`재활 · 검사${topic('재활 · 검사')}`).toBe('재활 · 검사는')
  expect(`3병동${topic('3병동')}`).toBe('3병동은')
})
