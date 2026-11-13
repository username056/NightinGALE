// 환자 EMR 간호기록(FNR-02). 목 서버(MSW)의 간호기록 API 를 그대로 불러 그린다.
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'
import { afterAll, beforeAll, beforeEach, expect, test } from 'vitest'
import type { EmrNursingRecord } from '../../api/emr.ts'
import { api } from '../../api/endpoints.ts'
import { createHandlers } from '../../mocks/handlers.ts'
import { MockWard } from '../../mocks/ward.ts'
import { NursingRecords } from './NursingRecords.tsx'

// 목 시드 시각을 고정한다. 김영자 기록은 27시간 전·50시간 전
const NOW = Date.parse('2026-10-28T12:40:00Z')

const server = setupServer()
let ward: MockWard

beforeAll(() => server.listen({ onUnhandledFrame: 'error' }))
afterAll(() => server.close())
beforeEach(() => {
  ward = new MockWard(() => NOW)
  server.resetHandlers(...createHandlers(ward))
})

function renderRecords(emrPatientId: string) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <NursingRecords emrPatientId={emrPatientId} />
    </QueryClientProvider>,
  )
  return screen.getByRole('region', { name: '간호기록' })
}

const cards = async (region: HTMLElement) =>
  within(await within(region).findByRole('list', { name: '간호기록 목록' })).getAllByRole(
    'listitem',
  )

/**
 * 목 초안을 대시보드처럼 REST 로 고쳐 확정하고 EMR 전송(목 400ms 두 번)이 끝나기를 기다린다.
 * 토큰 없이 부르면 목은 시드 첫 간호사(간호사 A)가 확정한 것으로 본다
 */
async function sendSeedDraft() {
  await api.updateDraftFields('dr-visit-kim-1', {
    version: 0,
    fields: [{ fieldKey: 'focus', value: '체위변경' }],
  })
  await api.confirmDraft('dr-visit-kim-1', { version: 1 })
  await new Promise((resolve) => setTimeout(resolve, 900))
  expect(ward.draft('dr-visit-kim-1')?.status).toBe('SENT')
}

test('기록을 간호 일시 최신순 카드로 그린다: 양식 배지·번호, 간호 일시(서울), 칸 표', async () => {
  const region = renderRecords('p-kim')
  const [first, second] = await cards(region)

  expect(within(region).getByText('2건')).toBeInTheDocument()
  expect(first).toHaveAccessibleName('라운딩 EMR-REC-1004')
  expect(within(first).getByText(/^간호 일시/)).toHaveTextContent(/^간호 일시 2026-10-27 18:40$/)
  // 작성자·받은 시각·출처는 보이지 않는다
  expect(first).not.toHaveTextContent(/작성|받은 시각|출처/)
  expect(second).toHaveAccessibleName('라운딩 EMR-REC-1001')

  const rows = within(first).getAllByRole('row')
  expect(rows.map((r) => within(r).getByRole('rowheader').textContent)).toEqual([
    'Focus',
    'D (Data)',
    'A (Action)',
    'R (Response)',
  ])
  expect(rows[0]).toHaveTextContent('통증')
})

test('대시보드에서 확정해 EMR 에 저장된 기록은 맨 위에 보이고, 빈 칸은 — 로 보인다', async () => {
  await sendSeedDraft()
  const region = renderRecords('p-kim')
  const [first] = await cards(region)

  expect(first).toHaveAccessibleName('라운딩 EMR-REC-1006')
  expect(first).toHaveTextContent('체위변경')
  const data = within(first).getByRole('rowheader', { name: 'D (Data)' }).closest('tr')!
  expect(data).toHaveTextContent('—')
})

