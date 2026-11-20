// 지도 넓히기(웹 표시 전용): 실측 도면(서버 기본 배치, x -4.9~19.5 · y 0~13.6) 동쪽에 병실·간호사실 등을 붙여 그린다.
// 기존 구역·좌표는 그대로 두고 바깥(x 19.5~32.5)에만 더하므로 위치 계산·구역 판정에는 영향이 없다(서버는 이 구역을 모른다).
// 서버 배치가 실측 도면일 때만 붙인다(다른 도면·목 배치는 그대로). 3·4병동 시연 화면이 쓴다.
// 2병동(내 병동)은 homeWardLayout: 오른쪽(화장실)을 빼고 그린다.
// 위쪽 줄 방(관계자 외 출입 금지·간호사실·처치실 등, y 10.6~13.6)은 3m 라 납작해 보여, 건물 북쪽 끝(y 13.6)만
// NORTH 로 올려 그린다. y 13.6 에 놓인 꼭짓점·벽 끝만 옮기므로 그 아래 좌표(앵커·침상·위치·다른 구역)는 그대로다.
import type { Coord, FloorPlan, PlanWall, WardLayout, Zone } from '../../api/types.ts'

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

/** 그릴 때의 동쪽 끝(221호 오른쪽 벽). 2병동은 이 너머(화장실)를 그리지 않는다 */
const CUT = 14.6

/** 북쪽 끝은 올리고, 동쪽 끝 너머는 당긴다 */
const fit = ([x, y]: Coord): Coord => [Math.min(x, CUT), y === TOP ? NORTH : y]
const fitAB = <T extends { a: Coord; b: Coord }>(w: T): T => ({ ...w, a: fit(w.a), b: fit(w.b) })
const hasLength = (w: { a: Coord; b: Coord }) => w.a[0] !== w.b[0] || w.a[1] !== w.b[1]
const hasArea = (polygon: Coord[]) => new Set(polygon.map((c) => c[0])).size > 1

/** 2병동 지도에서 크게 그릴 병실 문(222호·221호). 서버 도면의 문 id */
const ROOM_DOORS = ['door-303', 'door-305']
/** 병실 문 폭 배율(0.9 m → 1.8 m) */
const DOOR_SCALE = 2

/**
 * 문(벽 틈)을 가운데는 두고 폭만 scale 배로 넓힌다. 같은 줄의 벽 중 문 끝에 닿은 벽은 그만큼 줄이고, 길이가 없어지면 뺀다.
 * 가로·세로로 곧은 문만 다룬다(우리 도면은 모두 곧다). 그림 전용이라 위치 계산과는 상관없다
 */
function widenDoors(plan: FloorPlan, ids: string[], scale: number): FloorPlan {
  let walls: PlanWall[] = plan.walls
  const openings = plan.openings.map((o) => {
    if (!ids.includes(o.id)) return o
    const k = o.a[1] === o.b[1] ? 0 : 1 // 문이 놓인 축(0: 가로 문, 1: 세로 문)
    const line = o.a[1 - k]
    const u0 = Math.min(o.a[k], o.b[k])
    const u1 = Math.max(o.a[k], o.b[k])
    const half = ((u1 - u0) / 2) * scale
    const mid = (u0 + u1) / 2
    const n0 = Math.round((mid - half) * 1000) / 1000
    const n1 = Math.round((mid + half) * 1000) / 1000
    const at = (u: number): Coord => (k === 0 ? [u, line] : [line, u])
    walls = walls
      .map((w) => {
        if (w.a[1 - k] !== line || w.b[1 - k] !== line) return w
        const move = (c: Coord): Coord =>
          c[k] === u0
            ? at(Math.max(n0, Math.min(...[w.a[k], w.b[k]])))
            : c[k] === u1
              ? at(Math.min(n1, Math.max(...[w.a[k], w.b[k]])))
              : c
        return { ...w, a: move(w.a), b: move(w.b) }
      })
      .filter((w) => w.a[k] !== w.b[k] || w.a[1 - k] !== w.b[1 - k])
    // a → b 방향(문이 열리는 쪽 기준)은 그대로 둔다
    return o.a[k] <= o.b[k] ? { ...o, a: at(n0), b: at(n1) } : { ...o, a: at(n1), b: at(n0) }
  })
  return { ...plan, walls, openings }
}

