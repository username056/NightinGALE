import { expect, test } from 'vitest'
import type { Patient, Position, WardLayout } from '../../api/types.ts'
import lab from '../../mocks/data/lab-layout.json'
import { withDemoPositions } from './demoPositions.ts'
import { extendLayout } from './extension.ts'

const layout = {
  ...lab,
  unit: 'm',
  walls: [],
  anchors: [],
  beds: [],
  doors: [],
  mmwaveSensors: [],
} as unknown as WardLayout
const zone = (l: WardLayout, id: string) => l.zones.find((z) => z.id === id)

test('실측 도면은 동쪽에 병실·간호사실을 붙이고 기존 구역 좌표는 그대로 둔다', () => {
  const ext = extendLayout(layout)
  expect(ext.bounds).toEqual([-4.9, 0, 32.5, 17.6])
  expect(zone(ext, 'room-101')?.polygon).toEqual(zone(layout, 'room-101')?.polygon)
  expect(zone(ext, 'corridor')?.polygon).toEqual(zone(layout, 'corridor')?.polygon)
  expect(ext.zones.map((z) => z.label)).toEqual(
    expect.arrayContaining(['223호', '224호', '간호사실', '처치실']),
  )
  // 두 번 붙이지 않는다
  expect(extendLayout(ext).zones).toHaveLength(ext.zones.length)
})

test('위쪽 줄 방은 북쪽 끝(y 13.6)만 올려 크게 그리고 그 아래 꼭짓점은 그대로 둔다', () => {
  const ext = extendLayout(layout)
  expect(zone(ext, 'staff-only')?.polygon).toEqual([
    [0, 10.6],
    [11.35, 10.6],
    [11.35, 17.6],
    [0, 17.6],
  ])
  expect(zone(ext, 'lounge')?.polygon).toEqual([
    [-4.9, 5.7],
    [0, 5.7],
    [0, 17.6],
    [-4.9, 17.6],
  ])
  expect(zone(ext, 'ext-nurse-station')?.polygon[0]).toEqual([19.5, 10.6])
  // 북쪽 끝 말고는 13.6 이 남지 않는다(벽이 끊기지 않게)
  expect(JSON.stringify(ext.plan)).not.toContain('13.6')
})

test('다른 도면은 그대로 둔다', () => {
  const other = { ...layout, bounds: [0, 0, 10, 10] } as WardLayout
  expect(extendLayout(other)).toBe(other)
})

const patient = (id: string, room: string): Patient => ({
  emrPatientId: id,
  name: id,
  zoneId: '',
  roomLabel: room,
  bedLabel: '',
  fallHighRisk: false,
  tagId: null,
})

test('위치가 없는 환자만 목 마커로: 222호 두 명은 병실, 나머지는 휴게실', () => {
  const labeled = {
    ...layout,
    zones: layout.zones.map((z) => (z.id === 'room-303' ? { ...z, label: '222호' } : z)),
  }
  const real: Position = {
    targetId: 'patient-tag-01',
    targetKind: 'patient_tag',
    emrPatientId: 'P-0002',
    x: 11,
    y: 6,
    zoneId: 'room-101',
    state: 'valid',
    measuredAt: '2026-11-13T00:00:00Z',
    replay: false,
  }
  const out = withDemoPositions(
    [real],
    [
      patient('P-0002', '221호'),
      patient('P-0001', '221호'),
      patient('P-0003', '222호'),
      patient('P-0004', '222호'),
    ],
    labeled,
    Date.parse('2026-11-13T00:00:00Z'),
  )
  expect(out).toHaveLength(4)
  expect(out[0]).toBe(real)
  const zoneOf = Object.fromEntries(out.map((p) => [p.emrPatientId, p.zoneId]))
  expect(zoneOf).toEqual({
    'P-0002': 'room-101',
    'P-0001': 'lounge',
    'P-0003': 'room-303',
    'P-0004': 'room-303',
  })
})
