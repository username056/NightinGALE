import { beforeEach, expect, test } from 'vitest'
import type { Position } from '../../api/types.ts'
import { labLayout } from '../../test/labLayout.ts'
import { homeWardLayout } from './extension.ts'
import {
  homeStretch,
  keepOut,
  resetSmoothing,
  smoothPosition,
  stretchPositions,
} from './homeStretch.ts'

beforeEach(() => resetSmoothing())

test('앵커가 둘러싼 범위를 2병동 지도 전체로 늘린다: A 오른쪽 위 모서리, 세로는 꽉(벽에서 0.3 m)', () => {
  const s = homeStretch(homeWardLayout(labLayout))!
  const at = Object.fromEntries(s.anchors.map((a) => [a.id, [a.x, a.y]]))
  // 공통 도면 앵커(11/20): A(0,0) B(5.23,0) C(2.4,6.36), 지도 변환 tx 14.3 ty 7.75 180°
  expect(at.A).toEqual([14.3, 17.3])
  expect(at.B[1]).toBe(17.3)
  expect(at.C[1]).toBe(0.3)
  // 가로·세로 같은 비율: A–B 가로 거리 / A–C 세로 거리가 실측 비율(5.23 / 6.36)과 같다
  expect((at.A[0] - at.B[0]) / (at.A[1] - at.C[1])).toBeCloseTo(5.23 / 6.36, 3)
})

test('늘린 위치는 지도 밖으로 나가지 않는다', () => {
  const s = homeStretch(homeWardLayout(labLayout))!
  const [x, y] = s.map([100, -100])
  expect(x).toBe(14.3)
  expect(y).toBe(0.3)
})

test('부드럽게: 같은 측정은 한 번만 거르고, 튄 값은 바로 다 따라가지 않는다', () => {
  expect(smoothPosition('t', [0, 0], '2026-11-20T00:00:00.000Z')).toEqual([0, 0])
  const a = smoothPosition('t', [1, 0], '2026-11-20T00:00:00.500Z')
  expect(a[0]).toBeGreaterThan(0)
  expect(a[0]).toBeLessThan(1)
  // 같은 측정을 다시 넣어도(렌더 두 번) 같은 값
  expect(smoothPosition('t', [1, 0], '2026-11-20T00:00:00.500Z')).toEqual(a)
})

test('좌표가 없는 위치(위치 미상)는 그대로 둔다', () => {
  const s = homeStretch(homeWardLayout(labLayout))
  const p: Position = {
    targetId: 'patient-tag-01',
    targetKind: 'patient_tag',
    emrPatientId: 'P-0002',
    x: null,
    y: null,
    zoneId: null,
    state: 'unknown',
    measuredAt: '2026-11-20T00:00:00Z',
    replay: false,
  }
  expect(stretchPositions([p], s)[0]).toBe(p)
})

test('출입 금지 칸 안의 위치는 가장 가까운 칸 밖(0.3 m)으로 옮긴다. 지도 밖으로는 안 보낸다', () => {
  const zone = {
    id: 'lounge',
    kind: 'corridor' as const,
    label: '관계자 외 출입 금지',
    polygon: [
      [-4.9, 0],
      [0, 0],
      [0, 17.6],
      [-4.9, 17.6],
    ] as [number, number][],
  }
  const bounds: [number, number, number, number] = [-4.9, 0, 14.6, 17.6]
  expect(keepOut([-1, 8], [zone], bounds)).toEqual([0.3, 8])
  // 칸 밖은 그대로
  expect(keepOut([3, 8], [zone], bounds)).toEqual([3, 8])
})
