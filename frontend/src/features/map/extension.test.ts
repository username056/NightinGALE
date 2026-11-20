import { expect, test } from 'vitest'
import type { Patient, Position, WardLayout } from '../../api/types.ts'
import lab from '../../mocks/data/lab-layout.json'
import { withDemoPositions } from './demoPositions.ts'
import { extendLayout, homeWardLayout, homeWardMapLabels, isRestrictedZone } from './extension.ts'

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

test('2병동 지도는 오른쪽(화장실)을 빼고 그리되 좌표·앵커는 그대로 둔다', () => {
  const withAnchors = {
    ...layout,
    anchors: [
      { id: 'A', x: 14.3, y: 7.75 },
      { id: 'B', x: 10.2, y: 8.09 },
      { id: 'C', x: 11.5, y: 0 },
    ],
  } as WardLayout
  const home = homeWardLayout(withAnchors)
  expect(home.bounds).toEqual([-4.9, 0, 14.6, 17.6])
  expect(home.anchors).toEqual(withAnchors.anchors)
  expect(zone(home, 'room-101')?.polygon).toEqual(zone(layout, 'room-101')?.polygon)
  expect(zone(home, 'room-303')?.polygon).toEqual(zone(layout, 'room-303')?.polygon)
  expect(zone(home, 'toilet')).toBeUndefined()
  expect(Math.max(...zone(home, 'corridor')!.polygon.map((c) => c[0]))).toBe(14.6)
  expect(JSON.stringify(home.plan)).not.toContain('19.5')
  // 위쪽 줄 방은 시연 병동처럼 크게
  expect(zone(home, 'staff-only')?.polygon).toContainEqual([0, 17.6])
  // 동쪽 병실(223·224호 등)은 붙이지 않는다
  expect(home.zones.some((z) => z.id.startsWith('ext-'))).toBe(false)
})

test('2병동 지도는 병실 문(222호·221호)을 두 배로 넓히고 옆 벽을 그만큼 줄인다', () => {
  const home = homeWardLayout(layout)
  const door = (id: string) => home.plan!.openings.find((o) => o.id === id)!
  const width = (o: { a: number[]; b: number[] }) => Math.abs(o.b[0] - o.a[0])
  expect(width(door('door-303'))).toBeCloseTo(1.8)
  expect(width(door('door-305'))).toBeCloseTo(1.8)
  const wall = (id: string) => home.plan!.walls.find((w) => w.id === id)
  // 222호 문 5.9~6.8 → 5.45~7.25, 왼쪽 벽은 5.45 에서 끝난다
  expect(wall('room303-front-left')?.b).toEqual([5.45, 8.1])
  expect(wall('room303-front-right')?.a).toEqual([7.25, 8.1])
  // 관계자 외 출입 금지 문은 그대로
  expect(width(door('door-staff'))).toBeCloseTo(2.3)
})

test('관계자 외 출입 금지는 위험 구역이다(이름 기준)', () => {
  expect(isRestrictedZone(zone(layout, 'staff-only')!)).toBe(true)
  expect(isRestrictedZone(zone(layout, 'room-101')!)).toBe(false)
})

