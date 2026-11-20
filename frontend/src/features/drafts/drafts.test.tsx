// 미처리 → 초안 확인·수정 → 확정 → EMR 자동 전송(실패하면 복사) → 미처리에서 빠짐(FE-06, 383 완료 기준).
// 초안 모양·상태는 백엔드 DraftReviewResponse 와 같다.
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { expect, test } from 'vitest'
import type { FakeOptions } from '../../platform/index.ts'
import { setupMockApp } from '../../test/mockApp.tsx'

const { ctx, renderApp } = setupMockApp()

/** 확정 → 전송 시작 → 결과(목 SEND_DELAY_MS 두 번) + 초안 다시 부르기(2초) */
const SEND_TIMEOUT = { timeout: 4000 }

async function openDraft(name: RegExp, platform?: FakeOptions) {
  const app = renderApp('/wards/1', { signedIn: true, platform })
  await screen.findByText('실시간')
  const list = await screen.findByRole('list', { name: '미처리 목록' })
  fireEvent.click(await within(list).findByRole('button', { name }))
  const panel = await screen.findByRole('region', { name: '간호기록 초안' })
  await within(panel).findByRole('complementary', { name: '서버가 정한 값' })
  return { ...app, list, panel }
}

const openSeedDraft = (platform?: FakeOptions) => openDraft(/김영자 · 305호 2번 침상/, platform)

const field = (panel: HTMLElement, label: RegExp) =>
  within(panel).getByLabelText(label) as HTMLInputElement

test('서버가 정한 값은 읽기 전용으로, 구술 원문은 DAR 옆에 보인다', async () => {
  const { panel } = await openSeedDraft()
  const source = within(panel).getByRole('complementary', { name: '서버가 정한 값' })

  expect(source).toHaveTextContent('검토 중')
  expect(source).toHaveTextContent('라운딩 기록')
  expect(source).toHaveTextContent('간호사 A')
  expect(source).toHaveTextContent('AI 초안')
  expect(within(source).getByText(/천골 부위 발적 있음/)).toBeVisible()
  expect(within(source).queryByRole('textbox')).not.toBeInTheDocument()
  // 간호사 작성본이 비어 있어 AI 참고본으로 채워 보인다
  expect(field(panel, /Focus/)).toHaveValue('체위변경')
  // 확정자는 토큰으로 정하므로 고르지 않는다
  expect(within(panel).queryByLabelText('확정자')).not.toBeInTheDocument()
})

test('필수 칸(Focus)이 비면 확정할 수 없다', async () => {
  const { panel } = await openSeedDraft()

  fireEvent.change(field(panel, /Focus/), { target: { value: '' } })
  expect(within(panel).getByRole('list', { name: '확정 전 확인할 것' })).toHaveTextContent(
    'Focus을(를) 채우세요',
  )
  expect(within(panel).getByRole('button', { name: '저장하고 확정' })).toBeDisabled()
})

test('고쳐 확정하면 EMR 로 보내고, 저장되면 미처리에서 빠진다', async () => {
  const { panel, list } = await openSeedDraft()

  fireEvent.change(field(panel, /R \(Response\)/), { target: { value: '통증 호소 없음.' } })
  fireEvent.click(within(panel).getByRole('button', { name: '저장하고 확정' }))

  expect(await within(panel).findByText('EMR 저장됨', {}, SEND_TIMEOUT)).toBeInTheDocument()
  expect(within(panel).getByText(/간호사 A ·/)).toBeInTheDocument()
  expect(within(panel).getByText('통증 호소 없음.')).toBeInTheDocument()
  // 서버에 남은 작성본은 화면에서 채운 AI 값까지 포함한다
  expect(ctx.ward.draft('dr-visit-kim-1')?.fields.map((f) => f.value)).toEqual([
    '체위변경',
    '305호 2번 침상. 천골 부위 발적 있음.',
    '우측위로 체위변경함.',
    '통증 호소 없음.',
  ])
  await waitFor(() =>
    expect(within(list).queryByRole('button', { name: /김영자/ })).not.toBeInTheDocument(),
  )
  expect(within(panel).queryByRole('button', { name: '복사' })).not.toBeInTheDocument()
})

