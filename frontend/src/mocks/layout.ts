// 목 도면. backend/tools/uwb_sim/layouts/sim-layout-01.json 을 복사해 스냅샷 layout 으로 바꾼다.
// sim-layout 에 없는 항목(병실 이름, 307호·화장실 구역, 침상, 출입문, mmWave)은 임시로 더한다(계획서 2절).
// 실제 형식은 백엔드·UWB 팀과 정하면 바꾼다.
import type { Bed, Door, MmwaveSensor, Wall, WardLayout, Zone, ZoneKind } from '../api/types.ts'
import sim from './data/sim-layout-01.json'

type Pair = [number, number]

export interface SimLayout {
  config_version: string
  space: {
    unit: string
    bounds: number[]
    zones: { id: string; polygon: number[][] }[]
    walls: { id: string; a: number[]; b: number[] }[]
  }
  anchors: { id: string; x: number; y: number }[]
}

const SIM_ZONES: Record<string, { kind: ZoneKind; label: string }> = {
  'room-101': { kind: 'room', label: '305호' },
  corridor: { kind: 'corridor', label: '복도' },
  'exit-door': { kind: 'exit', label: '출입문' },
}

// ---- 임시 추가 ----

const EXTRA_ZONES: Zone[] = [
  {
    id: 'room-307',
    kind: 'room',
    label: '307호',
    polygon: [
      [4, 2.4],
      [8, 2.4],
      [8, 7.4],
      [4, 7.4],
    ],
  },
  {
    id: 'toilet',
    kind: 'toilet',
    label: '화장실',
    polygon: [
      [8, 2.4],
      [11, 2.4],
      [11, 7.4],
      [8, 7.4],
    ],
  },
]

const EXTRA_WALLS: Wall[] = [
  { id: 'room307-front-left', a: [4, 2.4], b: [5.5, 2.4] },
  { id: 'room307-front-right', a: [6.5, 2.4], b: [8, 2.4] },
  { id: 'room307-side', a: [8, 2.4], b: [8, 7.4] },
  { id: 'toilet-front-left', a: [8, 2.4], b: [9.2, 2.4] },
  { id: 'toilet-front-right', a: [10.2, 2.4], b: [11, 2.4] },
  { id: 'toilet-side', a: [11, 2.4], b: [11, 7.4] },
]

const BEDS: Bed[] = [
  { id: 'bed-305-1', zoneId: 'room-101', label: '1번 침상', x: 1, y: 5.6, radiusM: 1.5 },
  { id: 'bed-305-2', zoneId: 'room-101', label: '2번 침상', x: 3, y: 5.6, radiusM: 1.5 },
  { id: 'bed-307-1', zoneId: 'room-307', label: '1번 침상', x: 6, y: 5.6, radiusM: 1.5 },
]

const DOORS: Door[] = [
  { id: 'exit-main', zoneId: 'exit-door', a: [11, 0], b: [11, 2.4], approachRadiusM: 3 },
]

const MMWAVE: MmwaveSensor[] = [
  { id: 'mmwave-305-2', x: 3, y: 6.8 },
  { id: 'mmwave-307-1', x: 6, y: 6.8 },
]

const pair = (v: number[]): Pair => [v[0], v[1]]

export function toWardLayout(s: SimLayout): WardLayout {
  const [minX, minY, maxX, maxY] = s.space.bounds
  return {
    configVersion: `${s.config_version}+dashboard-mock`,
    unit: 'm',
    bounds: [minX, minY, maxX, maxY],
    zones: [
      ...s.space.zones.map((z) => ({
        id: z.id,
        kind: SIM_ZONES[z.id]?.kind ?? 'room',
        label: SIM_ZONES[z.id]?.label ?? z.id,
        polygon: z.polygon.map(pair),
      })),
      ...EXTRA_ZONES,
    ],
    walls: [
      ...s.space.walls.map((w) => ({ id: w.id, a: pair(w.a), b: pair(w.b) })),
      ...EXTRA_WALLS,
    ],
    anchors: s.anchors.map((a) => ({ id: a.id, x: a.x, y: a.y })),
    beds: BEDS,
    doors: DOORS,
    mmwaveSensors: MMWAVE,
  }
}

export const mockLayout: WardLayout = toWardLayout(sim)
