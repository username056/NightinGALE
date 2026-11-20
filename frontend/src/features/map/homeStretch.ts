// 2병동 지도 시연 표시(웹 그림 전용): 실험 방(앵커 3개가 둘러싼 범위)에서의 태그 움직임을 2병동 지도 전체로 늘려 보여 준다.
// 서버 위치·구역 판정·경보는 그대로고, 2병동 화면에 그리는 위치만 바꾼다.
//  - 늘리기: 공통 도면(mocks/data/lab-layout.json)의 앵커 실측 좌표를 지도 좌표로 바꾼 뒤, 앵커가 둘러싼 사각형을
//    지도 전체에 가로·세로 같은 비율로 맞춘다. 앵커 A 쪽(오른쪽 위)을 지도 오른쪽 위 모서리에, 세로는 지도 높이에 꽉 채운다
//    (벽에서 MARGIN 안쪽). 앵커를 옮겨 도면의 좌표가 바뀌면 함께 따라간다
//  - 부드럽게: 1€ 필터(Casiez 2012). 느리게 움직이면 강하게, 빠르면 약하게 거른다. 붙잡았다 놓지 않아 점프가 없다.
//    11/20 실험 방 기록으로 정함(min_cutoff 0.1, beta 0.2): 정지 최대 흔들림 0.69 → 0.52 m, 걷기 평균 지연 0.15 m
import type { Anchor, Coord, Position, WardLayout, Zone } from '../../api/types.ts'
import lab from '../../mocks/data/lab-layout.json'

/** 지도 벽에서 띄울 거리(m) */
const MARGIN = 0.3

/** 공통 도면의 앵커 실측 좌표 → 지도 좌표 */
function labAnchorsOnMap(): Record<string, Coord> {
  const { tx, ty, rotDeg } = lab.mapTransform
  const r = (rotDeg * Math.PI) / 180
  const c = Math.cos(r)
  const s = Math.sin(r)
  const out: Record<string, Coord> = {}
  for (const [id, [x, y]] of Object.entries(lab.anchorsMeasured as Record<string, number[]>)) {
    out[id] = [tx + c * x - s * y, ty + s * x + c * y]
  }
  return out
}

/** 공통 도면의 앵커를 지도 좌표 그대로(늘리지 않고) */
export function labAnchors(): Anchor[] {
  return Object.entries(labAnchorsOnMap()).map(([id, [x, y]]) => ({
    id,
    x: Math.round(x * 1000) / 1000,
    y: Math.round(y * 1000) / 1000,
  }))
}

export interface HomeStretch {
  /** 지도 좌표 → 늘린 지도 좌표 */
  map(p: Coord): Coord
  /** 늘린 자리의 앵커(지도에 그림) */
  anchors: Anchor[]
}

/** layout 은 2병동 그림 배치(homeWardLayout 결과). 앵커가 없거나 폭이 없으면 null(늘리지 않음) */
export function homeStretch(layout: WardLayout): HomeStretch | null {
  const pts = labAnchorsOnMap()
  const xs = Object.values(pts).map((p) => p[0])
  const ys = Object.values(pts).map((p) => p[1])
  if (xs.length < 2) return null
  const [x0, x1, y0, y1] = [Math.min(...xs), Math.max(...xs), Math.min(...ys), Math.max(...ys)]
  const [west, south, east, north] = layout.bounds
  if (x1 - x0 <= 0 || y1 - y0 <= 0) return null
  // 세로를 꽉 채우는 배율(가로가 넘치면 가로에 맞춘다)
  const k = Math.min(
    (north - south - 2 * MARGIN) / (y1 - y0),
    (east - west - 2 * MARGIN) / (x1 - x0),
  )
  const right = east - MARGIN
  const top = north - MARGIN
  const clampX = (v: number) => Math.min(Math.max(v, west + MARGIN), east - MARGIN)
  const clampY = (v: number) => Math.min(Math.max(v, south + MARGIN), north - MARGIN)
  const map = ([x, y]: Coord): Coord => [
    Math.round(clampX(right - (x1 - x) * k) * 1000) / 1000,
    Math.round(clampY(top - (y1 - y) * k) * 1000) / 1000,
  ]
  const anchors = Object.entries(pts).map(([id, p]) => {
    const [x, y] = map(p)
    return { id, x, y }
  })
  return { map, anchors }
}

// ---- 1€ 필터 ----

const MIN_CUTOFF = 0.1
const BETA = 0.2
const D_CUTOFF = 1