test('EMR 전송이 실패하면 복사해 붙여 넣고, 복사하면 미처리에서 빠진다', async () => {
  ctx.ward.emrSend = 'fail'
  const { panel, list, platform } = await openSeedDraft()

  fireEvent.change(field(panel, /R \(Response\)/), { target: { value: '통증 호소 없음.' } })
  fireEvent.click(within(panel).getByRole('button', { name: '저장하고 확정' }))
  expect(
    await within(panel).findByText('EMR 전송 실패 · 복사 필요', {}, SEND_TIMEOUT),
  ).toBeInTheDocument()

  fireEvent.click(within(panel).getByRole('button', { name: '복사' }))
  expect(await within(panel).findByRole('status')).toHaveTextContent('복사했습니다')
  expect(platform.copied).toEqual([
    'Focus: 체위변경\nD: 305호 2번 침상. 천골 부위 발적 있음.\nA: 우측위로 체위변경함.\nR: 통증 호소 없음.',
  ])

  expect(await within(panel).findByText('복사함')).toBeInTheDocument()
  await waitFor(() =>
    expect(within(list).queryByRole('button', { name: /김영자/ })).not.toBeInTheDocument(),
  )
  expect(within(panel).getByRole('button', { name: '다시 복사' })).toBeEnabled()
})

test('자동 복사가 안 되면 글을 선택해 두고 직접 복사하게 한다', async () => {
  // 시드의 이순자 기록은 EMR 전송이 실패해 있다
  const { panel, list } = await openDraft(/이순자 · 307호/, { copyResult: 'unavailable' })

  fireEvent.click(within(panel).getByRole('button', { name: '복사' }))
  const text = await within(panel).findByRole('textbox', { name: '복사할 기록' })
  expect((text as HTMLTextAreaElement).value).toContain('Focus: 활력징후')
  expect(within(panel).getByText(/HTTPS 아님/)).toBeInTheDocument()

  fireEvent.click(within(panel).getByRole('button', { name: '직접 복사했습니다' }))
  expect(await within(panel).findByText('복사함')).toBeInTheDocument()
  await waitFor(() =>
    expect(within(list).queryByRole('button', { name: /이순자/ })).not.toBeInTheDocument(),
  )
})

test('EMR 저장 여부를 모르면 다시 보낼 수 있다', async () => {
  ctx.ward.emrSend = 'unknown'
  const { panel } = await openSeedDraft()

  fireEvent.change(field(panel, /R \(Response\)/), { target: { value: '통증 호소 없음.' } })
  fireEvent.click(within(panel).getByRole('button', { name: '저장하고 확정' }))
  expect(await within(panel).findByText('EMR 저장 여부 모름', {}, SEND_TIMEOUT)).toBeInTheDocument()

  ctx.ward.emrSend = 'ok'
  fireEvent.click(within(panel).getByRole('button', { name: 'EMR 로 다시 보내기' }))
  expect(await within(panel).findByText('EMR 저장됨', {}, SEND_TIMEOUT)).toBeInTheDocument()
})

test('다른 곳에서 먼저 고쳤으면 최신본을 다시 불러오고 알린다', async () => {
  const { panel } = await openSeedDraft()
  // 다른 PC 에서 먼저 고침
  ctx.ward.updateDraftFields('dr-visit-kim-1', {
    version: 0,
    fields: [{ fieldKey: 'focus', value: '피부 손상 위험' }],
  })

  fireEvent.change(field(panel, /Focus/), { target: { value: '내가 고친 값' } })
  fireEvent.click(within(panel).getByRole('button', { name: '저장' }))

  expect(await within(panel).findByRole('status')).toHaveTextContent('다른 곳에서 먼저 고쳤습니다')
  await waitFor(() => expect(field(panel, /Focus/)).toHaveValue('피부 손상 위험'))
})

/** 낙상 의심 → 간호사 도착 → 구술이 후속 기록 초안으로 붙는다. 그 초안을 연다 */
async function openFollowupDraft() {
  renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')
  const event = ctx.ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-park' })!

  const list = await screen.findByRole('list', { name: '미처리 목록' })
  // 현장 확인 전 경보는 웹에서 열지 않는다(현장 대응은 앱이 한다)
  expect(await within(list).findByRole('button', { name: /낙상 의심 · 박정숙/ })).toBeDisabled()

  ctx.ward.proximity({ nurseId: 'nurse-b', emrPatientId: 'p-park' })
  const item = await within(list).findByRole(
    'button',
    { name: /박정숙 · 305호 1번 침상/ },
    { timeout: 3000 },
  )
  // 도착하면 대응 중이라 확인 전 경보에서 빠진다
  expect(within(list).queryByRole('button', { name: /낙상 의심 · 박정숙/ })).not.toBeInTheDocument()
  fireEvent.click(item)

  const panel = await screen.findByRole('region', { name: '간호기록 초안' })
  const source = await within(panel).findByRole('complementary', { name: '서버가 정한 값' })
  return { panel, source, eventId: event.id }
}

const isOpen = (eventId: string) => ctx.ward.snapshot().openEvents.some((e) => e.id === eventId)

