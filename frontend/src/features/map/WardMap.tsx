// 병동 지도(쿼터뷰). 위에서 본 좌표(m)로 그린 바닥을 돌리고 세로를 누르고(view.matrix), 벽만 세운다(계획서 3절, 디자인 v2).
// 그리는 순서: 바닥(구역 → 평면도 → 침상 → 벽 자리 → 출입문) → 받침 → 세운 벽 → 바닥 위 표시(장치 → 구역 이름 → 환자 위치)
// 바닥 위 표시도 바닥에 붙여 그린다(구역 이름이 바닥에 눕는다). 환자 이름만 화면에 똑바로 세운다(view.upright).
// 세운 벽보다 나중에 그려 벽에 가리지 않는다.
// 벽은 컷어웨이로 세운다: 화면 뒤쪽 바깥 벽만 높게, 앞쪽 바깥 벽·안쪽 벽은 낮게. 안이 들여다보인다.
import { useId, useRef, useState, type CSSProperties, type WheelEvent } from 'react'
import type { Patient, Position, SafetyEventKind, WardLayout } from '../../api/types.ts'
import {
  centroid,
  DEFAULT_VIEW,
  isoPoint,
  isoViewBoxOf,
  isoWallFaces,
  type IsoView,
  type Point,
} from '../../lib/geometry.ts'
import { isRestrictedZone } from './extension.ts'
import { FloorPlanLayer } from './FloorPlanLayer.tsx'
import { PatientMarkers } from './PatientMarkers.tsx'
import { projectionOf, svgPoint, svgPolygon, zoneLabelPoint } from './projection.ts'
import { zoneUse } from './zoneUse.ts'
import styles from './WardMap.module.css'
import { NO_ZOOM, wheelFactor, zoomAt, type Zoom } from './zoom.ts'

/** 화면 둘레 여백(화면 단위). 카드가 도면 끝을 덜 가리게. 위는 상단 바·경보 배너 몫까지 */
const PADDING = 0.6
const PADDING_TOP = 1.8
/** 처음 보이는 크기. 도면이 화면을 꽉 채우면 카드가 가장자리를 많이 가려서 조금 줄여 둔다(입체·평면 공통) */
const MAP_FIT = 0.84
/** 침상 크기(m). 도면에는 중심점만 있다 */
const BED_W = 0.9
const BED_H = 1.9
/** 세운 벽 높이(m). 뒤쪽 바깥 벽 / 나머지 */
const WALL_TALL_M = 1.1
const WALL_LOW_M = 0.32
/** 이 거리(m) 안에서 도면 위·왼쪽 끝을 따라가는 벽을 뒤쪽 바깥 벽으로 본다 */
const EDGE_M = 0.35
/** 바닥 판 두께(m). 앞쪽 두 모서리 아래로 내린다 */
const SLAB_M = 0.28
/** 고른 환자로 카메라를 옮길 때 확대 배율, 화면에서 놓을 세로 위치(0 위 ~ 1 아래) */
const FOCUS_ZOOM = 1.35
const FOCUS_AT_Y = 0.56
const NO_CAMERA = 'translate(0px, 0px) scale(1) translate(0px, 0px)'
/** 긴 이름을 가운데에 가장 가까운 띄어쓰기에서 두 줄로 나눈다(띄어쓰기가 없거나 짧으면 한 줄) */
function twoLines(text: string): string[] {
  if (text.length <= 8) return [text]
  const spaces = [...text.matchAll(/ /g)].map((m) => m.index ?? 0)
  if (spaces.length === 0) return [text]
  const cut = spaces.reduce((a, b) =>
    Math.abs(b - text.length / 2) < Math.abs(a - text.length / 2) ? b : a,
  )
  return [text.slice(0, cut), text.slice(cut + 1)]
}

/** 이보다 깊은 실(m)은 이름을 위쪽 벽에서 LABEL_TOP_INSET_M 안쪽에 둔다 */
const LABEL_TOP_MIN_M = 4
const LABEL_TOP_INSET_M = 1.1
/** 지도가 깔리는 무대의 기준 크기(app/Stage.tsx 와 같다). 글자를 px 크기로 맞출 때 쓴다 */
const STAGE_W = 1280
const STAGE_H = 720

/** 벽 선분(위에서 본 SVG 좌표). 뒤쪽 바깥 벽이면 높게 */
function raisedWalls(walls: { id: string; a: Point; b: Point }[]) {
  return walls.map((w) => {
    const back = (w.a.x < EDGE_M && w.b.x < EDGE_M) || (w.a.y < EDGE_M && w.b.y < EDGE_M)
    return { ...w, height: back ? WALL_TALL_M : WALL_LOW_M }
  })
}