/**
 * 2병동(내 병동) 지도: 실측 도면에서 오른쪽(화장실, x 14.6 = 221호 오른쪽 벽 너머)을 빼고, 위쪽 줄 방을 키우고,
 * 병실 문(222호·221호)을 두 배로 넓혀 그린다.
 * 그 너머 꼭짓점·벽 끝은 x 14.6 으로 당기고 폭이 없어지는 것(화장실·화장실 벽)은 뺀다. 좌표계·앵커(x 10.2~14.3)·침상·위치는 그대로다.
 * 실측 도면이 아니면 그대로
 */
export function homeWardLayout(layout: WardLayout): WardLayout {
  if (!isLabLayout(layout) || !layout.plan) return layout
  const plan = widenDoors(layout.plan, ROOM_DOORS, DOOR_SCALE)
  return {
    ...layout,
    bounds: [layout.bounds[0], layout.bounds[1], CUT, NORTH],
    zones: layout.zones
      .map((z) => ({ ...z, polygon: z.polygon.map(fit) }))
      .filter((z) => hasArea(z.polygon)),
    walls: layout.walls.map(fitAB).filter(hasLength),
    plan: {
      walls: plan.walls.map(fitAB).filter(hasLength),
      openings: plan.openings.map(fitAB).filter(hasLength),
      windows: plan.windows.map(fitAB).filter(hasLength),
      solids: plan.solids
        .map((so) => ({ ...so, polygon: so.polygon.map(fit) }))
        .filter((so) => hasArea(so.polygon)),
    },
  }
}

/** 관계자 외 출입 금지처럼 들어가면 안 되는 구역(2병동 지도에 위험 표시). 그리는 이름 기준 */
export function isRestrictedZone(z: Zone): boolean {
  return z.label.includes('출입 금지')
}

/** 2병동 지도에 그릴 이름(서버 구역 id → 이름). 서버 구역·좌표는 그대로고 그림의 이름만 바꾼다 */
const HOME_LABELS: Record<string, string> = {
  'room-303': '221호',
  'room-101': '스테이션',
  lounge: '관계자 외 출입 금지',
}
/** 2병동 지도에서 그리지 않는 구역(휴게실 자리는 빈 공간, 비상계단은 출입 금지 칸에 합친다) */
const HOME_HIDDEN = new Set(['staff-only', 'stairs'])
/** 관계자 외 출입 금지 칸(왼쪽 긴 칸)의 문: 오른쪽 벽(x 0) 위쪽, 빈 공간(옛 휴게실) 쪽으로 낸다(y) */
const RESTRICTED_DOOR: [number, number] = [14.0, 15.8]

/** 2병동 지도에서 휴게실(서버 staff-only)과 화장실(빗금 벽체 자리) 사이 벽. 아래 221호·스테이션 경계와 같은 줄 */
const LOUNGE_TOILET_X = 7.3
/** 위쪽 줄 방의 아래 벽(복도 쪽) */
const UPPER_FRONT_Y = 10.6
/** 아래쪽 병실의 앞 벽(복도 쪽) */
const LOWER_FRONT_Y = 8.1
/** 2병동 지도에서 복도를 넓혀 그릴 때 복도의 아래·위 끝(2.5 m → 5 m). 위·아래 방을 1.25 m 씩 줄인다 */
const WIDE_CORRIDOR: [number, number] = [6.85, 11.85]
/** 화장실 문(복도 쪽 벽의 틈, x) */
const TOILET_DOOR: [number, number] = [9.75, 12.15] // 2.4 m(가운데 10.95)
/** 2병동 지도의 221호(서버 room-303) 문: 2.7 m. 가운데를 두면 오른쪽 벽(x 7.3)을 넘어 벽 안쪽(0.3 m)으로 당겼다 */
const ROOM221_DOOR: [number, number] = [4.3, 7.0]

