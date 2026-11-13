import { render, screen, within } from '@testing-library/react'
import { expect, test } from 'vitest'
import type { Patient } from '../../api/types.ts'
import { labLayout } from '../../test/labLayout.ts'
import { mockLayout } from '../../mocks/layout.ts'
import { positionFixture } from '../../test/fixtures.ts'
import { WardMap } from './WardMap.tsx'

const NOW = Date.parse('2026-10-28T12:40:30Z')

const patient = (id: string, name: string): Patient => ({
  emrPatientId: id,
  name,
  zoneId: 'room-101',
  roomLabel: '305호',
  bedLabel: '1번 침상',
  fallHighRisk: false,
  tagId: `tag-${id}`,
})

const patients = [
  patient('p-a', '김영자'),
  patient('p-b', '박정숙'),
  patient('p-c', '이순자'),
  patient('p-d', '최옥순'),
]

function renderMap() {
  const at = (id: string) => ({ targetId: `tag-${id}`, emrPatientId: id })
  render(
    <WardMap
      layout={mockLayout}
      patients={patients}
      now={NOW}
      positions={[
        positionFixture({
          ...at('p-a'),
          state: 'valid',
          x: 3,
          y: 5.4,
          measuredAt: '2026-10-28T12:40:30Z',
        }),
        positionFixture({ ...at('p-b'), state: 'degraded', x: 2, y: 3, replay: true }),
        positionFixture({
          ...at('p-c'),
          state: 'stale',
          x: 6,
          y: 1.2,
          zoneId: 'corridor',
          measuredAt: '2026-10-28T12:40:18Z',
        }),
        positionFixture({
          ...at('p-d'),
          state: 'unknown',
          x: null,
          y: null,
          zoneId: 'corridor',
          measuredAt: '2026-10-28T12:40:10Z',
        }),
      ]}
    />,
  )
  return within(screen.getByLabelText('환자 위치'))
}

test('위치 상태마다 다르게 그린다', () => {
  const markers = renderMap()

  expect(markers.getByRole('button', { name: '김영자 측정' })).toHaveAttribute(
    'data-state',
    'valid',
  )
  expect(markers.getByRole('button', { name: '박정숙 부정확 재생' })).toHaveAttribute(
    'data-state',
    'degraded',
  )
  const stale = markers.getByRole('button', { name: '이순자 오래됨' })
  expect(stale).toHaveAttribute('data-state', 'stale')
  expect(stale).toHaveTextContent('12초 전')
})

test('측정 좌표(m)를 뒤집은 SVG 좌표로 옮긴다', () => {
  const markers = renderMap()
  // y 5.4 → 7.4 - 5.4 = 2
  expect(markers.getByRole('button', { name: '김영자 측정' })).toHaveStyle({
    transform: 'translate(3px, 2px)',
  })
})

test('위치 미상은 점 없이 마지막 구역에 이름만 쓴다', () => {
  const markers = renderMap()
  const lost = markers.getByRole('button', { name: '최옥순 위치 미상' })

  expect(lost.tagName).toBe('text')
  expect(lost).toHaveTextContent('최옥순 · 위치 미상 (20초 전)')
  expect(markers.queryAllByRole('button').filter((m) => m.tagName === 'g')).toHaveLength(3)
})

test('재생 데이터에는 재생 배지를 붙인다', () => {
  const markers = renderMap()
  expect(
    within(markers.getByRole('button', { name: /박정숙/ })).getByText('재생'),
  ).toBeInTheDocument()
  expect(within(markers.getByRole('button', { name: /김영자/ })).queryByText('재생')).toBeNull()
})

test('조금 움직이면 같은 마커가 이어서 움직이고, 2 m 넘게 튀거나 구역이 바뀌면 새로 그린다', () => {
  const one = (x: number, y: number, zoneId = 'room-101') => (
    <WardMap
      layout={mockLayout}
      patients={patients}
      now={NOW}
      positions={[positionFixture({ targetId: 'tag-p-a', emrPatientId: 'p-a', x, y, zoneId })]}
    />
  )
  const { rerender } = render(one(3, 5.4))
  const marker = () => screen.getByRole('button', { name: /김영자/ })
  const first = marker()
  rerender(one(3.4, 5.6))
  expect(marker()).toBe(first) // 같은 요소: transition 으로 이어서 옮긴다
  rerender(one(6.4, 5.6))
  const jumped = marker()
  expect(jumped).not.toBe(first) // 3 m: 새로 그려 바로 옮긴다
  rerender(one(6.5, 5.6, 'corridor'))
  expect(marker()).not.toBe(jumped) // 구역이 바뀜
})

test('평면도에서는 문으로 구역이 바뀌면 이어서 옮기고, 벽을 넘으면 새로 그린다', () => {
  const one = (x: number, y: number, zoneId: string) => (
    <WardMap
      layout={labLayout}
      patients={patients}
      now={NOW}
      positions={[positionFixture({ targetId: 'tag-p-a', emrPatientId: 'p-a', x, y, zoneId })]}
    />
  )
  const { rerender } = render(one(13.6, 7.6, 'room-101'))
  const marker = () => screen.getByRole('button', { name: /김영자/ })
  const first = marker()
  rerender(one(13.7, 8.5, 'corridor')) // 305호 문(13.2~14.1, 8.1)으로 나감
  expect(marker()).toBe(first)
  rerender(one(12.6, 8.5, 'corridor'))
  rerender(one(12.6, 7.6, 'room-101')) // 305호 앞벽을 넘음
  expect(marker()).not.toBe(first)
})
