// 환자 EMR 화면(FNR-04): Mock EMR 환자 화면처럼 위에 환자 정보, 아래에 간호기록.
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, within } from '@testing-library/react'
import { setupServer } from 'msw/node'
import { afterAll, beforeAll, beforeEach, expect, test } from 'vitest'
import { createHandlers } from '../../mocks/handlers.ts'
import { MockWard } from '../../mocks/ward.ts'
import { EmrPatientView } from './EmrPatientView.tsx'

const NOW = Date.parse('2026-10-28T12:40:00Z')

const server = setupServer()
let ward: MockWard

beforeAll(() => server.listen({ onUnhandledFrame: 'error' }))
afterAll(() => server.close())
beforeEach(() => {
  ward = new MockWard(() => NOW)
  server.resetHandlers(...createHandlers(ward))
})

function renderView(emrPatientId: string) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <EmrPatientView emrPatientId={emrPatientId} />
    </QueryClientProvider>,
  )
  return {
    info: screen.getByRole('region', { name: '환자 정보' }),
    records: screen.getByRole('region', { name: '간호기록' }),
  }
}

/** 환자 정보 항목을 [이름표, 값] 으로 */
async function itemsOf(info: HTMLElement) {
  const terms = await within(info).findAllByRole('term')
  return terms.map((dt) => [dt.textContent, dt.nextElementSibling?.textContent])
}

test('환자 정보는 Mock EMR 화면과 같은 항목을 보이고, 아래에 간호기록이 온다', async () => {
  const { info, records } = renderView('p-park')

  expect(await itemsOf(info)).toEqual([
    ['환자 ID', 'p-park'],
    ['이름', '박OO'],
    ['생년월일', '1944-11-02'],
    ['성별', '남'],
    ['진단', '뇌경색 후유증'],
    ['입원일', '2026-08-20'],
    ['병실·침상', '305호 1번'],
    ['낙상 고위험', '예'],
    ['상태', '입원'],
  ])
  expect(within(records).getByText('간호기록')).toBeInTheDocument()
  expect(await within(records).findByText('2건')).toBeInTheDocument()
  // 환자 정보가 간호기록보다 위에 있다
  expect(info.compareDocumentPosition(records) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
})

test('EMR 이 응답하지 않으면 마지막으로 읽은 정보라고 알린다', async () => {
  // 서버는 EMR 이 응답하지 않으면 마지막 명단으로 답하고 emrStale 을 싣는다
  ward.emrStale = true
  const { info } = renderView('p-kim')

  expect(await within(info).findByText(/EMR 이 응답하지 않아 .*에 읽은 정보입니다/)).toBeVisible()
})

test('EMR 명단에 없는 환자는 환자 정보·간호기록 모두 이유를 보인다', async () => {
  const { info, records } = renderView('p-nobody')

  expect(await within(info).findByRole('alert')).toHaveTextContent(
    'EMR 환자 명단에 없는 환자입니다.',
  )
  expect(await within(records).findByRole('alert')).toHaveTextContent(
    'EMR 환자 명단에 없는 환자입니다.',
  )
})