/**
 * 2병동 지도 그림용 이름·칸 바꾸기(homeWardLayout 뒤에 그릴 때만). 시연용 배치이고 서버 구역 id·좌표는 그대로다.
 *  - 구역 이름을 HOME_LABELS 로 바꾸고, 휴게실(staff-only)·비상계단(stairs)은 그리지 않는다
 *  - 관계자 외 출입 금지(왼쪽 긴 칸, lounge)는 비상계단 자리까지 아래로 늘린다. 복도와 트여 있던 입구는 벽으로 막고,
 *    오른쪽 벽 위쪽(RESTRICTED_DOOR)에 문을 낸다
 *  - 위쪽 줄: 옛 휴게실 자리(x 0~7.3)는 앞 벽을 없애 복도에 합친다(복도가 ㄱ자). 빗금 벽체와 남은 폭을 합친 x 7.3~14.6 은
 *    화장실이고 복도 쪽에 문을 낸다
 *  - 스테이션(room-101)은 복도 쪽 벽·문을 없애 트인 공간으로 그린다(이름·바닥색은 남겨 복도와 구분). 221호와 맞닿은 벽·바깥벽은 둔다
 *  - 복도를 넓힌다: 복도 아래 끝(y 8.1)·위 끝(y 10.6)에 놓인 꼭짓점·벽·문을 WIDE_CORRIDOR 로 옮겨, 위·아래 방이 그만큼 줄어든다
 * 위치·목 마커 배치는 바꾸기 전 배치를 쓴다(WardPage)
 */