test('간호기록·알림 버튼이 같은 줄에 있고, 알림을 누르면 그 환자의 알림 이력, 간호기록을 누르면 기록이 보인다', async () => {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <NursingRecords emrPatientId="p-kim" alerts={<p>김영자 알림 이력</p>} />
    </QueryClientProvider>,
  )
  const region = screen.getByRole('region', { name: '간호기록' })
  expect(await cards(region)).toHaveLength(2)
  expect(within(region).queryByRole('button', { name: '새로고침' })).not.toBeInTheDocument()

  const recordsTab = within(region).getByRole('button', { name: '간호기록' })
  const alertsTab = within(region).getByRole('button', { name: '알림' })
  expect(recordsTab).toHaveAttribute('aria-pressed', 'true')

  fireEvent.click(alertsTab)
  // 두 버튼은 같은 줄에 그대로 있고, 누른 쪽만 바뀐다
  expect(alertsTab).toHaveAttribute('aria-pressed', 'true')
  expect(recordsTab).toHaveAttribute('aria-pressed', 'false')
  expect(within(region).getByText('김영자 알림 이력')).toBeInTheDocument()
  expect(within(region).queryByRole('list', { name: '간호기록 목록' })).not.toBeInTheDocument()

  fireEvent.click(recordsTab)
  expect(recordsTab).toHaveAttribute('aria-pressed', 'true')
  expect(within(region).queryByText('김영자 알림 이력')).not.toBeInTheDocument()
  expect(await cards(region)).toHaveLength(2)
})

test('알림 이력을 주지 않으면 알림 버튼이 없다', async () => {
  const region = renderRecords('p-kim')
  await cards(region)
  expect(within(region).queryByRole('button')).not.toBeInTheDocument()
})

test('기록이 없으면 없다고 보인다', async () => {
  server.use(http.get('*/api/patients/:id/nursing-records', () => HttpResponse.json([])))
  const region = renderRecords('p-kim')

  expect(await within(region).findByText('간호기록이 없습니다.')).toBeInTheDocument()
  expect(within(region).getByText('0건')).toBeInTheDocument()
})

test('EMR 명단에 없는 환자(404)는 이유를 보인다', async () => {
  const unknown = renderRecords('p-nobody')
  expect(await within(unknown).findByRole('alert')).toHaveTextContent(
    'EMR 환자 명단에 없는 환자입니다.',
  )
})

test('EMR 이 응답하지 않으면(503) 다시 불러온다고 알린다', async () => {
  server.use(
    http.get('*/api/patients/:id/nursing-records', () =>
      HttpResponse.json(
        {
          status: 503,
          code: 'EMR_UNAVAILABLE',
          detail: 'EMR 이 응답하지 않아 처리할 수 없습니다.',
        },
        { status: 503 },
      ),
    ),
  )
  const region = renderRecords('p-kim')

  // 503 은 한 번 다시 시도한 뒤 오류로 보인다
  expect(await within(region).findByRole('alert', {}, { timeout: 3000 })).toHaveTextContent(
    'EMR 이 응답하지 않아 간호기록을 불러오지 못했습니다.',
  )
  expect(within(region).queryByRole('list', { name: '간호기록 목록' })).not.toBeInTheDocument()
})

test('기록 글은 HTML 로 해석하지 않고 글자 그대로 보인다', async () => {
  const record: EmrNursingRecord = {
    recordId: 'EMR-REC-9001',
    templateType: 'FREE_TEXT',
    templateName: null,
    recordedAt: '2026-10-28T03:00:00Z',
    authorStaffId: 'N-009',
    authorName: null,
    source: 'EMR',
    fields: [{ fieldKey: 'note', label: 'note', value: '<b>굵게</b> 쓰지 않음' }],
  }
  server.use(http.get('*/api/patients/:id/nursing-records', () => HttpResponse.json([record])))
  const region = renderRecords('p-kim')
  const [card] = await cards(region)

  // 우리 양식이 아니면 EMR 이 준 양식 이름·칸 키를 그대로 쓴다
  expect(card).toHaveAccessibleName('FREE_TEXT EMR-REC-9001')
  expect(card).toHaveTextContent('<b>굵게</b> 쓰지 않음')
  expect(card.querySelector('b')).toBeNull()
})
