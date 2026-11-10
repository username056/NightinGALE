// 센서 연결 상태(FE-12). 상단 바 요약과 장치별 목록이 device.status 로 바뀐다.
import { fireEvent, screen, within } from '@testing-library/react'
import { expect, test } from 'vitest'
import { setupMockApp } from '../../test/mockApp.tsx'

const { ctx, renderApp } = setupMockApp()

async function openWard(path = '/wards/1') {
  renderApp(path, { signedIn: true })
  await screen.findByText('실시간')
  return screen.getByRole('button', { name: /^센서/ })
}

test('요약을 누르면 장치별 연결·배터리를 펼치고 다시 누르면 접는다', async () => {
  const summary = await openWard()
  expect(summary).toHaveTextContent('센서 10/10')
  expect(summary).not.toHaveAttribute('data-warn')

  fireEvent.click(summary)
  expect(summary).toHaveAttribute('aria-expanded', 'true')
  const list = screen.getByRole('list', { name: '센서 연결 상태' })
  expect(within(list).getAllByRole('listitem')).toHaveLength(10)
  expect(within(list).getAllByRole('listitem')[0]).toHaveTextContent('앵커앵커 A연결')
  expect(list).toHaveTextContent('간호사 A 폰연결64%')

  fireEvent.keyDown(summary, { key: 'Escape' })
  expect(screen.queryByRole('list', { name: '센서 연결 상태' })).not.toBeInTheDocument()
})

test('장치가 끊기거나 배터리가 낮으면 요약이 경고로 바뀌고 끊긴 장치가 맨 위에 온다', async () => {
  const summary = await openWard()
  fireEvent.click(summary)

  ctx.ward.setDevice({ deviceId: 'anchor-B', online: false })
  await expect.poll(() => summary.textContent).toBe('센서 9/10 · 끊김 1')
  expect(summary).toHaveAttribute('data-warn')
  const first = within(screen.getByRole('list', { name: '센서 연결 상태' })).getAllByRole(
    'listitem',
  )[0]
  expect(first).toHaveTextContent('앵커 B끊김')
  expect(first).toHaveTextContent(/마지막 수신 방금/)

  ctx.ward.setDevice({ deviceId: 'phone-a', online: true, battery: 12 })
  await expect.poll(() => summary.textContent).toBe('센서 9/10 · 끊김 1 · 배터리 부족 1')
})

test('환자에 연결되지 않은 여분 태그는 센서 목록·집계에서 뺀다', async () => {
  const summary = await openWard()
  // 서버는 병동에 등록된 장치를 모두 보낸다(시드의 patient-tag-02·03 처럼 아무에게도 달리지 않은 태그 포함)
  ctx.ward.emit('device.status', {
    deviceId: 'patient-tag-09',
    kind: 'patient_tag',
    label: 'patient-tag-09',
    online: false,
    battery: null,
    lastSeenAt: null,
  })
  await new Promise((r) => setTimeout(r, 50))
  expect(summary).toHaveTextContent('센서 10/10')
  fireEvent.click(summary)
  expect(screen.getByRole('list', { name: '센서 연결 상태' })).not.toHaveTextContent(
    'patient-tag-09',
  )
})

test('시연 패널에서 센서를 끊고 다시 연결할 수 있다', async () => {
  const summary = await openWard('/wards/1?demo=1')
  const form = screen.getByRole('form', { name: '센서 연결' })
  fireEvent.change(within(form).getByLabelText('센서'), { target: { value: 'anchor-C' } })

  fireEvent.click(within(form).getByRole('button', { name: '끊기' }))
  await expect.poll(() => summary.textContent).toBe('센서 9/10 · 끊김 1')

  fireEvent.click(await within(form).findByRole('button', { name: '연결' }))
  await expect.poll(() => summary.textContent).toBe('센서 10/10')
})
