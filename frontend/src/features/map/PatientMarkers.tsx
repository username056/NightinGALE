// 환자 태그 위치. 상태는 서버가 정한 그대로 그린다(UWB 계획서 6.2, 계획서 3절).
// valid 실선, degraded 반투명, stale 점선 + "n초 전", unknown 은 점 없이 마지막 구역 이름 아래 바닥에 이름만.
// 열린 경보가 있는 환자는 경보 종류의 모양·색(AlertShape), 고른 환자는 고리로 강조한다.
// 누르면 환자 카드와 함께 강조된다.
import { useState, type KeyboardEvent } from 'react'
import type { Patient, Position, SafetyEventKind, WardLayout } from '../../api/types.ts'
import { isoPoint, segmentsCross, type IsoView, type Projection } from '../../lib/geometry.ts'
import { formatAgo, formatTimeWithSeconds } from '../../lib/time.ts'
import { AlertShape } from '../alerts/AlertShape.tsx'
import { POSITION_STATE_LABEL } from './labels.ts'
import styles from './PatientMarkers.module.css'
import { stackPlates } from './plates.ts'
import { svgPoint, zoneNamePoint } from './projection.ts'

/** 구역 이름 아래로 위치 미상 환자를 한 줄씩 쌓는 간격(화면 px) */
const LINE_PX = 20
/** 이보다 크게 움직이거나 구역이 바뀌면 이어서 옮기지 않고 바로 옮긴다(벽을 미끄러져 통과하는 것처럼 보이지 않게) */
const SNAP_M = 2

/**
 * 구역이 바뀌어도 이어서 옮겨도 되는가. 평면도(plan)가 있으면 직전 → 새 위치 선분이 벽을 지나지 않을 때(문으로 지남) 이어서 옮긴다.
 * 문을 지날 때마다 바로 옮기면 문 근처에서 마커가 툭툭 끊겨 보였다(11/10 복도 왕복). 평면도가 없으면 전처럼 바로 옮긴다
 */
function glidesAcross(
  layout: WardLayout,
  from: { x: number; y: number },
  to: { x: number; y: number },
) {
  const walls = layout.plan?.walls
  if (!walls) return false
  return !walls.some((w) =>
    segmentsCross(from, to, { x: w.a[0], y: w.a[1] }, { x: w.b[0], y: w.b[1] }),
  )
}

type Seen = Record<string, { x: number; y: number; zoneId: string | null; gen: number }>

interface Props {
  layout: WardLayout
  projection: Projection
  patients: Patient[]
  positions: Position[]
  now: number
  /** 열린 경보가 있는 환자와 가장 급한 경보 종류 */
  alerted: ReadonlyMap<string, SafetyEventKind>
  selectedId: string | null
  onSelect(emrPatientId: string): void
  /**
   * 지도 시점. 환자 이름은 가장 중요한 글자라 바닥에 눕히지 않고 view.upright 로 화면에 똑바로 세운다
   * (그 안의 단위는 화면 단위). 화면에서 가까운 이름판끼리는 층을 나눠 겹치지 않게 한다. 없으면 바닥에 그대로 그린다
   */
  view?: IsoView
  /** 화면 px 하나가 viewBox 로 몇 단위인가. 이름판을 도면 크기와 상관없이 같은 px 크기로 그린다 */
  unit?: number
}

/**
 * 이름판 크기(화면 px). 도면 크기(m)와 상관없이 늘 같은 크기로 보이게, 그릴 때 unit(px 하나의 viewBox 단위)을 곱한다.
 * 폭은 글자 수로 어림한다. 가까운 이름판은 stackPlates 가 층을 나눠 겹치지 않게 한다
 */
const PLATE_FONT = 15
const PLATE_H = 26
/** 이름판 가운데 높이(마커 위) */
const PLATE_Y = -40
/** 겹칠 때 한 층 올리는 간격 */
const PLATE_GAP = 4
/** unit 이 없을 때(테스트 등): 예전 크기(0.4 m 글자)와 같게 */
const DEFAULT_UNIT = 0.4 / PLATE_FONT

