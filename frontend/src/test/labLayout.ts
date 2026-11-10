// 테스트용 평면도 배치. 공통 도면 mocks/data/lab-layout.json(백엔드 기본 배치와 같은 것)을 WardLayout 으로 바꾼다.
// 목 실험실 모드를 지우며 mocks/labLayout.ts 는 없앴고, 평면도(plan) 표현 테스트만 이 배치를 쓴다.
import type { Coord, FloorPlan, WardLayout, Zone } from '../api/types.ts'
import lab from '../mocks/data/lab-layout.json'

const pair = (v: number[]): Coord => [v[0], v[1]]

const plan: FloorPlan = {
  walls: lab.plan.walls.map((w) => ({ ...w, a: pair(w.a), b: pair(w.b) })),
  windows: lab.plan.windows.map((w) => ({ ...w, a: pair(w.a), b: pair(w.b) })),
  openings: lab.plan.openings.map((o) => ({
    id: o.id,
    a: pair(o.a),
    b: pair(o.b),
    kind: o.kind as FloorPlan['openings'][number]['kind'],
    side: o.side === 1 ? 1 : -1,
  })),
  solids: lab.plan.solids.map((s) => ({ id: s.id, polygon: s.polygon.map(pair) })),
}

export const labLayout: WardLayout = {
  configVersion: lab.configVersion,
  unit: 'm',
  bounds: [lab.bounds[0], lab.bounds[1], lab.bounds[2], lab.bounds[3]],
  zones: lab.zones.map((z) => ({
    id: z.id,
    kind: z.kind as Zone['kind'],
    label: z.label,
    polygon: z.polygon.map(pair),
  })),
  // 벽·문은 plan 으로 그린다
  walls: [],
  anchors: [],
  beds: [],
  doors: [],
  mmwaveSensors: [],
  plan,
  signalAnchors: lab.signalAnchors,
}
