// 미처리 목록 → 확인 필요 후보 선택 → 초안 도착까지(FE-05).
import {
  fireEvent,
  screen,
  waitFor,
  waitForElementToBeRemoved,
  within,
} from '@testing-library/react'
import { expect, test } from 'vitest'
import { setupMockApp } from '../../test/mockApp.tsx'

const { ctx, renderApp } = setupMockApp()

async function openPending() {
  renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')
  return screen.findByRole('list', { name: '미처리 목록' })
}

test('미처리 항목은 종류와 대상, 경과 시간을 보여 준다', async () => {
  const list = await openPending()
  const [binding, review] = within(list).getAllByRole('button')

  expect(binding).toHaveTextContent('확인 필요')
  expect(binding).toHaveTextContent('"체위변경함"')
  expect(binding).toHaveTextContent('간호사 A · 후보 2명 · 10분 전')
  expect(review).toHaveTextContent('검토 대기')
  expect(review).toHaveTextContent('김OO · 305호 2번 침상')
})

test('검토 대기 초안을 누르면 초안 패널이 열리고 닫기로 닫힌다', async () => {
  const list = await openPending()
  fireEvent.click(within(list).getByRole('button', { name: /검토 대기/ }))

  const panel = await screen.findByRole('region', { name: '간호기록 초안' })
  expect(await within(panel).findByDisplayValue('체위변경')).toBeInTheDocument()
  expect(within(panel).getByText(/천골 부위 발적 있음/, { selector: 'blockquote p' })).toBeVisible()

  fireEvent.click(within(panel).getByRole('button', { name: '닫기' }))
  // 빠지는 애니메이션(0.26초) 뒤에 사라진다
  await waitForElementToBeRemoved(() => screen.queryByRole('region', { name: '간호기록 초안' }))
})

test('확인 필요에서 후보를 고르면 미처리에서 빠지고, 도착한 초안이 열린다', async () => {
  const list = await openPending()
  fireEvent.click(within(list).getByRole('button', { name: /확인 필요/ }))

  const panel = screen.getByRole('region', { name: '확인 필요' })
  const submit = within(panel).getByRole('button', { name: '이 환자로 정하기' })
  expect(submit).toBeDisabled()

  fireEvent.click(within(panel).getByRole('radio', { name: /박OO/ }))
  fireEvent.click(submit)

  expect(await within(panel).findByRole('status')).toHaveTextContent('박OO 님으로 정했습니다')
  await waitFor(() =>
    expect(within(list).queryByRole('button', { name: /확인 필요/ })).not.toBeInTheDocument(),
  )

  // 목은 0.8초 뒤 charting.draft.ready 를 보낸다
  const draft = await screen.findByRole('region', { name: '간호기록 초안' }, { timeout: 3000 })
  expect(await within(draft).findByText('박OO')).toBeInTheDocument()
  expect(within(list).getByRole('button', { name: /박OO · 305호 1번 침상/ })).toBeInTheDocument()
})

test('다른 곳에서 먼저 처리한 확인 필요는 그렇다고 알린다', async () => {
  const list = await openPending()
  fireEvent.click(within(list).getByRole('button', { name: /확인 필요/ }))

  ctx.ward.resolveDictation('dict-1', 'p-kim')

  const panel = screen.getByRole('region', { name: '확인 필요' })
  expect(await within(panel).findByText('이미 처리된 항목입니다.')).toBeInTheDocument()
})
