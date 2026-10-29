// 미처리 → 초안 확인·수정 → 확정 → 복사 → 미처리에서 빠짐(FE-06, 383 완료 기준).
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { expect, test } from 'vitest'
import type { FakeOptions } from '../../platform/index.ts'
import { setupMockApp } from '../../test/mockApp.tsx'

const { ctx, renderApp } = setupMockApp()

async function openSeedDraft(platform?: FakeOptions) {
  const app = renderApp('/wards/1', { signedIn: true, platform })
  await screen.findByText('실시간')
  const list = await screen.findByRole('list', { name: '미처리 목록' })
  fireEvent.click(within(list).getByRole('button', { name: /김OO · 305호 2번 침상/ }))
  const panel = await screen.findByRole('region', { name: '간호기록 초안' })
  await within(panel).findByRole('complementary', { name: '서버가 정한 값' })
  return { ...app, list, panel }
}

const field = (panel: HTMLElement, label: RegExp) =>
  within(panel).getByLabelText(label) as HTMLInputElement

test('서버가 정한 값은 읽기 전용으로, 구술 원문은 DAR 옆에 보인다', async () => {
  const { panel } = await openSeedDraft()
  const source = within(panel).getByRole('complementary', { name: '서버가 정한 값' })

  expect(source).toHaveTextContent('검토 중')
  expect(source).toHaveTextContent('방문 중 구술')
  expect(source).toHaveTextContent('AI 초안')
  expect(within(source).getByText(/우측위로 체위변경함, 천골 부위 발적 있음/)).toBeVisible()
  expect(within(source).queryByRole('textbox')).not.toBeInTheDocument()
  expect(field(panel, /Focus/)).toHaveValue('체위변경')
})

test('(확인 필요)가 남으면 확정할 수 없다', async () => {
  const { panel } = await openSeedDraft()

  expect(within(panel).getByText('확인 필요', { selector: 'span span' })).toBeInTheDocument()
  expect(within(panel).getByRole('list', { name: '확정 전 확인할 것' })).toHaveTextContent(
    'R (Response)에 (확인 필요)가 남아 있습니다',
  )
  expect(within(panel).getByRole('button', { name: '확정' })).toBeDisabled()
})

test('고치고 확정한 뒤 복사하면 미처리에서 빠진다', async () => {
  const { panel, list, platform } = await openSeedDraft()

  fireEvent.change(field(panel, /R \(Response\)/), { target: { value: '통증 호소 없음.' } })
  // 확정자는 로그인한 간호사가 기본값
  expect(within(panel).getByLabelText('확정자')).toHaveValue('nurse-a')
  fireEvent.click(within(panel).getByRole('button', { name: '저장하고 확정' }))

  expect(await within(panel).findByText('확정 · 복사 전')).toBeInTheDocument()
  expect(within(panel).getByText(/간호사 A ·/)).toBeInTheDocument()
  expect(await within(list).findByRole('button', { name: /복사 안 함/ })).toBeInTheDocument()

  fireEvent.click(within(panel).getByRole('button', { name: '복사' }))
  expect(await within(panel).findByRole('status')).toHaveTextContent('복사했습니다')
  expect(platform.copied).toEqual([
    'Focus: 체위변경\nD: 305호 2번 침상. 천골 부위 발적 있음.\nA: 우측위로 체위변경함.\nR: 통증 호소 없음.',
  ])

  expect(await within(panel).findByText('복사함')).toBeInTheDocument()
  await waitFor(() =>
    expect(within(list).queryByRole('button', { name: /김OO/ })).not.toBeInTheDocument(),
  )
  expect(within(panel).getByRole('button', { name: '다시 복사' })).toBeEnabled()
})

test('자동 복사가 안 되면 글을 선택해 두고 직접 복사하게 한다', async () => {
  ctx.ward.confirmDraft('dr-visit-kim-1', { version: 1, confirmedBy: 'nurse-a' })
  const { panel, list } = await openSeedDraft({ copyResult: 'unavailable' })

  fireEvent.click(within(panel).getByRole('button', { name: '복사' }))
  const text = await within(panel).findByRole('textbox', { name: '복사할 기록' })
  expect((text as HTMLTextAreaElement).value).toContain('Focus: 체위변경')
  expect(within(panel).getByText(/HTTPS 아님/)).toBeInTheDocument()

  fireEvent.click(within(panel).getByRole('button', { name: '직접 복사했습니다' }))
  expect(await within(panel).findByText('복사함')).toBeInTheDocument()
  await waitFor(() =>
    expect(within(list).queryByRole('button', { name: /복사 안 함/ })).not.toBeInTheDocument(),
  )
})

test('다른 곳에서 먼저 고쳤으면 최신본을 다시 불러오고 알린다', async () => {
  const { panel } = await openSeedDraft()
  // 앱에서 먼저 고침
  ctx.ward.updateDraft('dr-visit-kim-1', {
    version: 1,
    focus: '피부 손상 위험',
    data: '천골 발적',
    action: '체위변경',
    response: '(확인 필요)',
  })

  fireEvent.change(field(panel, /Focus/), { target: { value: '내가 고친 값' } })
  fireEvent.click(within(panel).getByRole('button', { name: '저장' }))

  expect(await within(panel).findByRole('status')).toHaveTextContent('다른 곳에서 먼저 고쳤습니다')
  await waitFor(() => expect(field(panel, /Focus/)).toHaveValue('피부 손상 위험'))
})

test('경보 처리 기록은 낙상 확인 결과를 고르고, 오경보면 사유를 받는다', async () => {
  renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')
  ctx.ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-park' })
  ctx.ward.proximity({ nurseId: 'nurse-b', emrPatientId: 'p-park' })

  const list = await screen.findByRole('list', { name: '미처리 목록' })
  const item = await within(list).findByRole('button', { name: /낙상 의심 · 박OO/ })
  await waitFor(() => expect(item).toBeEnabled(), { timeout: 3000 })
  fireEvent.click(item)

  const panel = await screen.findByRole('region', { name: '간호기록 초안' })
  const fallCheck = await within(panel).findByRole('radiogroup', { name: '낙상 확인 결과' })
  // 구술에서 뽑은 값이 기본으로 골라져 있다
  expect(within(fallCheck).getByRole('radio', { name: '스스로 앉음' })).toBeChecked()

  fireEvent.change(field(panel, /R \(Response\)/), { target: { value: '안정됨.' } })
  fireEvent.click(within(fallCheck).getByRole('radio', { name: '오경보' }))
  expect(within(panel).getByRole('list', { name: '확정 전 확인할 것' })).toHaveTextContent(
    '오경보 사유를 적으세요',
  )
  fireEvent.change(field(panel, /오경보 사유/), { target: { value: '보호자가 바닥에 누움' } })
  fireEvent.click(within(panel).getByRole('button', { name: '저장하고 확정' }))

  expect(await within(panel).findByText('확정 · 복사 전')).toBeInTheDocument()
  expect(within(panel).getByText('오경보')).toBeInTheDocument()
  // 경보 처리 기록을 확정하면 경보가 닫힌다
  expect(await screen.findByText('열린 경보 없음')).toBeInTheDocument()
})
