// 라우터·실시간 동기화·미처리 조회를 목 서버(MSW + 가짜 WebSocket)와 함께 끝까지 돌린다.
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { expect, test } from 'vitest'
import { SESSION_KEY } from '../features/auth/session.ts'
import { setupMockApp } from '../test/mockApp.tsx'

const { ctx, renderApp } = setupMockApp()

test('로그인 전에는 로그인 화면으로 보낸다', async () => {
  const { router } = renderApp('/wards/1')
  expect(await screen.findByRole('button', { name: '로그인' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/login')
})

test('비밀번호가 틀리면 서버 오류 문구를 보여 준다', async () => {
  renderApp('/login')
  fireEvent.change(await screen.findByLabelText('아이디'), { target: { value: 'nurse01' } })
  fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: 'wrong' } })
  fireEvent.click(screen.getByRole('button', { name: '로그인' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('아이디 또는 비밀번호가 틀렸습니다.')
})

test('로그인하면 원래 가려던 병동 화면으로 가고 실시간으로 붙는다', async () => {
  const { router, platform } = renderApp('/wards/1')
  fireEvent.change(await screen.findByLabelText('아이디'), { target: { value: 'nurse01' } })
  fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: 'demo1234' } })
  fireEvent.click(screen.getByRole('button', { name: '로그인' }))

  expect(await screen.findByRole('heading', { name: '2병동' })).toBeInTheDocument()
  expect(await screen.findByText('실시간')).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/wards/1')
  expect(platform.session.get(SESSION_KEY)).toContain('간호사 A')
})

test('병동 화면은 스냅샷의 환자와 미처리를 그린다', async () => {
  renderApp('/wards/1', { signedIn: true })

  const patients = await screen.findByRole('region', { name: '환자' })
  expect(within(patients).getByText('김영자')).toBeInTheDocument()
  expect(within(patients).getByText('이순자')).toBeInTheDocument()

  const pending = screen.getByRole('region', { name: '미처리' })
  expect(await within(pending).findByText('"체위변경함"')).toBeInTheDocument()
  expect(within(pending).getByText('김영자 · 305호 2번 침상')).toBeInTheDocument()
  // 아무 경보도 없으면 경보 카드를 띄우지 않는다
  expect(screen.queryByText('열린 경보 없음')).not.toBeInTheDocument()
})

test('WebSocket 으로 온 경보가 배너와 미처리에 반영된다', async () => {
  renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')

  ctx.ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' })

  const banner = await screen.findByRole('alert')
  expect(banner).toHaveTextContent('낙상 의심')
  expect(banner).toHaveTextContent('305호 2번 침상')
  // 현장 확인 전 경보는 미처리에 보이지만 열 수 없다(현장 확인은 앱이 한다)
  const item = await screen.findByRole('button', { name: /낙상 의심 · 김영자/ })
  expect(item).toBeDisabled()
  expect(item).toHaveTextContent('현장 확인 전')

  // 낙상 경보에 간호사가 도착하면 대응 중이라 배너에서 빠지고 환자 카드에 후속 기록 대기로 남는다
  ctx.ward.proximity({ nurseId: 'nurse-b', emrPatientId: 'p-kim' })
  expect(await screen.findByText(/간호사 B 도착 · 후속 기록 대기/)).toBeInTheDocument()
  await waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument())
})

test('화면을 처음 누르면 소리가 켜진다(근무 시작 버튼 없음)', async () => {
  const { platform } = renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')
  expect(screen.queryByRole('button', { name: /근무 시작/ })).not.toBeInTheDocument()
  expect(platform.sound.isUnlocked()).toBe(false)

  fireEvent.pointerDown(screen.getByText('실시간'))
  await waitFor(() => expect(platform.sound.isUnlocked()).toBe(true))
})

test('로그아웃하면 로그인 화면으로 간다', async () => {
  const { router } = renderApp('/wards/1', { signedIn: true })
  fireEvent.click(await screen.findByRole('button', { name: '로그아웃' }))

  expect(await screen.findByRole('button', { name: '로그인' })).toBeInTheDocument()
  expect(router.state.location.pathname).toBe('/login')
})

test('미처리·환자는 상단 바 버튼으로 하나씩 펼치고 닫는다', async () => {
  renderApp('/wards/1', { signedIn: true })
  const pendingButton = await screen.findByRole('button', { name: /^미처리\d/ })
  const patientButton = screen.getByRole('button', { name: /^환자\d/ })
  expect(pendingButton).toHaveAttribute('aria-expanded', 'false')

  fireEvent.click(pendingButton)
  expect(pendingButton).toHaveAttribute('aria-expanded', 'true')
  fireEvent.click(patientButton)
  expect(pendingButton).toHaveAttribute('aria-expanded', 'false')
  expect(patientButton).toHaveAttribute('aria-expanded', 'true')

  fireEvent.click(screen.getByRole('button', { name: '환자 닫기' }))
  expect(patientButton).toHaveAttribute('aria-expanded', 'false')
})

