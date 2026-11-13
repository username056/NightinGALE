// 지도 넓히기(웹 표시 전용): 실측 도면(서버 기본 배치, x -4.9~19.5 · y 0~13.6) 동쪽에 병실·간호사실 등을 붙여 그린다.
// 기존 구역·좌표는 그대로 두고 바깥(x 19.5~32.5)에만 더하므로 위치 계산·구역 판정에는 영향이 없다(서버는 이 구역을 모른다).
// 서버 배치가 실측 도면일 때만 붙인다(다른 도면·목 배치는 그대로).
// 위쪽 줄 방(관계자 외 출입 금지·간호사실·처치실 등, y 10.6~13.6)은 3m 라 납작해 보여, 건물 북쪽 끝(y 13.6)만
// NORTH 로 올려 그린다. y 13.6 에 놓인 꼭짓점·벽 끝만 옮기므로 그 아래 좌표(앵커·침상·위치·다른 구역)는 그대로다.
import type { Coord, FloorPlan, WardLayout, Zone } from '../../api/types.ts'

const EAST = 32.5
/** 실측 도면의 북쪽 끝 */
const TOP = 13.6
/** 그릴 때의 북쪽 끝. 위쪽 줄 방이 3m → 7m 가 된다 */
const NORTH = 17.6

/** 북쪽 끝(y 13.6)에 놓인 점만 NORTH 로 올린다 */
const lift = ([x, y]: Coord): Coord => [x, y === TOP ? NORTH : y]
const liftAB = <T extends { a: Coord; b: Coord }>(w: T): T => ({ ...w, a: lift(w.a), b: lift(w.b) })

const ZONES: Zone[] = [
  zone('ext-room-223', 'room', '223호', [19.5, 0], [26, 8.1]),
  zone('ext-room-224', 'room', '224호', [26, 0], [EAST, 8.1]),
  zone('ext-corridor', 'corridor', '복도', [19.5, 8.1], [EAST, 10.6]),
  zone('ext-nurse-station', 'room', '간호사실', [19.5, 10.6], [26.5, 13.6]),
  zone('ext-treatment', 'room', '처치실', [26.5, 10.6], [EAST, 13.6]),
]

function zone(
  id: string,
  kind: Zone['kind'],
  label: string,
  [x0, y0]: [number, number],
  [x1, y1]: [number, number],
): Zone {
  return {
    id,
    kind,
    label,
    polygon: [
      [x0, y0],
      [x1, y0],
      [x1, y1],
      [x0, y1],
    ],
  }
}

const wall = (id: string, a: [number, number], b: [number, number], thickness = 0.15) => ({
  id,
  a,
  b,
  thickness,
})

/** 실측 도면(오른쪽 끝이 화장실·x 19.5)인지 */
export function isLabLayout(layout: WardLayout): boolean {
  return (
    layout.bounds[2] === 19.5 &&
    layout.zones.some((z) => z.id === 'toilet') &&
    !layout.zones.some((z) => z.id.startsWith('ext-'))
  )
}

/** 실측 도면이면 동쪽에 병실·복도·간호사실·처치실을 붙인 배치를 돌려준다. 아니면 그대로 */
export function extendLayout(layout: WardLayout): WardLayout {
  if (!isLabLayout(layout) || !layout.plan) return layout
  const extended = extendEast(layout, layout.plan)
  const plan = extended.plan as FloorPlan
  return {
    ...extended,
    bounds: [extended.bounds[0], extended.bounds[1], extended.bounds[2], NORTH],
    zones: extended.zones.map((z) => ({ ...z, polygon: z.polygon.map(lift) })),
    walls: extended.walls.map(liftAB),
    plan: {
      walls: plan.walls.map(liftAB),
      openings: plan.openings.map(liftAB),
      windows: plan.windows.map(liftAB),
      solids: plan.solids.map((so) => ({ ...so, polygon: so.polygon.map(lift) })),
    },
  }
}

function extendEast(layout: WardLayout, plan: FloorPlan): WardLayout {
  const keep = plan.walls.filter(
    (w) => !['outer-bottom', 'outer-top', 'outer-right'].includes(w.id),
  )
  return {
    ...layout,
    bounds: [layout.bounds[0], layout.bounds[1], EAST, layout.bounds[3]],
    zones: [...layout.zones, ...ZONES],
    plan: {
      ...plan,
      walls: [
        ...keep,
        // 바깥 벽을 동쪽 끝까지 늘린다. 예전 오른쪽 벽은 복도 자리만 터서 이어지게
        wall('outer-bottom', [layout.bounds[0], 0], [EAST, 0], 0.25),
        wall('outer-top', [EAST, 13.6], [layout.bounds[0], 13.6], 0.25),
        wall('outer-right', [EAST, 0], [EAST, 13.6], 0.25),
        wall('toilet-right', [19.5, 0], [19.5, 8.1], 0.25),
        wall('block-right', [19.5, 10.6], [19.5, 13.6], 0.25),
        // 223·224호
        wall('room223-224', [26, 0], [26, 8.1]),
        wall('room223-front-left', [19.5, 8.1], [24.6, 8.1]),
        wall('room223-front-right', [25.5, 8.1], [26, 8.1]),
        wall('room224-front-left', [26, 8.1], [31.1, 8.1]),
        wall('room224-front-right', [32, 8.1], [EAST, 8.1]),
        // 간호사실·처치실
        wall('station-front-left', [19.5, 10.6], [21.5, 10.6]),
        wall('station-front-right', [24.5, 10.6], [26.5, 10.6]),
        wall('treatment-front-left', [26.5, 10.6], [27.2, 10.6]),
        wall('treatment-front-right', [28.4, 10.6], [EAST, 10.6]),
        wall('station-treatment', [26.5, 10.6], [26.5, 13.6]),
      ],
      openings: [
        ...plan.openings,
        { id: 'door-223', a: [24.6, 8.1], b: [25.5, 8.1], kind: 'sliding', side: -1 },
        { id: 'door-224', a: [31.1, 8.1], b: [32, 8.1], kind: 'sliding', side: -1 },
        { id: 'door-station', a: [21.5, 10.6], b: [24.5, 10.6], kind: 'double', side: 1 },
        { id: 'door-treatment', a: [27.2, 10.6], b: [28.4, 10.6], kind: 'swing', side: 1 },
      ],
      windows: [
        ...plan.windows,
        wall('win-223', [20.6, 0], [24.8, 0], 0.25),
        wall('win-224', [27.1, 0], [31.3, 0], 0.25),
      ],
    },
  }
}
