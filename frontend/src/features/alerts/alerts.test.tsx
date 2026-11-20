// 목 경보가 배너·경보음에 뜨고 도착·현장 확인이 바뀐다(FE-09, 385 완료 기준). 목 경보는 서버 payload 와 같은 모양이다.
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

test('배너는 종류·환자·위치·시각·도착 대기를 보여 주고 종류별 색을 쓴다', async () => {
  const { region } = await openWard()
  ctx.ward.createEvent({ kind: 'exit_approach', emrPatientId: 'p-park' })

  const banner = await within(region).findByRole('alert')
  expect(banner).toHaveAttribute('data-kind', 'exit_approach')
  expect(banner).toHaveTextContent('이탈 접근')
  expect(banner).toHaveTextContent('박정숙 · 305호 1번 침상')
  expect(banner).toHaveTextContent(/\d{2}:\d{2} \(방금\)/)
  expect(banner).toHaveTextContent('도착 대기')
  // 서버는 수신 폰 수를 보내지 않는다
  expect(banner).not.toHaveTextContent(/수신/)

  ctx.ward.proximity({ nurseId: 'nurse-a', emrPatientId: 'p-park' })
  expect(await within(banner).findByText(/^간호사 A 도착 · \d{2}:\d{2}$/)).toBeInTheDocument()
})

test('낙상 경보는 넘어진 곳을 먼저 보이고, 배정 병실과 다르면 괄호로 같이 보인다', async () => {
  const { region } = await openWard()
  ctx.ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-park', zoneId: 'toilet' })

  const banner = await within(region).findByRole('alert')
  expect(banner).toHaveTextContent('박정숙 · 화장실 (305호 1번 침상 환자)')
})

test('간호사가 도착한 낙상 경보는 배너에서 빠지고 환자 카드에 후속 기록 대기로 남는다', async () => {
  const { region } = await openWard()
  ctx.ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' })
  await within(region).findByRole('alert')

  // 앱에 낙상 맞음이 없어 경보는 OPEN 이지만, 도착하면 대응 중으로 본다
  ctx.ward.proximity({ nurseId: 'nurse-b', emrPatientId: 'p-kim' })
  await waitFor(() => expect(within(region).queryByRole('alert')).not.toBeInTheDocument(), {
    timeout: 3000,
  })
  // 대응할 경보가 없으니 경보 카드도 없다(후속 기록 대기 카드는 두지 않는다)
  expect(region).toBeEmptyDOMElement()

  const list = screen.getByRole('list', { name: '환자 목록' })
  const card = within(list).getByRole('button', { name: /^김영자/ })
  expect(card).toHaveTextContent('간호사 B 도착 · 후속 기록 대기')
  expect(card).toHaveAttribute('data-followup')
})

test('패턴 변화 경보는 서버 판정 문구를 근거로 보인다', async () => {
  const { region } = await openWard()
  ctx.ward.createEvent({ kind: 'pattern_change', emrPatientId: 'p-lee' })

  const banner = await within(region).findByRole('alert')
  expect(banner).toHaveTextContent('보행 속도 0.92 → 0.71 m/s, 3일째')
})

test('여러 건이면 같은 우선순위에서는 최신 1건과 외 n건, 누르면 나머지를 펼친다', async () => {
  const { region } = await openWard()
  ctx.ward.createEvent({ kind: 'exit_approach', emrPatientId: 'p-kim' })
  await within(region).findByRole('alert')
  // 발생 시각 정렬이 갈리도록 다음 경보는 조금 뒤에
  await new Promise((r) => setTimeout(r, 1100))
  ctx.ward.createEvent({ kind: 'exit_approach', emrPatientId: 'p-lee' })

  const more = await within(region).findByRole('button', { name: '외 1건' })
  expect(within(region).getByRole('alert')).toHaveTextContent('이순자')
  fireEvent.click(more)

  const others = within(region).getByRole('list', { name: '다른 열린 경보' })
  expect(others).toHaveTextContent('이탈 접근')
  expect(others).toHaveTextContent('김영자')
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
  expect(banner).toHaveTextContent('김영자')
  expect(banner).toHaveAttribute('data-priority', 'high')
  expect(within(banner).getByText('높음')).toHaveAttribute('data-priority', 'high')
})

test('소리가 잠겨 있으면 배너에 소리 꺼짐을 보이고 울리지 않는다', async () => {
  const { region, platform } = await openWard()
  ctx.ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' })

  const banner = await within(region).findByRole('alert')
  expect(within(banner).getByText('소리 꺼짐')).toBeInTheDocument()
  expect(platform.played).toEqual([])

  // 화면을 처음 누르면 경보음이 켜진다
  fireEvent.pointerDown(banner)
  await waitFor(() => expect(within(banner).queryByText('소리 꺼짐')).not.toBeInTheDocument())
})

test('새 경보만 울리고, 화면을 열 때 이미 있던 경보는 울리지 않는다', async () => {
  ctx.ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' })
  const { region, platform } = await openWard({ soundUnlocked: true, notifyPermission: 'granted' })
  await within(region).findByRole('alert')
  expect(platform.played).toEqual([])

  ctx.ward.createEvent({ kind: 'exit_approach', emrPatientId: 'p-park' })
  await waitFor(() => expect(platform.played).toEqual(['alarm']))
  expect(platform.notified).toEqual([{ title: '이탈 접근 · 박정숙', body: '305호 1번 침상' }])

  ctx.ward.createEvent({ kind: 'pattern_change', emrPatientId: 'p-lee' })
  await waitFor(() => expect(platform.played).toEqual(['alarm', 'chime']))
})

test('대응할 경보가 없으면 경보 카드를 띄우지 않는다(감시 안 된 환자가 있어도)', async () => {
  const { region } = await openWard()
  expect(region).toBeEmptyDOMElement()

  ctx.ward.setMonitoring({ emrPatientId: 'p-park', reason: 'position_unknown' })
  ctx.ward.createEvent({ kind: 'exit_approach', emrPatientId: 'p-park' })
  await within(region).findByRole('alert')
})