interface Props {
  layout: WardLayout
  patients: Patient[]
  positions: Position[]
  now: number
  /** 열린 경보가 있는 환자와 가장 급한 경보 종류. 마커를 그 종류의 모양·색으로 그린다 */
  alerted?: ReadonlyMap<string, SafetyEventKind>
  selectedId?: string | null
  /** 카메라가 따라갈 환자(경보 배너에서 고른 환자). 마커를 눌러 고를 때는 지도가 튀지 않게 움직이지 않는다 */
  focusId?: string | null
  onSelect?(emrPatientId: string): void
  /** 환자 마커가 아닌 빈 곳을 누름. 화면은 이때 모든 선택을 푼다 */
  onBackground?(): void
  /** 내려다보는 시점. 기본은 DEFAULT_VIEW */
  view?: IsoView
  /** 관계자 외 출입 금지 구역을 위험 표시(연한 빨강·사선)로 그린다. 2병동만 */
  markRestricted?: boolean
}

const NONE: ReadonlyMap<string, SafetyEventKind> = new Map()
// 위치 간격(0.5초)보다 살짝 길게 잡아, 다음 위치가 이동 도중에 도착하게 한다. 브라우저는 지금 보이는 자리에서 새 목표로
// 이어서 옮기므로 마커가 멈추지 않는다(간격과 같으면 도착이 조금만 늦어도 잠깐 멈춰 끊겨 보였다)
const MOVE_HALF_SECOND = { '--marker-move': '0.6s' } as CSSProperties