test('2병동 지도 그림: 방 이름 바꾸기, 휴게실·비상계단 지우기, 출입 금지 문 위로, 화장실·넓은 복도(구역 id·좌표는 그대로)', () => {
  const home = homeWardLayout(layout)
  const map = homeWardMapLabels(home)
  expect(zone(map, 'room-303')?.label).toBe('221호')
  expect(zone(map, 'room-101')?.label).toBe('스테이션')
  expect(zone(map, 'lounge')?.label).toBe('관계자 외 출입 금지')
  // 휴게실·비상계단은 그리지 않는다
  expect(zone(map, 'staff-only')).toBeUndefined()
  expect(zone(map, 'stairs')).toBeUndefined()
  // 출입 금지 칸은 비상계단 자리까지(y 0~끝), 위험 표시
  const ys = (id: string) => zone(map, id)!.polygon.map((c) => c[1])
  expect(Math.min(...ys('lounge'))).toBe(0)
  expect(isRestrictedZone(zone(map, 'lounge')!)).toBe(true)
  // 출입 금지 이름은 칸 한가운데
  expect(zone(map, 'lounge')?.labelAt).toEqual([-2.45, 8.8])
  // 가로(x)는 서버 배치 그대로
  expect(zone(map, 'room-101')?.polygon.map((c) => c[0])).toEqual(
    zone(home, 'room-101')?.polygon.map((c) => c[0]),
  )
  // 빗금 벽체 → 화장실 칸(x 7.3~14.6)
  expect(map.plan!.solids.some((so) => so.id === 'block')).toBe(false)
  expect(zone(map, 'home-toilet')).toMatchObject({ kind: 'toilet', label: '화장실' })
  expect(zone(map, 'home-toilet')?.polygon.map((c) => c[0])).toEqual([7.3, 14.6, 14.6, 7.3])
  // 복도는 2.5 m → 5 m(y 6.85~11.85)
  expect(Math.min(...ys('corridor'))).toBe(6.85)
  // 오른쪽(화장실 앞)은 y 11.85 까지, 왼쪽은 옛 휴게실 자리까지 올라간다
  expect(zone(map, 'corridor')!.polygon).toContainEqual([14.6, 11.85])
  expect(Math.max(...ys('corridor'))).toBe(17.6)
  expect(Math.max(...ys('room-101'))).toBe(6.85)
  // 문: 출입 금지 칸 문은 오른쪽 벽(x 0) 위쪽, 복도 쪽 입구는 벽으로 막음. 휴게실 문·옛 출입 금지 문은 없음
  const door = (id: string) => map.plan!.openings.find((o) => o.id === id)
  // 출입 금지 문은 y 14 부터 맨 위 벽까지(위쪽 벽 없음)
  expect(door('door-restricted')).toMatchObject({ a: [0, 14], b: [0, 17.6] })
  expect(map.plan!.walls.some((w) => w.id === 'restricted-right-high')).toBe(false)
  expect(map.plan!.walls.find((w) => w.id === 'restricted-corridor')).toMatchObject({
    a: [0, 6.85],
    b: [0, 11.85],
  })
  expect(door('door-staff')).toBeUndefined()
  expect(door('door-lounge')).toBeUndefined()
  expect(door('door-toilet')).toMatchObject({ a: [9.75, 11.85], b: [12.15, 11.85] })
  // 221호(room-303) 문 2.7 m, 오른쪽 벽(7.3) 안쪽
  expect(door('door-303')).toMatchObject({ a: [4.3, 6.85], b: [7, 6.85], kind: 'swing' })
  expect(map.plan!.walls.find((w) => w.id === 'room303-front-left')?.b).toEqual([4.3, 6.85])
  expect(map.plan!.walls.find((w) => w.id === 'room303-front-right')?.a).toEqual([7, 6.85])
  // 옛 휴게실 자리는 복도에 합친다(ㄱ자). 스테이션은 복도 쪽 벽·문이 없고 이름은 남는다
  const inZone = (id: string, x: number, yy: number) => {
    const poly = zone(map, id)!.polygon
    let inside = false
    for (let i = 0, j = poly.length - 1; i < poly.length; j = i++) {
      const [xi, yi] = poly[i]
      const [xj, yj] = poly[j]
      if (yi > yy !== yj > yy && x < ((xj - xi) * (yy - yi)) / (yj - yi) + xi) inside = !inside
    }
    return inside
  }
  expect(inZone('corridor', 3, 15)).toBe(true)
  expect(inZone('corridor', 10, 15)).toBe(false)
  expect(door('door-305')).toBeUndefined()
  expect(map.plan!.walls.some((w) => w.id.startsWith('room305-front'))).toBe(false)
  expect(zone(map, 'room-101')?.label).toBe('스테이션')
  // 복도 이름은 가로 부분 가운데(벽 모서리에 걸리지 않게)
  expect(zone(map, 'corridor')?.labelAt).toEqual([7.3, 9.35])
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

test('위치가 없는 환자만 목 마커로: 222호 두 명은 휴게실 칸(staff-only), 나머지는 스테이션(room-101)', () => {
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
    'P-0001': 'room-101',
    'P-0003': 'staff-only',
    'P-0004': 'staff-only',
  })
})
