// 상단 바의 화면 설정: 주간 · 자동 · 야간 세 칸 토글
import { fireEvent, screen, within } from '@testing-library/react'
import { afterEach, expect, test } from 'vitest'
import { useDisplay } from '../../platform/display.ts'
import { setupMockApp } from '../../test/mockApp.tsx'

const { renderApp } = setupMockApp()

afterEach(() => {
  useDisplay.setState({ mode: 'auto' })
  localStorage.clear()
})

test('화면 모드는 주간·자동·야간 중 하나를 골라 이 브라우저에 남긴다', async () => {
  renderApp('/wards/1', { signedIn: true })
  await screen.findByText('실시간')

  const group = screen.getByRole('radiogroup', { name: '화면 모드' })
  const option = (name: string) => within(group).getByRole('radio', { name: new RegExp(name) })
  expect(option('자동')).toHaveAttribute('aria-checked', 'true')

  fireEvent.click(option('야간'))
  expect(option('야간')).toHaveAttribute('aria-checked', 'true')
  expect(option('자동')).toHaveAttribute('aria-checked', 'false')
  expect(localStorage.getItem('nightingale.mode')).toBe('night')

  fireEvent.click(option('주간'))
  expect(localStorage.getItem('nightingale.mode')).toBe('day')
})