export function WardMap({
  layout,
  patients,
  positions,
  now,
  alerted = NONE,
  selectedId = null,
  focusId = null,
  onSelect = () => {},
  onBackground,
  view = DEFAULT_VIEW,
  markRestricted = false,
}: Props) {
  const projection = projectionOf(layout)
  const p = (x: number, y: number) => svgPoint(projection, x, y)
  // useId 의 특수문자는 url(#…) 안에서 깨질 수 있어 뺀다
  const clipId = `ward-map-clip-${useId().replace(/[^\w-]/g, '')}`
  const hatchId = `${clipId}-danger`
  const [minX, minY, maxX, maxY] = layout.bounds
  const w = maxX - minX
  const h = maxY - minY
  const source = (layout.plan ? layout.plan.walls : layout.walls).map((s) => ({
    id: s.id,
    a: p(...s.a),
    b: p(...s.b),
  }))
  // 평면도가 없는 도면은 바깥 벽이 없다. 화면 뒤쪽 두 변에 벽을 세워 방 모형처럼 보이게 한다
  const edges = layout.plan
    ? []
    : [
        { id: 'edge-back-top', a: { x: 0, y: 0 }, b: { x: w, y: 0 } },
        { id: 'edge-back-left', a: { x: 0, y: 0 }, b: { x: 0, y: h } },
      ]
  const faces = isoWallFaces(raisedWalls([...edges, ...source]), view)
  // 도면이 꽉 차는 viewBox 를 MAP_FIT 만큼 넓혀 처음엔 조금 작게 보인다
  const [fitX, fitY, fitW, fitH] = isoViewBoxOf(w, h, WALL_TALL_M, PADDING, PADDING_TOP, view)
    .split(' ')
    .map(Number)
  const viewBox = [
    fitX - (fitW / MAP_FIT - fitW) / 2,
    fitY - (fitH / MAP_FIT - fitH) / 2,
    fitW / MAP_FIT,
    fitH / MAP_FIT,
  ]
    .map((v) => Math.round(v * 1000) / 1000)
    .join(' ')
  // 휠 확대·축소. 가리킨 점을 중심으로 조금씩, CSS 전환으로 부드럽게
  const svgRef = useRef<SVGSVGElement>(null)
  const [zoom, setZoom] = useState<Zoom>(NO_ZOOM)
  const onWheel = (e: WheelEvent<SVGSVGElement>) => {
    const svg = svgRef.current
    const ctm = svg?.getScreenCTM?.()
    const at = ctm
      ? new DOMPoint(e.clientX, e.clientY).matrixTransform(ctm.inverse())
      : { x: vbX + vbW / 2, y: vbY + vbH / 2 }
    const factor = wheelFactor(e.deltaY)
    setZoom((z) => zoomAt(z, at, factor, { x: vbX + vbW / 2, y: vbY + vbH / 2 }))
  }
  // 카메라: 따라갈 환자(focusId)가 있고 위치를 알면 그 환자를 화면 가운데로 옮기고 확대한다
  const focus = positions.find(
    (x) => focusId && x.emrPatientId === focusId && x.x !== null && x.y !== null,
  )
  const [vbX, vbY, vbW, vbH] = viewBox.split(' ').map(Number)
  // 화면 px 하나가 viewBox 로 몇 단위인가. 지도는 무대(기준 1280×720)를 채우고 viewBox 를 비율 그대로 맞춘다(meet).
  // 이름판·구역 이름 같은 글자는 이 값을 곱해 도면 크기(m)와 상관없이 같은 px 크기로 그린다
  const unit = Math.max(vbW / STAGE_W, vbH / STAGE_H)
  const camera = focus
    ? (() => {
        const at = isoPoint(p(focus.x!, focus.y!), view)
        const cx = vbX + vbW / 2
        const cy = vbY + vbH * FOCUS_AT_Y
        return `translate(${cx}px, ${cy}px) scale(${FOCUS_ZOOM}) translate(${-at.x}px, ${-at.y}px)`
      })()
    : NO_CAMERA
  // 바닥 판: 앞쪽 두 모서리(아래 끝·오른쪽 끝)를 아래로 내린 면
  const slab = isoWallFaces(
    [
      { id: 'slab-front', a: { x: 0, y: h }, b: { x: w, y: h }, height: -SLAB_M },
      { id: 'slab-side', a: { x: w, y: 0 }, b: { x: w, y: h }, height: -SLAB_M },
    ],
    view,
  )

  return (
    // 평면도(실측 배치): 위치가 0.5초마다 오므로 마커를 0.6초에 걸쳐 이어서 옮긴다
    <div className={styles.map} style={layout.plan ? MOVE_HALF_SECOND : undefined}>
      <svg
        className={styles.svg}
        ref={svgRef}
        viewBox={viewBox}
        preserveAspectRatio="xMidYMid meet"
        onWheel={onWheel}
        // CSS 의 글자 크기는 calc(var(--u) * Npx) 로 화면 px 를 맞춘다
        style={{ '--u': unit } as CSSProperties}
        role="img"
        aria-label="병동 지도"
        onClick={(e) => {
          // 마커(누를 수 있는 환자)를 누른 것이 아니면 빈 곳이다
          if (!(e.target as Element).closest('[role="button"]')) onBackground?.()
        }}
      >
        <defs>
          {/* 접근 반경 원이 도면 밖으로 나가지 않게 */}
          <clipPath id={clipId}>
            <rect x={0} y={0} width={w} height={h} />
          </clipPath>
          {/* 출입 금지 구역: 연한 빨강 위에 빨간 사선(공사장 경고처럼) */}
          <pattern
            id={hatchId}
            width={0.5}
            height={0.5}
            patternUnits="userSpaceOnUse"
            patternTransform="rotate(45)"
          >
            <rect width={0.5} height={0.5} className={styles.dangerBase} />
            <rect width={0.16} height={0.5} className={styles.dangerStripe} />
          </pattern>
        </defs>

        <g
          className={styles.zoom}
          style={{ transform: `translate(${zoom.x}px, ${zoom.y}px) scale(${zoom.k})` }}
        >
          <g
            className={styles.camera}
            style={{ transform: camera }}
            data-focus={focus ? '' : undefined}
          >
            <g aria-hidden className={styles.slab}>
              {slab.map((f) => (
                <polygon key={f.id} points={f.face} data-facing={f.facing} />
              ))}
            </g>

            <g transform={view.matrix}>
              <rect className={styles.floor} x={0} y={0} width={w} height={h} />
              <g aria-label="구역">
                {layout.zones.map((z) => (
                  <polygon
                    key={z.id}
                    className={styles.zone}
                    data-kind={z.kind}
                    data-use={zoneUse(z)}
                    data-zone={z.id}
                    data-restricted={(markRestricted && isRestrictedZone(z)) || undefined}
                    style={
                      markRestricted && isRestrictedZone(z)
                        ? { fill: `url(#${hatchId})` }
                        : undefined
                    }
                    points={svgPolygon(projection, z.polygon)}
                  >
                    <title>{z.label}</title>
                  </polygon>
                ))}
              </g>

              {layout.plan && <FloorPlanLayer plan={layout.plan} projection={projection} />}

              <g aria-label="침상">
                {layout.beds.map((b) => {
                  const c = p(b.x, b.y)
                  return (
                    <g key={b.id} className={styles.bed}>
                      {/* 침상은 바닥에 그린다(세우면 낮은 벽 사이에서 관처럼 보였다) */}
                      <rect
                        x={c.x - BED_W / 2}
                        y={c.y - BED_H / 2}
                        width={BED_W}
                        height={BED_H}
                        rx={0.12}
                      />
                      <text x={c.x} y={c.y + BED_H / 2 + 0.3} className={styles.small}>
                        {b.label}
                      </text>
                    </g>
                  )
                })}
              </g>

              <g aria-label="벽">
                {layout.walls.map((w) => {
                  const a = p(...w.a)
                  const b = p(...w.b)
                  return (
                    <line key={w.id} className={styles.wall} x1={a.x} y1={a.y} x2={b.x} y2={b.y} />
                  )
                })}
              </g>

              <g aria-label="출입문">
                {layout.doors.map((d) => {
                  const a = p(...d.a)
                  const b = p(...d.b)
                  const mid = { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 }
                  return (
                    <g key={d.id}>
                      {/* 접근 반경: 이 안에 들어오면 서버가 이탈 접근을 판정한다 */}
                      <circle
                        className={styles.approach}
                        cx={mid.x}
                        cy={mid.y}
                        r={d.approachRadiusM}
                        clipPath={`url(#${clipId})`}
                      />
                      <line className={styles.door} x1={a.x} y1={a.y} x2={b.x} y2={b.y} />
                    </g>
                  )
                })}
              </g>
            </g>

            <g aria-label="세운 벽" className={styles.raised}>
              {faces.map((f) => (
                <g key={f.id} data-tall={f.height === WALL_TALL_M || undefined}>
                  <polygon points={f.face} data-facing={f.facing} />
                  <line x1={f.top[0].x} y1={f.top[0].y} x2={f.top[1].x} y2={f.top[1].y} />
                </g>
              ))}
            </g>

            <g transform={view.matrix}>
              <g aria-label="장치">
                {layout.anchors.map((a) => {
                  const c = p(a.x, a.y)
                  return (
                    <g key={a.id} className={styles.anchor}>
                      <rect
                        x={c.x - 0.13}
                        y={c.y - 0.13}
                        width={0.26}
                        height={0.26}
                        transform={`rotate(45 ${c.x} ${c.y})`}
                      />
                      <text x={c.x + 0.25} y={c.y - 0.2} className={styles.small}>
                        {a.id}
                      </text>
                      <title>앵커 {a.id}</title>
                    </g>
                  )
                })}
                {layout.mmwaveSensors.map((m) => {
                  const c = p(m.x, m.y)
                  return (
                    <g key={m.id} className={styles.mmwave}>
                      <circle cx={c.x} cy={c.y} r={0.12} />
                      <title>mmWave {m.id}</title>
                    </g>
                  )
                })}
              </g>

              <g aria-label="구역 이름">
                {layout.zones.map((z) => {
                  if (layout.plan) {
                    // 평면도 표현: 모든 실 같은 크기로(면적은 간호사에게 필요 없어 뺐다).
                    // 깊은 실은 이름을 화면 위쪽 벽 가까이에 둔다. 가운데에 두면 환자 이름판(마커 위로 선다)에 가렸다.
                    // 그릴 자리(labelAt)를 정한 구역은 그 자리에 그대로 둔다(2병동 ㄱ자 복도)
                    const mid = z.labelAt
                      ? { x: z.labelAt[0], y: z.labelAt[1] }
                      : centroid(z.polygon)
                    const c = svgPoint(projection, mid.x, mid.y)
                    const ys = z.polygon.map(([, y]) => svgPoint(projection, mid.x, y).y)
                    const [top, bottom] = [Math.min(...ys), Math.max(...ys)]
                    const y =
                      !z.labelAt && bottom - top > LABEL_TOP_MIN_M ? top + LABEL_TOP_INSET_M : c.y
                    return (
                      <text
                        key={z.id}
                        x={c.x}
                        y={y}
                        textAnchor="middle"
                        className={styles.zoneLabel}
                        data-use={zoneUse(z)}
                        data-zone={z.id}
                        data-restricted={(markRestricted && isRestrictedZone(z)) || undefined}
                      >
                        {markRestricted && isRestrictedZone(z)
                          ? // 출입 금지 이름은 길어 좁은 칸 밖으로 나간다. 가운데 띄어쓰기에서 두 줄로 나눈다
                            twoLines(`⚠ ${z.label}`).map((line, i, all) => (
                              <tspan
                                key={i}
                                x={c.x}
                                dy={i === 0 ? `${-(all.length - 1) * 0.6}em` : '1.2em'}
                              >
                                {line}
                              </tspan>
                            ))
                          : z.label}
                      </text>
                    )
                  }
                  const at = zoneLabelPoint(projection, z)
                  return (
                    <text
                      key={z.id}
                      x={at.x}
                      y={at.y}
                      textAnchor={at.anchor}
                      className={styles.zoneLabel}
                      data-kind={z.kind}
                      data-use={zoneUse(z)}
                    >
                      {z.label}
                    </text>
                  )
                })}
              </g>

              <PatientMarkers
                layout={layout}
                projection={projection}
                patients={patients}
                positions={positions}
                now={now}
                alerted={alerted}
                selectedId={selectedId}
                onSelect={onSelect}
                view={view}
                unit={unit}
              />
            </g>
          </g>
        </g>
      </svg>
    </div>
  )
}
