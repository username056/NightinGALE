// 환자 카드와 지도 연동(FE-10).
import { fireEvent, screen, within } from '@testing-library/react'
import { expect, test } from 'vitest'
import { setupMockApp } from '../../test/mockApp.tsx'

const { ctx, renderApp } = setupMockApp()

async function openWard() {
  renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')
  return {
    cards: screen.getByRole('list', { name: '환자 목록' }),
    markers: screen.getByLabelText('환자 위치'),
  }
}

const card = (cards: HTMLElement, name: string) =>
  within(cards).getByRole('button', { name: new RegExp(`^${name}`) })
const marker = (markers: HTMLElement, name: string) =>
  within(markers).getByRole('button', { name: new RegExp(`^${name}`) })

test('카드는 이름·병실·침상·낙상 고위험·위치·마지막 방문을 보여 준다', async () => {
  const { cards } = await openWard()
  const kim = card(cards, '김OO')

  expect(kim).toHaveTextContent('305호 2번 침상')
  expect(kim).toHaveTextContent('낙상 고위험')
  expect(kim).toHaveTextContent('위치: 305호')
  expect(kim).toHaveTextContent('마지막 방문: 간호사 A · 12분 전')
  expect(card(cards, '이OO')).not.toHaveTextContent('낙상 고위험')
})

test('경보가 열리면 그 환자가 위로 오고 카드·마커에 경보 종류가 보인다', async () => {
  const { cards, markers } = await openWard()
  expect(within(cards).getAllByRole('button')[0]).toHaveTextContent('김OO')

  ctx.ward.createEvent({ kind: 'exit_approach', emrPatientId: 'p-lee' })

  const lee = await within(cards).findByRole('button', { name: /^이OO.*이탈 접근/ })
  expect(within(cards).getAllByRole('button')[0]).toBe(lee)
  expect(lee).toHaveAttribute('data-alert', 'exit_approach')
  expect(lee).toHaveTextContent(/이탈 접근 \d{2}:\d{2} · 도착 대기/)
  // 이탈 접근은 사각형 마커. 색을 못 구분해도 종류가 보인다
  expect(marker(markers, '이OO')).toHaveAttribute('data-alert', 'exit_approach')
  expect(marker(markers, '이OO').querySelector('path')).toBeInTheDocument()
  expect(marker(markers, '김OO')).not.toHaveAttribute('data-alert')
})

test('감시 안 됨이 되면 카드에 이유를 보이고, 되돌아오면 지운다', async () => {
  const { cards } = await openWard()
  expect(card(cards, '이OO')).not.toHaveTextContent('감시 안 됨')

  ctx.ward.setMonitoring({ emrPatientId: 'p-lee', reason: 'tag_unlinked' })
  await within(cards).findByText(/^감시 안 됨 · 태그 미연결/)
  expect(card(cards, '이OO')).toHaveAttribute('data-unmonitored')

  ctx.ward.setMonitoring({ emrPatientId: 'p-lee', reason: null })
  await expect.poll(() => card(cards, '이OO').textContent).not.toContain('감시 안 됨')
})

test('EMR 이 바뀌면(patient.changed) 환자 목록을 다시 불러 카드에 반영한다', async () => {
  const { cards } = await openWard()
  expect(card(cards, '이OO')).not.toHaveTextContent('낙상 고위험')

  ctx.ward.changePatient({ emrPatientId: 'p-lee', bedLabel: '2번 침상', fallHighRisk: true })

  await expect.poll(() => card(cards, '이OO').textContent).toContain('307호 2번 침상')
  expect(card(cards, '이OO')).toHaveTextContent('낙상 고위험')
})

test('카드를 누르면 마커도, 마커를 누르면 카드도 강조되고 다시 누르면 풀린다', async () => {
  const { cards, markers } = await openWard()

  fireEvent.click(card(cards, '김OO'))
  expect(card(cards, '김OO')).toHaveAttribute('aria-pressed', 'true')
  expect(marker(markers, '김OO')).toHaveAttribute('aria-pressed', 'true')

  fireEvent.click(marker(markers, '이OO'))
  expect(card(cards, '이OO')).toHaveAttribute('aria-pressed', 'true')
  expect(card(cards, '김OO')).toHaveAttribute('aria-pressed', 'false')

  fireEvent.keyDown(marker(markers, '이OO'), { key: 'Enter' })
  expect(card(cards, '이OO')).toHaveAttribute('aria-pressed', 'false')
  expect(marker(markers, '이OO')).toHaveAttribute('aria-pressed', 'false')
})