test('낙상 경보는 도착 뒤 구술이 후속 기록 초안으로 오고, 확정하면 경보가 낙상 맞음으로 닫힌다', async () => {
  const { panel, source, eventId } = await openFollowupDraft()
  expect(source).toHaveTextContent('낙상 후속 기록')
  expect(source).toHaveTextContent('간호사 B')
  expect(within(panel).queryByRole('radiogroup')).not.toBeInTheDocument()
  // 앱에 낙상 맞음이 없어 확정 전까지 경보는 OPEN
  expect(isOpen(eventId)).toBe(true)

  fireEvent.change(field(panel, /R \(Response\)/), { target: { value: '안정됨.' } })
  fireEvent.click(within(panel).getByRole('button', { name: '저장하고 확정' }))

  await waitFor(() => expect(isOpen(eventId)).toBe(false))
  expect(await within(panel).findByText('EMR 저장됨', {}, SEND_TIMEOUT)).toBeInTheDocument()
})

test('오경보로 종료하면 경보를 낙상 아님으로 닫고 후속 초안이 함께 폐기된다', async () => {
  const { panel, eventId } = await openFollowupDraft()

  fireEvent.click(within(panel).getByRole('button', { name: '오경보로 종료' }))
  // 되돌릴 수 없어 한 번 더 누른다
  fireEvent.click(within(panel).getByRole('button', { name: '한 번 더 누르면 오경보로 종료' }))

  expect(await within(panel).findByText(/낙상 아님으로 닫고/)).toBeInTheDocument()
  expect(isOpen(eventId)).toBe(false)
  const list = screen.getByRole('list', { name: '미처리 목록' })
  await waitFor(() =>
    expect(
      within(list).queryByRole('button', { name: /박정숙 · 305호 1번 침상/ }),
    ).not.toBeInTheDocument(),
  )
})

test('초안 폐기는 초안만 지우고 경보는 그대로 둔다', async () => {
  const { panel, eventId } = await openFollowupDraft()

  fireEvent.click(within(panel).getByRole('button', { name: '초안 폐기' }))
  fireEvent.click(within(panel).getByRole('button', { name: '한 번 더 누르면 폐기' }))

  expect(await within(panel).findByText(/경보는 그대로입니다/)).toBeInTheDocument()
  expect(isOpen(eventId)).toBe(true)
})

test('라운딩 기록에는 오경보로 종료가 없다', async () => {
  const { panel } = await openSeedDraft()
  expect(within(panel).queryByRole('button', { name: '오경보로 종료' })).not.toBeInTheDocument()
  expect(within(panel).getByRole('button', { name: '초안 폐기' })).toBeEnabled()
})

test('상세의 다음 항목은 열 수 있는 다음 미처리로 넘어가고, ← 목록은 미처리 목록으로 돌아간다', async () => {
  const { panel } = await openSeedDraft()
  fireEvent.click(within(panel).getByRole('button', { name: '다음 항목 →' }))
  // 시드에서 검토 대기 다음은 전송 실패 초안(이순자)
  await waitFor(() => expect(screen.getByRole('region', { name: '간호기록 초안' })).not.toBe(panel))

  fireEvent.click(
    within(screen.getByRole('region', { name: '간호기록 초안' })).getByRole('button', {
      name: '미처리 목록으로',
    }),
  )
  expect(screen.queryByRole('region', { name: '간호기록 초안' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: /^미처리\d/ })).toHaveAttribute(
    'aria-expanded',
    'false',
  )
})

test('미처리 상세는 미처리 서랍에서 열리고, 다른 목록으로 바꾸거나 서랍을 닫으면 같이 닫힌다', async () => {
  renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')
  const pendingButton = screen.getByRole('button', { name: /^미처리\d/ })
  const list = await screen.findByRole('list', { name: '미처리 목록' })
  const openSeed = async () => {
    fireEvent.click(pendingButton)
    fireEvent.click(await within(list).findByRole('button', { name: /김영자 · 305호 2번 침상/ }))
    await screen.findByRole('region', { name: '간호기록 초안' })
  }

  await openSeed()
  // 미처리 서랍은 열린 채로(상세로 바뀌었을 뿐)
  expect(pendingButton).toHaveAttribute('aria-expanded', 'true')

  // 환자로 바꾸면 미처리 상세가 닫힌다
  fireEvent.click(screen.getByRole('button', { name: /^환자\d/ }))
  await waitFor(() =>
    expect(screen.queryByRole('region', { name: '간호기록 초안' })).not.toBeInTheDocument(),
  )

  // 다시 열고 오른쪽 상자 × 로 닫아도 같이 닫힌다
  await openSeed()
  fireEvent.click(screen.getByRole('button', { name: '미처리 닫기' }))
  await waitFor(() =>
    expect(screen.queryByRole('region', { name: '간호기록 초안' })).not.toBeInTheDocument(),
  )
})
