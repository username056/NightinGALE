import { render, screen } from '@testing-library/react'
import { expect, test } from 'vitest'
import App from './App.tsx'

test('제목을 그린다', () => {
  render(<App />)
  expect(screen.getByRole('heading', { name: 'NightinGALE 병동 대시보드' })).toBeInTheDocument()
})
