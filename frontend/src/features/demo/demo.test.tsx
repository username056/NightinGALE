// ?demo=1 패널로 낙상 의심부터 이탈 접근까지 목에서 재현하고 리셋한다(FE-11, 386 완료 기준).
import { fireEvent, screen, within } from '@testing-library/react'
import { expect, test } from 'vitest'
import { setupMockApp } from '../../test/mockApp.tsx'

const { ctx, renderApp } = setupMockApp()

async function openWard(path = '/wards/1?demo=1') {
  renderApp(path, { signedIn: true })
  await screen.findByText('실시간')
  return { banner: screen.getByRole('region', { name: '경보' }) }
}

const nextStep = () => screen.getByRole('button', { name: /^다음:/ })

test('시연 패널은 ?demo=1 일 때만 보인다', async () => {
  await openWard('/wards/1')
  expect(screen.queryByText('시연')).not.toBeInTheDocument()
})

test('시나리오를 한 단계씩 보내면 낙상 의심 → 수신 → 도착 → 초안 준비 → 이탈 접근이 화면에 이어진다', async () => {
  const { banner } = await openWard()

  fireEvent.click(nextStep())
  const alert = await within(banner).findByRole('alert')
  expect(alert).toHaveTextContent('낙상 의심')
  expect(alert).toHaveTextContent('김OO · 305호 2번 침상')
  expect(await within(alert).findByText('수신 2대', {}, { timeout: 3000 })).toBeInTheDocument()

  fireEvent.click(nextStep())
  expect(await within(alert).findByText(/^간호사 B 도착 · /)).toBeInTheDocument()
  // 도착 뒤 경보 처리 초안이 준비되면 미처리의 경보 항목을 열 수 있다
  const pending = screen.getByRole('region', { name: '미처리' })
  await expect
    .poll(() =>
      within(pending)
        .queryAllByRole('button', { name: /낙상 의심/ })[0]
        ?.hasAttribute('disabled'),
    )
    .toBe(false)

  fireEvent.click(nextStep())
  await within(banner).findByText('이탈 접근')
  expect(within(banner).getByRole('alert')).toHaveTextContent('박OO · 305호 1번 침상')
  expect(within(banner).getByRole('button', { name: '외 1건' })).toBeInTheDocument()
  expect(screen.getByRole('button', { name: '시나리오 끝' })).toBeDisabled()
})

test('리셋하면 서버가 시드로 돌아가고 화면은 재연결해 처음 상태가 된다', async () => {
  const { banner } = await openWard()
  fireEvent.click(nextStep())
  await within(banner).findByRole('alert')

  fireEvent.click(screen.getByRole('button', { name: '리셋' }))

  await within(banner).findByText('열린 경보 없음', {}, { timeout: 3000 })
  expect(await screen.findByText('실시간')).toBeInTheDocument()
  expect(nextStep()).toHaveTextContent('낙상 의심 경보 · 김OO')
  expect(ctx.ward.snapshot().openEvents).toHaveLength(0)
})

test('경보 생성·근접 주입을 따로 넣을 수 있다', async () => {
  const { banner } = await openWard()
  const eventForm = screen.getByRole('form', { name: '경보 생성' })
  fireEvent.change(within(eventForm).getByLabelText('경보 종류'), {
    target: { value: 'exit_approach' },
  })
  fireEvent.change(within(eventForm).getByLabelText('경보 환자'), { target: { value: 'p-lee' } })
  fireEvent.click(within(eventForm).getByLabelText('전달 안 됨'))
  fireEvent.click(within(eventForm).getByRole('button', { name: '경보' }))

  const alert = await within(banner).findByRole('alert')
  expect(alert).toHaveTextContent('이OO · 307호 1번 침상')
  expect(await within(alert).findByText('전달 안 됨', {}, { timeout: 3000 })).toBeInTheDocument()

  const visitForm = screen.getByRole('form', { name: '근접 주입' })
  fireEvent.change(within(visitForm).getByLabelText('방문 환자'), { target: { value: 'p-lee' } })
  fireEvent.click(within(visitForm).getByRole('button', { name: '도착' }))
  expect(await within(alert).findByText(/^간호사 A 도착 · /)).toBeInTheDocument()
})
