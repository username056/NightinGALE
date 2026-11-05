// 목 경보가 배너·경보음에 뜨고 수신 수·도착·"전달 안 됨"이 바뀐다(FE-09, 385 완료 기준).
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { expect, test } from 'vitest'
import type { FakeOptions } from '../../platform/index.ts'
import { setupMockApp } from '../../test/mockApp.tsx'

const { ctx, renderApp } = setupMockApp()

async function openWard(platform?: FakeOptions) {
  const app = renderApp('/wards/1', { signedIn: true, platform })
  await screen.findByText('실시간')
  return { ...app, region: screen.getByRole('region', { name: '경보' }) }
}

test('배너는 종류·환자·위치·근거·시각·수신 수·도착 대기를 보여 주고 종류별 색을 쓴다', async () => {
  const { region } = await openWard()
  ctx.ward.createEvent({ kind: 'exit_approach', emrPatientId: 'p-park' })

  const banner = await within(region).findByRole('alert')
  expect(banner).toHaveAttribute('data-kind', 'exit_approach')
  expect(banner).toHaveTextContent('이탈 접근')
  expect(banner).toHaveTextContent('박OO · 305호 1번 침상')
  expect(banner).toHaveTextContent('출입문 3m 안 접근')
  expect(banner).toHaveTextContent(/\d{2}:\d{2} \(방금\)/)
  expect(banner).toHaveTextContent('수신 0대')
  expect(banner).toHaveTextContent('도착 대기')

  expect(await within(banner).findByText('수신 2대', {}, { timeout: 3000 })).toBeInTheDocument()
  ctx.ward.proximity({ nurseId: 'nurse-a', emrPatientId: 'p-park' })
  expect(await within(banner).findByText(/^간호사 A 도착 · \d{2}:\d{2}$/)).toBeInTheDocument()
})

test('아무 폰도 받지 못하면 전달 안 됨을 보인다', async () => {
  const { region } = await openWard()
  ctx.ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim', deliver: false })

  const banner = await within(region).findByRole('alert')
  expect(await within(banner).findByText('전달 안 됨', {}, { timeout: 3000 })).toBeInTheDocument()
  expect(within(banner).queryByText(/수신/)).not.toBeInTheDocument()
})

test('여러 건이면 같은 우선순위에서는 최신 1건과 외 n건, 누르면 나머지를 펼친다', async () => {
  const { region } = await openWard()
  ctx.ward.createEvent({ kind: 'exit_approach', emrPatientId: 'p-kim' })
  await within(region).findByRole('alert')
  // 발생 시각 정렬이 갈리도록 다음 경보는 조금 뒤에
  await new Promise((r) => setTimeout(r, 1100))
  ctx.ward.createEvent({ kind: 'exit_approach', emrPatientId: 'p-lee' })

  const more = await within(region).findByRole('button', { name: '외 1건' })
  expect(within(region).getByRole('alert')).toHaveTextContent('이OO')
  fireEvent.click(more)

  const others = within(region).getByRole('list', { name: '다른 열린 경보' })
  expect(others).toHaveTextContent('이탈 접근')
  expect(others).toHaveTextContent('김OO')
  expect(more).toHaveAttribute('aria-expanded', 'true')
})

test('우선순위가 높은 경보가 나중 경보보다 먼저 보이고, 우선순위 표시등을 단다', async () => {
  const { region } = await openWard()
  ctx.ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' })
  await within(region).findByRole('alert')
  await new Promise((r) => setTimeout(r, 1100))
  ctx.ward.createEvent({ kind: 'pattern_change', emrPatientId: 'p-lee' })
  await within(region).findByRole('button', { name: '외 1건' })

  const banner = within(region).getByRole('alert')
  expect(banner).toHaveTextContent('김OO')
  expect(banner).toHaveAttribute('data-priority', 'high')
  expect(within(banner).getByText('높음')).toHaveAttribute('data-priority', 'high')
})

test('소리가 잠겨 있으면 배너에 소리 꺼짐을 보이고 울리지 않는다', async () => {
  const { region, platform } = await openWard()
  ctx.ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' })

  const banner = await within(region).findByRole('alert')
  expect(within(banner).getByText('소리 꺼짐')).toBeInTheDocument()
  expect(platform.played).toEqual([])

  fireEvent.click(screen.getByRole('button', { name: '근무 시작 · 소리 켜기' }))
  await waitFor(() => expect(within(banner).queryByText('소리 꺼짐')).not.toBeInTheDocument())
})

test('새 경보만 울리고, 화면을 열 때 이미 있던 경보는 울리지 않는다', async () => {
  ctx.ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' })
  const { region, platform } = await openWard({ soundUnlocked: true, notifyPermission: 'granted' })
  await within(region).findByRole('alert')
  expect(platform.played).toEqual([])

  ctx.ward.createEvent({ kind: 'exit_approach', emrPatientId: 'p-park' })
  await waitFor(() => expect(platform.played).toEqual(['alarm']))
  expect(platform.notified).toEqual([{ title: '이탈 접근 · 박OO', body: '305호 1번 침상' }])

  ctx.ward.createEvent({ kind: 'pattern_change', emrPatientId: 'p-lee' })
  await waitFor(() => expect(platform.played).toEqual(['alarm', 'chime']))
})

test('경보가 없으면 감시 상태로 정상인지 보이고, 감시 안 된 환자는 이름을 쓴다', async () => {
  const { region } = await openWard()
  expect(region).toHaveTextContent('열린 경보 없음')
  expect(region).toHaveTextContent('전원 감시 중 · 3명')

  ctx.ward.setMonitoring({ emrPatientId: 'p-park', reason: 'position_unknown' })
  expect(await within(region).findByText('감시 중 2/3명 · 감시 안 됨 박OO')).toBeInTheDocument()
})