interface Filter {
  x: Coord
  dx: Coord
  at: number
  /** 마지막으로 거른 측정(같은 측정을 두 번 넣지 않게. React 개발 모드는 렌더를 두 번 한다) */
  key: string
  out: Coord
}

const alpha = (cutoff: number, dt: number) => {
  const r = 2 * Math.PI * cutoff * dt
  return r / (r + 1)
}

/** 태그별 필터 상태. 화면 표시용이라 모듈에 둔다(페이지를 다시 열면 처음부터) */
const filters = new Map<string, Filter>()

/** 위치 하나를 거른다. 측정 시각(measuredAt)이 같으면 앞서 거른 값을 그대로 돌려준다 */
export function smoothPosition(id: string, p: Coord, measuredAt: string): Coord {
  const at = Date.parse(measuredAt) / 1000
  const key = `${measuredAt}|${p[0]}|${p[1]}`
  const f = filters.get(id)
  if (f && f.key === key) return f.out
  const dt = f ? at - f.at : 0
  // 처음이거나 오래 끊겼다 다시 오면(10초) 그 자리에서 다시 시작한다. 시각이 거꾸로면 그대로 받는다
  if (!f || !(dt > 0) || dt > 10) {
    filters.set(id, { x: p, dx: [0, 0], at, key, out: p })
    return p
  }
  const v: Coord = [(p[0] - f.x[0]) / dt, (p[1] - f.x[1]) / dt]
  const ad = alpha(D_CUTOFF, dt)
  const dx: Coord = [ad * v[0] + (1 - ad) * f.dx[0], ad * v[1] + (1 - ad) * f.dx[1]]
  const a = alpha(MIN_CUTOFF + BETA * Math.hypot(dx[0], dx[1]), dt)
  const x: Coord = [a * p[0] + (1 - a) * f.x[0], a * p[1] + (1 - a) * f.x[1]]
  const out: Coord = [Math.round(x[0] * 1000) / 1000, Math.round(x[1] * 1000) / 1000]
  filters.set(id, { x, dx, at, key, out })
  return out
}

/** 테스트용: 필터 상태 비우기 */
export function resetSmoothing(): void {
  filters.clear()
}

/**
 * 실제 위치(서버) → 2병동 지도에 그릴 위치: (smooth 면 거른 뒤) 늘린다. 좌표가 없는 위치(stale·unknown 좌표 없음)는 그대로
 */
export function stretchPositions(
  positions: Position[],
  stretch: HomeStretch | null,
  smooth = false,
): Position[] {
  if (!stretch) return positions
  return positions.map((p) => {
    if (p.x === null || p.y === null) return p
    const at: Coord = smooth ? smoothPosition(p.targetId, [p.x, p.y], p.measuredAt) : [p.x, p.y]
    const [x, y] = stretch.map(at)
    return { ...p, x, y }
  })
}

/** 출입 금지 칸 경계에서 띄울 거리(m) */
const KEEP_OUT_M = 0.3

/**
 * 그린 위치가 들어가면 안 되는 칸(blocked) 안이면, 그 칸 경계 바로 바깥(KEEP_OUT_M)으로 옮긴다. 칸은 사각형으로 본다.
 * 지도 밖으로 나가는 쪽 경계는 고르지 않는다. 2병동 지도에서 관계자 외 출입 금지 칸에 마커가 서지 않게 한다(그림 전용)
 */
export function keepOut(p: Coord, blocked: Zone[], bounds: WardLayout['bounds']): Coord {
  const [west, south, east, north] = bounds
  for (const z of blocked) {
    const xs = z.polygon.map((c) => c[0])
    const ys = z.polygon.map((c) => c[1])
    const [x0, x1, y0, y1] = [Math.min(...xs), Math.max(...xs), Math.min(...ys), Math.max(...ys)]
    if (p[0] <= x0 || p[0] >= x1 || p[1] <= y0 || p[1] >= y1) continue
    const options: Coord[] = [
      [x1 + KEEP_OUT_M, p[1]],
      [x0 - KEEP_OUT_M, p[1]],
      [p[0], y1 + KEEP_OUT_M],
      [p[0], y0 - KEEP_OUT_M],
    ]
    const inside = options.filter(([x, y]) => x > west && x < east && y > south && y < north)
    if (inside.length === 0) continue
    return inside.reduce((a, b) =>
      Math.hypot(a[0] - p[0], a[1] - p[1]) <= Math.hypot(b[0] - p[0], b[1] - p[1]) ? a : b,
    )
  }
  return p
}
