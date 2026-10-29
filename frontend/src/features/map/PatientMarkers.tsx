// 환자 태그 위치. 상태는 서버가 정한 그대로 그린다(UWB 계획서 6.2, 계획서 3절).
// valid 실선, degraded 반투명, stale 점선 + "n초 전", unknown 은 점 없이 마지막 구역에 이름만.
import type { Patient, Position, WardLayout } from '../../api/types.ts'
import type { Projection } from '../../lib/geometry.ts'
import { formatAgo, formatTimeWithSeconds } from '../../lib/time.ts'
import { POSITION_STATE_LABEL } from './labels.ts'
import styles from './PatientMarkers.module.css'
import { svgPoint, zoneLabelPoint } from './projection.ts'

/** 구역 이름 아래로 위치 미상 환자를 한 줄씩 쌓는 간격(m) */
const LINE_M = 0.42

interface Props {
  layout: WardLayout
  projection: Projection
  patients: Patient[]
  positions: Position[]
  now: number
}

export function PatientMarkers({ layout, projection, patients, positions, now }: Props) {
  const nameOf = (p: Position) =>
    patients.find((x) => x.emrPatientId === p.emrPatientId)?.name ?? p.targetId
  const tags = positions.filter((p) => p.targetKind === 'patient_tag')
  const located = tags.filter((p) => p.state !== 'unknown' && p.x !== null && p.y !== null)
  const lost = tags.filter((p) => !located.includes(p))

  // 위치 미상은 마지막 구역별로 모은다. 구역도 모르면 도면 아래 여백에 둔다
  const byZone = new Map<string | null, Position[]>()
  for (const p of lost) {
    const zoneId = layout.zones.some((z) => z.id === p.zoneId) ? p.zoneId : null
    byZone.set(zoneId, [...(byZone.get(zoneId) ?? []), p])
  }
  const height = layout.bounds[3] - layout.bounds[1]

  return (
    <g aria-label="환자 위치">
      {[...byZone].map(([zoneId, list]) => {
        const zone = layout.zones.find((z) => z.id === zoneId)
        const at = zone
          ? zoneLabelPoint(projection, zone)
          : { x: 0.2, y: height - 0.05, anchor: 'start' as const }
        return list.map((p, i) => {
          const name = nameOf(p)
          return (
            <text
              key={p.targetId}
              className={styles.lost}
              x={at.x}
              y={at.y + LINE_M * (i + 1)}
              textAnchor={at.anchor}
              role="img"
              aria-label={`${name} 위치 미상`}
            >
              {name} · 위치 미상 ({formatAgo(p.measuredAt, now)})
            </text>
          )
        })
      })}

      {located.map((p) => {
        const name = nameOf(p)
        const at = svgPoint(projection, p.x!, p.y!)
        return (
          <g
            key={p.targetId}
            className={styles.marker}
            data-state={p.state}
            // CSS transform 이라 새 위치로 부드럽게 옮겨 간다. SVG 안에서 px 는 viewBox 단위(m)다
            style={{ transform: `translate(${at.x}px, ${at.y}px)` }}
            role="img"
            aria-label={`${name} ${POSITION_STATE_LABEL[p.state]}${p.replay ? ' 재생' : ''}`}
          >
            <title>
              {name} · {POSITION_STATE_LABEL[p.state]} · 측정 {formatTimeWithSeconds(p.measuredAt)}
            </title>
            <circle className={styles.dot} r={0.26} />
            <text className={styles.name} y={-0.42}>
              {name}
              {p.replay && (
                <tspan className={styles.replay} dx={0.1}>
                  재생
                </tspan>
              )}
            </text>
            {p.state === 'stale' && (
              <text className={styles.age} y={0.62}>
                {formatAgo(p.measuredAt, now)}
              </text>
            )}
          </g>
        )
      })}
    </g>
  )
}
