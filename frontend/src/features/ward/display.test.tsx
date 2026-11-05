// 상단 바의 화면 설정: 낮·야간 전환, 멀리 보기
import { fireEvent, screen } from '@testing-library/react'
import { afterEach, expect, test } from 'vitest'
import { useDisplay } from '../../platform/display.ts'
import { setupMockApp } from '../../test/mockApp.tsx'

const { renderApp } = setupMockApp()

afterEach(() => {
  useDisplay.setState({ mode: 'auto', density: 'normal' })
  localStorage.clear()
})

test('화면 버튼은 누를 때마다 자동 → 주간 → 야간으로 바꾸고 이 브라우저에 남긴다', async () => {
  renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')

  const button = screen.getByRole('button', { name: /^화면 자동\((주간|야간)\)$/ })
  fireEvent.click(button)
  expect(button).toHaveTextContent('화면 주간')
  fireEvent.click(button)
  expect(button).toHaveTextContent('화면 야간')
  expect(localStorage.getItem('nightingale.mode')).toBe('night')
  fireEvent.click(button)
  expect(button).toHaveTextContent(/^화면 자동/)
})

test('멀리 보기는 눌러서 켜고 끄며 이 브라우저에 남긴다', async () => {
  renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')

  const far = screen.getByRole('button', { name: '멀리 보기' })
  expect(far).toHaveAttribute('aria-pressed', 'false')
  fireEvent.click(far)
  expect(far).toHaveAttribute('aria-pressed', 'true')
  expect(localStorage.getItem('nightingale.density')).toBe('far')
  fireEvent.click(far)
  expect(far).toHaveAttribute('aria-pressed', 'false')
})