function plateWidth(text: string) {
  return text.length * PLATE_FONT + 22
}

export function PatientMarkers({
  layout,
  projection,
  patients,
  positions,
  now,
  alerted,
  selectedId,
  onSelect,
  view,
  unit = DEFAULT_UNIT,
}: Props) {
  const upright = view?.upright
  // 이름판 묶음: 화면에 세우고(upright) px 단위로 그린다
  const plateFrame = `${upright ?? ''} scale(${unit})`
  const nameOf = (p: Position) =>
    patients.find((x) => x.emrPatientId === p.emrPatientId)?.name ?? p.targetId
  const tags = positions.filter((p) => p.targetKind === 'patient_tag')
  const located = tags.filter((p) => p.state !== 'unknown' && p.x !== null && p.y !== null)
  const lost = tags.filter((p) => !located.includes(p))

  // 마커는 CSS transition 으로 새 위치까지 이어서 움직인다(--marker-move). 크게 튀거나 벽을 넘어 구역이 바뀌면 key 를 바꿔
  // 새로 그린다(바로 옮김). 문으로 구역이 바뀌면 이어서 옮긴다. 직전 위치는 렌더 중 상태 조정으로 기억한다
  const [seen, setSeen] = useState<Seen>({})
  let next: Seen | null = null
  for (const p of located) {
    const prev = seen[p.targetId]
    const jump =
      prev &&
      (Math.hypot(p.x! - prev.x, p.y! - prev.y) > SNAP_M ||
        ((prev.zoneId ?? null) !== p.zoneId && !glidesAcross(layout, prev, { x: p.x!, y: p.y! })))
    if (!prev || prev.x !== p.x || prev.y !== p.y || prev.zoneId !== p.zoneId) {
      next ??= { ...seen }
      next[p.targetId] = {
        x: p.x!,
        y: p.y!,
        zoneId: p.zoneId,
        gen: (prev?.gen ?? 0) + (jump ? 1 : 0),
      }
    }
  }
  const current = next ?? seen
  if (next) setSeen(next)

  // 이름판 층. 시점이 있을 때만(화면 좌표로 겹침을 본다)
  const levels = view
    ? stackPlates(
        located.map((p) => {
          // 겹침은 화면 px 로 본다
          const at = isoPoint(svgPoint(projection, p.x!, p.y!), view)
          return { id: p.targetId, x: at.x / unit, y: at.y / unit, w: plateWidth(nameOf(p)) }
        }),
        PLATE_H,
        PLATE_GAP,
      )
    : new Map<string, number>()

  // 위치 미상은 마지막 구역별로 모은다. 구역도 모르면 도면 아래 여백에 둔다
  const byZone = new Map<string | null, Position[]>()
  for (const p of lost) {
    const zoneId = layout.zones.some((z) => z.id === p.zoneId) ? p.zoneId : null
    byZone.set(zoneId, [...(byZone.get(zoneId) ?? []), p])
  }
  const height = layout.bounds[3] - layout.bounds[1]

  // 환자에 연결된 태그만 누를 수 있다
  const interactive = (p: Position) => {
    const id = p.emrPatientId
    if (!id) return { role: 'img' as const }
    return {
      role: 'button' as const,
      tabIndex: 0,
      'aria-pressed': id === selectedId,
      'data-alert': alerted.get(id),
      onClick: () => onSelect(id),
      onKeyDown: (e: KeyboardEvent) => {
        if (e.key === 'Enter' || e.key === ' ') {
          e.preventDefault()
          onSelect(id)
        }
      },
    }
  }

  return (
    <g aria-label="환자 위치">
      {[...byZone].map(([zoneId, list]) => {
        const zone = layout.zones.find((z) => z.id === zoneId)
        const at = zone
          ? zoneNamePoint(projection, zone, !!layout.plan)
          : { x: 0.2, y: height - 0.05, anchor: 'start' as const }
        return list.map((p, i) => {
          const name = nameOf(p)
          // 구역 이름 자리 아래로 한 줄씩 쌓는다. 점·기둥 없이 세우면 지도 위에 뜬 글자처럼 보여서,
          // 구역 이름처럼 바닥에 눕힌다(평면↔입체 전환 때 바닥과 같이 기운다). 크기만 화면 px 로 맞춘다
          return (
            <g key={p.targetId} transform={`translate(${at.x} ${at.y}) scale(${unit})`}>
              <text
                className={styles.lost}
                x={0}
                y={LINE_PX * (i + 1)}
                textAnchor={at.anchor}
                aria-label={`${name} 위치 미상`}
                {...interactive(p)}
              >
                {name} · 위치 미상 ({formatAgo(p.measuredAt, now)})
              </text>
            </g>
          )
        })
      })}

      {located.map((p) => {
        const name = nameOf(p)
        const at = svgPoint(projection, p.x!, p.y!)
        const alertKind = p.emrPatientId ? alerted.get(p.emrPatientId) : undefined
        const raise = (levels.get(p.targetId) ?? 0) * (PLATE_H + PLATE_GAP)
        return (
          <g
            key={`${p.targetId}:${current[p.targetId]?.gen ?? 0}`}
            className={styles.marker}
            data-state={p.state}
            // CSS transform 이라 새 위치로 부드럽게 옮겨 간다. SVG 안에서 px 는 viewBox 단위(m)다
            style={{ transform: `translate(${at.x}px, ${at.y}px)` }}
            aria-label={`${name} ${POSITION_STATE_LABEL[p.state]}${p.replay ? ' 재생' : ''}`}
            {...interactive(p)}
          >
            <title>
              {name} · {POSITION_STATE_LABEL[p.state]} · 측정 {formatTimeWithSeconds(p.measuredAt)}
            </title>
            {/* 바닥 그림자 겸 후광. 경보면 바닥에 물결이 퍼진다. 이름판과 같은 비율로 화면 크기를 맞춘다 */}
            <g transform={`scale(${unit / DEFAULT_UNIT})`}>
              <circle className={styles.halo} r={0.5} />
              {alertKind && <circle className={styles.pulse} r={0.5} />}
              <circle className={styles.ring} r={0.42} />
              {alertKind ? (
                <AlertShape className={styles.dot} kind={alertKind} r={0.26} />
              ) : (
                <circle className={styles.dot} r={0.26} />
              )}
            </g>
            {/* 이름판: 화면에 똑바로 선 기둥 + 둥근 판(px 단위) */}
            <g transform={plateFrame}>
              <line
                className={styles.stem}
                x1={0}
                y1={-5}
                x2={0}
                y2={PLATE_Y + PLATE_H / 2 - raise}
              />
              {/* 겹치면 이름판만 위로 올린다. CSS 라 부드럽게 오르내린다 */}
              <g className={styles.lift} style={{ transform: `translateY(${-raise}px)` }}>
                <rect
                  className={styles.plate}
                  x={-plateWidth(name) / 2}
                  y={PLATE_Y - PLATE_H / 2}
                  width={plateWidth(name)}
                  height={PLATE_H}
                  rx={PLATE_H / 2}
                />
                <text className={styles.name} y={PLATE_Y}>
                  {name}
                </text>
                {p.replay && (
                  <text className={styles.replay} x={plateWidth(name) / 2 + 4} y={PLATE_Y}>
                    재생
                  </text>
                )}
              </g>
              {p.state === 'stale' && (
                <text className={styles.age} y={24}>
                  {formatAgo(p.measuredAt, now)}
                </text>
              )}
            </g>
          </g>
        )
      })}
    </g>
  )
}
