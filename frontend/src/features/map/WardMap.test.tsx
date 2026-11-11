import { fireEvent, render, screen, within } from '@testing-library/react'
import { expect, test, vi } from 'vitest'
import { mockLayout } from '../../mocks/layout.ts'
import { positionFixture } from '../../test/fixtures.ts'
import { projectionOf, svgPoint } from './projection.ts'
import { WardMap } from './WardMap.tsx'

test('y 가 위로 커지는 좌표로 보고 뒤집는다(임시 가정)', () => {
  const projection = projectionOf(mockLayout)
  // 병실(y 2.4~7.4)이 복도(y 0~2.4)보다 화면 위에 온다
  expect(svgPoint(projection, 2, 7.4)).toEqual({ x: 2, y: 0 })
  expect(svgPoint(projection, 2, 0)).toEqual({ x: 2, y: 7.4 })
})

test('구역·벽·침상·출입문·앵커를 그린다', () => {
  render(<WardMap layout={mockLayout} patients={[]} positions={[]} now={0} />)
  const map = screen.getByRole('img', { name: '병동 지도' })

  const labels = within(map).getByLabelText('구역 이름')
  for (const name of ['305호', '307호', '화장실', '복도', '출입문']) {
    expect(within(labels).getByText(name)).toBeInTheDocument()
  }
  expect(within(map).getByLabelText('구역').querySelectorAll('polygon')).toHaveLength(5)
  expect(within(map).getByLabelText('벽').querySelectorAll('line')).toHaveLength(
    mockLayout.walls.length,
  )
  expect(within(within(map).getByLabelText('침상')).getAllByText(/번 침상/)).toHaveLength(3)
  expect(within(map).getByLabelText('출입문').querySelector('circle')).toHaveAttribute('r', '3')
  expect(within(within(map).getByLabelText('장치')).getByText('B')).toBeInTheDocument()
})

test('빈 곳을 누르면 onBackground, 환자 마커를 누르면 onSelect 만 부른다', () => {
  const onSelect = vi.fn()
  const onBackground = vi.fn()
  render(
    <WardMap
      layout={mockLayout}
      patients={[]}
      positions={[positionFixture()]}
      now={0}
      onSelect={onSelect}
      onBackground={onBackground}
    />,
  )
  fireEvent.click(within(screen.getByRole('img', { name: '병동 지도' })).getByLabelText('구역'))
  expect(onBackground).toHaveBeenCalledTimes(1)

  fireEvent.click(screen.getByRole('button', { name: /측정/ }))
  expect(onSelect).toHaveBeenCalledWith('p-kim')
  expect(onBackground).toHaveBeenCalledTimes(1)
})
