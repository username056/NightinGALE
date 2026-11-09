// 실험실 도면(목 실험실 모드). 도형은 data/lab-layout.json 에 있고, ng-relay(--layout)도 같은 파일로 벽 통과를 검사한다.
// 구조는 room_ver1.pdf: 아래 병실 두 칸(왼쪽 303호, 오른쪽 305호 = 실험 방) · 가운데 복도 ·
// 위 왼쪽 관계자 외 출입 금지(B 바로 뒤 양여닫이 문) · 위 오른쪽 막힌 벽체. 건축 평면도처럼 그린다(layout.plan).
// 305호(7.3 × 8.1 m)는 앵커 실측에서 정했다: 오른쪽 벽은 A 에서 0.3 m, 아래 벽에 C, 복도 벽에 B.
// 303호는 균형용으로 같은 크기를 붙였다. 병실 문은 미닫이, 병실 바깥벽에 창. 그 밖의 치수는 대략값이다.
// 지도 좌표 = 앵커 좌표(A 원점, A→B 가 +x, 방 안쪽이 +y)를 mapTransform(180° 회전 + 이동)으로 바꾼 것. 앵커는 그리지 않는다.
import type { Coord, FloorPlan, WardLayout, Zone } from '../api/types.ts'
import lab from './data/lab-layout.json'

const pair = (v: number[]): Coord => [v[0], v[1]]

/** 앵커 좌표 → 지도 좌표 */
export function toMap(x: number, y: number): { x: number; y: number } {
  const { tx, ty, rotDeg } = lab.mapTransform
  const t = (rotDeg * Math.PI) / 180
  return { x: tx + Math.cos(t) * x - Math.sin(t) * y, y: ty + Math.sin(t) * x + Math.cos(t) * y }
}

/** 실측 앵커 위치(지도 좌표). 지도에는 그리지 않는다 */
export const LAB_ANCHORS = Object.entries(lab.anchorsMeasured).map(([id, [x, y]]) => ({
  id,
  ...toMap(x, y),
}))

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
  // 앵커 A 는 낙상 게이트웨이라 거리가 FD-01 로 오고 anchorId 가 게이트웨이 ID(c33-02)다
  signalAnchors: lab.signalAnchors,
}
