// 건축 평면도 표현(layout.plan). 두께 있는 벽, 빗금 벽체, 창(벽 끊김 + 가는 선 3줄),
// 문(여닫이: 문짝 + 1/4 원호, 양여닫이: 두 짝, 미닫이: 벽과 나란한 문짝). 좌표는 지도 좌표(m)다.
import { useId } from 'react'
import type { Coord, FloorPlan, PlanOpening, PlanWall } from '../../api/types.ts'
import type { Point, Projection } from '../../lib/geometry.ts'
import { svgPoint, svgPolygon } from './projection.ts'
import styles from './WardMap.module.css'

/** 원호를 꺾은선으로 그릴 때 나누는 수 */
const ARC_STEPS = 16

interface Props {
  plan: FloorPlan
  projection: Projection
}

type V = { x: number; y: number }
const add = (a: V, b: V, k = 1): V => ({ x: a.x + b.x * k, y: a.y + b.y * k })
const sub = (a: V, b: V): V => ({ x: a.x - b.x, y: a.y - b.y })
const len = (v: V) => Math.hypot(v.x, v.y)
const of = ([x, y]: Coord): V => ({ x, y })

/** 벽 방향 단위벡터 u 와 side 쪽 법선 n */
function frame(o: { a: Coord; b: Coord }, side: 1 | -1 = 1) {
  const d = sub(of(o.b), of(o.a))
  const l = len(d) || 1
  const u = { x: d.x / l, y: d.y / l }
  return { u, n: { x: -u.y * side, y: u.x * side }, l }
}

/** 경첩 h 에서 반지름 r, 닫힌 방향 u 에서 열린 방향 n 까지 1/4 원호 */
function arc(h: V, u: V, n: V, r: number): V[] {
  return Array.from({ length: ARC_STEPS + 1 }, (_, i) => {
    const t = (Math.PI / 2) * (i / ARC_STEPS)
    return add(h, add({ x: u.x * Math.cos(t), y: u.y * Math.cos(t) }, n, Math.sin(t)), r)
  })
}

export function FloorPlanLayer({ plan, projection }: Props) {
  const p = (v: V): Point => svgPoint(projection, v.x, v.y)
  const pts = (vs: V[]) => vs.map((v) => `${p(v).x},${p(v).y}`).join(' ')
  const hatchId = `plan-hatch-${useId().replace(/[^\w-]/g, '')}`

  const door = (o: PlanOpening) => {
    const { u, n, l } = frame(o, o.side)
    const a = of(o.a)
    const b = of(o.b)
    if (o.kind === 'sliding') {
      // 문짝은 벽 면에 붙어 트인 구간을 덮고, 한쪽 벽 안으로 조금 들어간다(포켓)
      const off = 0.14
      const s = add(add(a, n, off), u, -0.15)
      const e = add(add(b, n, off), u, -0.15)
      return (
        <g key={o.id}>
          <line className={styles.planLeaf} x1={p(s).x} y1={p(s).y} x2={p(e).x} y2={p(e).y} />
        </g>
      )
    }
    const leaves: { h: V; dir: V; r: number }[] =
      o.kind === 'double'
        ? [
            { h: a, dir: u, r: l / 2 },
            { h: b, dir: { x: -u.x, y: -u.y }, r: l / 2 },
          ]
        : [{ h: a, dir: u, r: l }]
    return (
      <g key={o.id}>
        {leaves.map(({ h, dir, r }, i) => {
          const open = add(h, n, r)
          return (
            <g key={i}>
              <line
                className={styles.planLeaf}
                x1={p(h).x}
                y1={p(h).y}
                x2={p(open).x}
                y2={p(open).y}
              />
              <polyline className={styles.planSwing} points={pts(arc(h, dir, n, r))} />
            </g>
          )
        })}
      </g>
    )
  }

  const windowMarks = (w: PlanWall) => {
    const { n } = frame(w)
    const a = of(w.a)
    const b = of(w.b)
    const k = w.thickness / 2
    return (
      <g key={w.id}>
        {/* 벽을 끊고 유리 선 세 줄 */}
        <line
          className={styles.planWindowGap}
          strokeWidth={w.thickness}
          x1={p(a).x}
          y1={p(a).y}
          x2={p(b).x}
          y2={p(b).y}
        />
        {[-k, 0, k].map((o) => {
          const s = add(a, n, o)
          const e = add(b, n, o)
          return (
            <line
              key={o}
              className={styles.planGlass}
              x1={p(s).x}
              y1={p(s).y}
              x2={p(e).x}
              y2={p(e).y}
            />
          )
        })}
      </g>
    )
  }

  return (
    <g aria-label="평면도">
      <defs>
        <pattern
          id={hatchId}
          width={0.3}
          height={0.3}
          patternUnits="userSpaceOnUse"
          patternTransform="rotate(45)"
        >
          <line className={styles.planHatch} x1={0} y1={0} x2={0} y2={0.3} />
        </pattern>
      </defs>
      {plan.solids.map((s) => (
        <polygon
          key={s.id}
          className={styles.planSolid}
          fill={`url(#${hatchId})`}
          points={svgPolygon(projection, s.polygon)}
        />
      ))}
      {plan.walls.map((w) => {
        const a = p(of(w.a))
        const b = p(of(w.b))
        return (
          <line
            key={w.id}
            className={styles.planWall}
            strokeWidth={w.thickness}
            x1={a.x}
            y1={a.y}
            x2={b.x}
            y2={b.y}
          />
        )
      })}
      {plan.windows.map(windowMarks)}
      {plan.openings.map(door)}
    </g>
  )
}