export function homeWardMapLabels(layout: WardLayout): WardLayout {
  const restricted = layout.zones.find((z) => z.id === 'lounge')
  const block = layout.plan?.solids.find((so) => so.id === 'block')
  if (!layout.plan || !restricted || !block) return layout
  const plan = layout.plan
  const [west, , east, top] = layout.bounds
  const y = UPPER_FRONT_Y
  const rect = (x0: number, x1: number, y0: number, y1: number): Coord[] => [
    [x0, y0],
    [x1, y0],
    [x1, y1],
    [x0, y1],
  ]
  // 서버 도면의 벽 중 다시 그리는 것: 위쪽 줄 앞 벽·빗금 벽체 테두리·출입 금지 칸 오른쪽 벽·비상계단 위 벽
  const replaced = new Set([
    'staff-front',
    'block-left',
    'block-bottom',
    'staff-left',
    'stairs-top',
    // 스테이션 복도 쪽 벽(문 양옆)
    'room305-front-left',
    'room305-front-right',
  ])
  // 복도 + 옛 휴게실 자리(ㄱ자)
  const corridor: Coord[] = [
    [0, LOWER_FRONT_Y],
    [east, LOWER_FRONT_Y],
    [east, y],
    [LOUNGE_TOILET_X, y],
    [LOUNGE_TOILET_X, top],
    [0, top],
  ]
  const drawn: WardLayout = {
    ...layout,
    zones: [
      ...layout.zones
        .filter((z) => !HOME_HIDDEN.has(z.id))
        .map((z) =>
          z.id === 'lounge'
            ? {
                ...z,
                label: HOME_LABELS[z.id],
                polygon: rect(west, 0, 0, top),
                // 깊은 칸이라 기본은 위쪽 벽 근처에 이름을 둔다. 출입 금지는 칸 한가운데에
                labelAt: [west / 2, top / 2] as Coord,
              }
            : z.id === 'corridor'
              ? // ㄱ자라 가운데가 화장실 벽 모서리에 걸린다. 이름은 넓은 가로 부분 가운데(221호 문 위)에
                {
                  ...z,
                  polygon: corridor,
                  labelAt: [LOUNGE_TOILET_X, (LOWER_FRONT_Y + y) / 2] as Coord,
                }
              : HOME_LABELS[z.id]
                ? { ...z, label: HOME_LABELS[z.id] }
                : z,
        ),
      {
        id: 'home-toilet',
        kind: 'toilet',
        label: '화장실',
        polygon: rect(LOUNGE_TOILET_X, east, y, top),
      },
    ],
    plan: {
      ...plan,
      solids: plan.solids.filter((so) => so.id !== 'block'),
      walls: [
        ...plan.walls
          .filter((w) => !replaced.has(w.id))
          .map((w) =>
            // 221호 문 양옆 벽을 넓힌 문에 맞춘다
            w.id === 'room303-front-left'
              ? { ...w, b: [ROOM221_DOOR[0], LOWER_FRONT_Y] as Coord }
              : w.id === 'room303-front-right'
                ? { ...w, a: [ROOM221_DOOR[1], LOWER_FRONT_Y] as Coord }
                : w,
          ),
        // 위쪽 줄 앞 벽: 옛 휴게실 자리는 복도로 트고, 화장실 앞만 문 양옆으로
        wall('toilet-front-left', [LOUNGE_TOILET_X, y], [TOILET_DOOR[0], y]),
        wall('toilet-front-right', [TOILET_DOOR[1], y], [east, y]),
        wall('lounge-toilet', [LOUNGE_TOILET_X, y], [LOUNGE_TOILET_X, top]),
        // 출입 금지 칸 오른쪽 벽: 복도 쪽 입구를 막고 위쪽에만 문
        wall('restricted-corridor', [0, LOWER_FRONT_Y], [0, y], 0.25),
        wall('restricted-right-low', [0, y], [0, RESTRICTED_DOOR[0]], 0.25),
        wall('restricted-right-high', [0, RESTRICTED_DOOR[1]], [0, top], 0.25),
      ],
      openings: [
        ...plan.openings
          .filter((o) => o.id !== 'door-staff' && o.id !== 'door-305')
          .map((o) =>
            o.id === 'door-303'
              ? {
                  ...o,
                  a: [ROOM221_DOOR[0], LOWER_FRONT_Y] as Coord,
                  b: [ROOM221_DOOR[1], LOWER_FRONT_Y] as Coord,
                  // 화장실처럼 여닫이(미닫이였음). side -1: 병실 안쪽으로 열린다
                  kind: 'swing' as const,
                  side: -1 as const,
                }
              : o,
          ),
        {
          id: 'door-toilet',
          a: [TOILET_DOOR[0], y],
          b: [TOILET_DOOR[1], y],
          kind: 'swing',
          side: 1,
        },
        {
          id: 'door-restricted',
          a: [0, RESTRICTED_DOOR[0]],
          b: [0, RESTRICTED_DOOR[1]],
          kind: 'double',
          side: 1,
        },
      ],
    },
  }
  return widenCorridor(drawn)
}

/** 복도 아래·위 끝 선(y 8.1·10.6)에 놓인 점을 WIDE_CORRIDOR 로 옮긴다(그림 전용) */
function widenCorridor(layout: WardLayout): WardLayout {
  const move = ([x, cy]: Coord): Coord => [
    x,
    cy === LOWER_FRONT_Y ? WIDE_CORRIDOR[0] : cy === UPPER_FRONT_Y ? WIDE_CORRIDOR[1] : cy,
  ]
  const moveAB = <T extends { a: Coord; b: Coord }>(w: T): T => ({
    ...w,
    a: move(w.a),
    b: move(w.b),
  })
  const plan = layout.plan as FloorPlan
  return {
    ...layout,
    zones: layout.zones.map((z) => ({ ...z, polygon: z.polygon.map(move) })),
    walls: layout.walls.map(moveAB),
    plan: {
      walls: plan.walls.map(moveAB),
      openings: plan.openings.map(moveAB),
      windows: plan.windows.map(moveAB),
      solids: plan.solids.map((so) => ({ ...so, polygon: so.polygon.map(move) })),
    },
  }
}
