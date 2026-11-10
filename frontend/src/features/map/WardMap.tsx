// 병동 지도. 좌표(m)를 viewBox 에 그대로 쓰고, 남은 폭을 채우도록 비율을 지켜 늘린다(계획서 3절).
// 그리는 순서: 구역 → 침상 → 벽·출입문 → 장치(앵커·mmWave) → 구역 라벨 → 환자 위치
import { useId, type CSSProperties } from 'react'
import type { Patient, Position, SafetyEventKind, WardLayout } from '../../api/types.ts'
import { centroid, polygonArea, viewBoxOf } from '../../lib/geometry.ts'
import { FloorPlanLayer } from './FloorPlanLayer.tsx'
import { MapLegend } from './MapLegend.tsx'
import { PatientMarkers } from './PatientMarkers.tsx'
import { projectionOf, svgPoint, svgPolygon, zoneLabelPoint } from './projection.ts'
import styles from './WardMap.module.css'

/** 도면 둘레 여백(m). 바깥 벽에 붙은 앵커가 잘리지 않게 */
const PADDING_M = 0.4
/** 평면도 표현일 때 아래에 더 두는 여백(m). 왼쪽 아래 범례가 바깥벽·창을 가리지 않게 */
const PLAN_LEGEND_M = 1.2
/** 침상 크기(m). 도면에는 중심점만 있다 */
const BED_W = 0.9
const BED_H = 1.9

interface Props {
  layout: WardLayout
  patients: Patient[]
  positions: Position[]
  now: number
  /** 열린 경보가 있는 환자와 가장 급한 경보 종류. 마커를 그 종류의 모양·색으로 그린다 */
  alerted?: ReadonlyMap<string, SafetyEventKind>
  selectedId?: string | null
  onSelect?(emrPatientId: string): void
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
  onSelect = () => {},
}: Props) {
  const projection = projectionOf(layout)
  const p = (x: number, y: number) => svgPoint(projection, x, y)
  // useId 의 특수문자는 url(#…) 안에서 깨질 수 있어 뺀다
  const clipId = `ward-map-clip-${useId().replace(/[^\w-]/g, '')}`
  const [minX, minY, maxX, maxY] = layout.bounds

  return (
    // 평면도(실측 배치): 위치가 0.5초마다 오므로 마커를 0.6초에 걸쳐 이어서 옮긴다
    <div className={styles.map} style={layout.plan ? MOVE_HALF_SECOND : undefined}>
      <svg
        className={styles.svg}
        viewBox={viewBoxOf(layout.bounds, PADDING_M, layout.plan ? PLAN_LEGEND_M : 0)}
        preserveAspectRatio="xMidYMid meet"
        role="img"
        aria-label="병동 지도"
      >
        <defs>
          {/* 접근 반경 원이 도면 밖으로 나가지 않게 */}
          <clipPath id={clipId}>
            <rect x={0} y={0} width={maxX - minX} height={maxY - minY} />
          </clipPath>
        </defs>
        <g aria-label="구역">
          {layout.zones.map((z) => (
            <polygon
              key={z.id}
              className={styles.zone}
              data-kind={z.kind}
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
            return <line key={w.id} className={styles.wall} x1={a.x} y1={a.y} x2={b.x} y2={b.y} />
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
              // 평면도 표현: 실 이름·면적을 실 가운데에, 모든 실 같은 크기로
              const mid = centroid(z.polygon)
              const c = svgPoint(projection, mid.x, mid.y)
              return (
                <g key={z.id}>
                  <text x={c.x} y={c.y - 0.2} textAnchor="middle" className={styles.zoneLabel}>
                    {z.label}
                  </text>
                  <text x={c.x} y={c.y + 0.25} textAnchor="middle" className={styles.zoneArea}>
                    {polygonArea(z.polygon).toFixed(1)} m²
                  </text>
                </g>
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
        />
      </svg>
      <MapLegend />
    </div>
  )
}