test('알림은 경보 이력(열림·종료 포함)을 최신순으로 보이고, 오른쪽 버튼은 환자·미처리·알림 순이다', async () => {
  ctx.ward.createEvent({ kind: 'exit_approach', emrPatientId: 'p-park' })
  renderApp('/wards/1', { signedIn: true })
  const dock = await screen.findByRole('group', { name: '병동 목록' })
  expect(
    within(dock)
      .getAllByRole('button')
      .map((b) => b.textContent?.replace(/\d+$/, '')),
  ).toEqual(['환자', '미처리', '알림'])

  fireEvent.click(within(dock).getByRole('button', { name: /^알림/ }))
  const history = await screen.findByRole('list', { name: '경보 이력' })
  expect(within(history).getByText('이탈 접근')).toBeInTheDocument()
  expect(within(history).getByText('대응 전')).toBeInTheDocument()
})

test('환자 목록에서 환자를 누르면 서랍이 그 환자의 EMR(환자 정보·간호기록)로 바뀌고, ← 목록으로 돌아가거나 닫을 수 있다', async () => {
  renderApp('/wards/1', { signedIn: true })
  const patients = await screen.findByRole('region', { name: '환자' })
  fireEvent.click(screen.getByRole('button', { name: /^환자\d/ }))
  fireEvent.click(within(patients).getByText('김영자'))

  const emr = await screen.findByRole('region', { name: '환자 EMR' })
  expect(within(emr).getByRole('heading', { name: /김영자 · EMR/ })).toBeInTheDocument()

  // ← 목록: EMR 만 닫고 환자 목록으로 돌아간다
  fireEvent.click(within(emr).getByRole('button', { name: '환자 목록으로' }))
  expect(screen.queryByRole('region', { name: '환자 EMR' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: /^환자\d/ })).toHaveAttribute('aria-expanded', 'true')

  fireEvent.click(within(patients).getByText('김영자'))
  fireEvent.click(
    within(await screen.findByRole('region', { name: '환자 EMR' })).getByRole('button', {
      name: 'EMR 닫기',
    }),
  )
  // × 는 서랍을 닫는다. 밀려 들어가는 동안(0.32초)은 그대로 두었다가 사라진다
  await waitFor(() =>
    expect(screen.queryByRole('region', { name: '환자 EMR' })).not.toBeInTheDocument(),
  )
  expect(screen.getByRole('button', { name: /^환자\d/ })).toHaveAttribute('aria-expanded', 'false')
})

test('EMR 간호기록의 알림을 누르면 그 환자의 경보 이력만 보인다', async () => {
  ctx.ward.createEvent({ kind: 'exit_approach', emrPatientId: 'p-kim' })
  ctx.ward.createEvent({ kind: 'exit_approach', emrPatientId: 'p-park' })
  renderApp('/wards/1', { signedIn: true })
  const patients = await screen.findByRole('region', { name: '환자' })
  fireEvent.click(within(patients).getByText('김영자'))
  const emr = await screen.findByRole('region', { name: '환자 EMR' })

  fireEvent.click(within(emr).getByRole('button', { name: '알림' }))
  const history = await within(emr).findByRole('list', { name: '환자 경보 이력' })
  const items = within(history).getAllByRole('listitem')
  expect(items).toHaveLength(1)
  expect(items[0]).toHaveTextContent('김영자')
  expect(items[0]).toHaveTextContent('이탈 접근')
  // 발생 시각은 날짜까지(서울)
  expect(within(items[0]).getByRole('time')).toHaveTextContent(/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}$/)
})

test('EMR 은 오른쪽 상자를 닫거나 미처리·알림으로 바꾸면 같이 닫힌다', async () => {
  renderApp('/wards/1', { signedIn: true })
  const patients = await screen.findByRole('region', { name: '환자' })
  fireEvent.click(within(patients).getByText('김영자'))
  await screen.findByRole('region', { name: '환자 EMR' })

  // 미처리로 바꾸면 EMR 이 닫힌다
  fireEvent.click(screen.getByRole('button', { name: /^미처리\d/ }))
  await waitFor(() =>
    expect(screen.queryByRole('region', { name: '환자 EMR' })).not.toBeInTheDocument(),
  )

  // 다시 환자에서 열고, 오른쪽 상자 × 로 닫으면 EMR 도 닫힌다
  fireEvent.click(screen.getByRole('button', { name: /^환자\d/ }))
  fireEvent.click(within(patients).getByText('김영자'))
  await screen.findByRole('region', { name: '환자 EMR' })
  fireEvent.click(screen.getByRole('button', { name: '환자 닫기' }))
  // 서랍이 밀려 들어간 뒤(0.32초) 사라진다
  await waitFor(() =>
    expect(screen.queryByRole('region', { name: '환자 EMR' })).not.toBeInTheDocument(),
  )
})
