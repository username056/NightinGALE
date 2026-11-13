// 시연용 병동(3·4병동). 서버에는 없는 병동이라 웹에서만 목 환자 4명씩을 같은 지도(내 병동 도면)에 세워 보인다.
// 병실 이름은 층에 맞춰 바꾼다(2병동 221호 → 3병동 321호). 위치는 움직이지 않는다
import type { Patient, Position, WardLayout } from '../../api/types.ts'

interface DemoPatient {
  id: string
  name: string
  /** 도면 구역 id */
  zoneId: string
  bed: number | null
  fallHighRisk: boolean
  at: [number, number]
}

export interface DemoWard {
  id: string
  level: number
  name: string
  patients: DemoPatient[]
}

export const DEMO_WARDS: Record<string, DemoWard> = {
  'demo-3': {
    id: 'demo-3',
    level: 3,
    name: '3병동',
    patients: [
      {
        id: 'D3-01',
        name: '강춘자',
        zoneId: 'room-101',
        bed: 1,
        fallHighRisk: true,
        at: [9.6, 3.0],
      },
      {
        id: 'D3-02',
        name: '윤덕희',
        zoneId: 'room-101',
        bed: 2,
        fallHighRisk: false,
        at: [12.4, 3.0],
      },
      {
        id: 'D3-03',
        name: '오분이',
        zoneId: 'room-303',
        bed: 1,
        fallHighRisk: false,
        at: [3.6, 3.0],
      },
      {
        id: 'D3-04',
        name: '송명자',
        zoneId: 'lounge',
        bed: null,
        fallHighRisk: true,
        at: [-2.4, 10.0],
      },
    ],
  },
  'demo-4': {
    id: 'demo-4',
    level: 4,
    name: '4병동',
    patients: [
      {
        id: 'D4-01',
        name: '서영순',
        zoneId: 'room-101',
        bed: 1,
        fallHighRisk: true,
        at: [11.0, 3.2],
      },
      {
        id: 'D4-02',
        name: '문옥자',
        zoneId: 'ext-room-223',
        bed: 1,
        fallHighRisk: false,
        at: [22.7, 3.0],
      },
      {
        id: 'D4-03',
        name: '장복순',
        zoneId: 'ext-room-224',
        bed: 2,
        fallHighRisk: true,
        at: [29.2, 3.0],
      },
      {
        id: 'D4-04',
        name: '임순례',
        zoneId: 'corridor',
        bed: null,
        fallHighRisk: false,
        at: [16.0, 9.3],
      },
    ],
  },
}

/** 2병동 도면의 병실 이름(2xx호)을 그 층 번호로 바꾼다 */
export function relabelForFloor(layout: WardLayout, level: number): WardLayout {
  return {
    ...layout,
    zones: layout.zones.map((z) => ({
      ...z,
      label: z.label.replace(/^2(\d\d)호$/, `${level}$1호`),
    })),
  }
}

/** 목 환자의 명단과 위치. 병실 이름은 바꾼 도면의 구역 이름을 쓴다 */
export function demoPeople(ward: DemoWard, layout: WardLayout, nowMs: number) {
  const at = new Date(nowMs).toISOString()
  const room = (zoneId: string) => layout.zones.find((z) => z.id === zoneId)
  const patients: Patient[] = ward.patients.map((p) => {
    const z = room(p.zoneId)
    const inRoom = z?.kind === 'room'
    return {
      emrPatientId: p.id,
      name: p.name,
      zoneId: p.zoneId,
      roomLabel: inRoom
        ? (z?.label ?? '')
        : `${ward.level}${['21', '22', '23', '24'][ward.patients.indexOf(p) % 4]}호`,
      bedLabel: p.bed !== null ? `${p.bed}번 침상` : '',
      fallHighRisk: p.fallHighRisk,
      tagId: null,
    }
  })
  const positions: Position[] = ward.patients.map((p) => ({
    targetId: `demo-${p.id}`,
    targetKind: 'patient_tag',
    emrPatientId: p.id,
    x: p.at[0],
    y: p.at[1],
    zoneId: p.zoneId,
    state: 'valid',
    measuredAt: at,
    replay: false,
  }))
  return { patients, positions }
}
