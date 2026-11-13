// 환자 카드: 이름·병실·침상·낙상 고위험(EMR), 열린 경보, 이상행동 판정, 감시 안 됨, 지금 위치, 마지막 방문(계획서 3절 W4).
// 경보 있는 환자가 위로 온다. 카드를 누르면 지도 마커와 함께 강조되고, 마커를 누르면 그 카드로 스크롤한다.
import { useEffect, useRef } from 'react'
import type { Patient } from '../../api/types.ts'
import { formatAgo, formatTime } from '../../lib/time.ts'
import type { WardState } from '../../realtime/index.ts'
import { AlertIcon } from '../alerts/AlertShape.tsx'
import { escalationOf } from '../alerts/escalation.ts'
import { awaitingFollowup, byPriority, EVENT_KIND_LABEL, needsResponse } from '../alerts/labels.ts'
import { nurseName } from '../drafts/format.ts'
import { POSITION_STATE_LABEL } from '../map/labels.ts'
import { MONITORING_REASON_LABEL, PATTERN_LEVEL_LABEL } from './labels.ts'
import { patternsOf } from './patterns.ts'
import styles from './PatientList.module.css'

interface Props {
  ward: WardState
  now: number
  selectedId: string | null
  onSelect(emrPatientId: string): void
}

export function PatientList({ ward, now, selectedId, onSelect }: Props) {
  const events = Object.values(ward.openEvents)
  // 현장 확인 전 경보를 먼저, 그다음 후속 기록만 남은(confirmed) 경보
  const alertOf = (id: string) =>
    events
      .filter((e) => e.emrPatientId === id)
      .sort((a, b) => Number(!needsResponse(a)) - Number(!needsResponse(b)) || byPriority(a, b))[0]
  // 경보 있는 환자가 위로. 나머지는 명단 순서를 지킨다(sort 는 안정 정렬)
  const patients = [...ward.patients].sort(
    (a, b) => Number(!!alertOf(b.emrPatientId)) - Number(!!alertOf(a.emrPatientId)),
  )

  return (
    <ul className={styles.list} aria-label="환자 목록">
      {patients.map((p) => (
        <PatientCard
          key={p.emrPatientId}
          patient={p}
          ward={ward}
          now={now}
          alert={alertOf(p.emrPatientId)}
          selected={p.emrPatientId === selectedId}
          onSelect={() => onSelect(p.emrPatientId)}
        />
      ))}
    </ul>
  )
}

function PatientCard({
  patient: p,
  ward,
  now,
  alert,
  selected,
  onSelect,
}: {
  patient: Patient
  ward: WardState
  now: number
  alert: WardState['openEvents'][string] | undefined
  selected: boolean
  onSelect(): void
}) {
  const ref = useRef<HTMLButtonElement>(null)
  // 지도에서 골랐을 때도 카드가 보이게 한다. scrollIntoView 는 화면(무대)까지 스크롤해 화면이 튀므로
  // 카드를 담은 목록 상자([data-scroll-box])만 스크롤한다
  useEffect(() => {
    const el = ref.current
    const box = el?.closest<HTMLElement>('[data-scroll-box]')
    if (!selected || !el || !box) return
    const a = el.getBoundingClientRect()
    const b = box.getBoundingClientRect()
    if (a.top < b.top) box.scrollTop -= b.top - a.top + 8
    else if (a.bottom > b.bottom) box.scrollTop += a.bottom - b.bottom + 8
  }, [selected])

  const visit = ward.lastVisits[p.emrPatientId]
  const monitoring = ward.monitoring[p.emrPatientId]
  const unmonitored = monitoring?.status === 'not_monitoring'
  const position = Object.values(ward.positions).find((x) => x.emrPatientId === p.emrPatientId)
  const zone = ward.layout.zones.find((z) => z.id === position?.zoneId)
  // change 는 패턴 변화 경보가 열려 있으면 경보 줄에 문구를 붙인다. 경보가 아직 없으면(판정 모듈 연결 전 등) 판정 줄로 보인다
  const patterns = patternsOf(ward, p.emrPatientId, now)
  const onAlert = alert?.kind === 'pattern_change'
  const alertSummaries = onAlert ? patterns.filter((f) => f.level === 'change') : []
  const patternLines = patterns.filter((f) => !alertSummaries.includes(f))

  return (
    <li>
      <button
        ref={ref}
        type="button"
        className={styles.card}
        aria-pressed={selected}
        data-alert={alert ? alert.kind : undefined}
        data-followup={(alert && awaitingFollowup(alert)) || undefined}
        data-escalation={alert ? escalationOf(alert, now) || undefined : undefined}
        data-unmonitored={unmonitored || undefined}
        onClick={onSelect}
      >
        <span className={styles.head}>
          <strong className={styles.name}>{p.name}</strong>
          <span>
            {p.roomLabel} {p.bedLabel}
          </span>
          {p.fallHighRisk && <span className={styles.risk}>낙상 고위험</span>}
        </span>

        {alert && (
          <span className={styles.alert}>
            <AlertIcon kind={alert.kind} />
            <strong>{EVENT_KIND_LABEL[alert.kind]}</strong> {formatTime(alert.occurredAt)} ·{' '}
            {alertSummaries.map((f) => `${f.summary} · `).join('')}
            {alert.status === 'confirmed'
              ? // 앱에서 현장 확인함. 후속 기록을 확정하면 닫힌다
                `현장 확인${alert.result === 'FALL' ? ' · 낙상 맞음' : ''} · 후속 기록 대기`
              : awaitingFollowup(alert)
                ? // 낙상 경보에 간호사가 도착함(앱에 낙상 맞음 없음). 후속 기록을 확정하면 닫힌다
                  `${nurseName(ward.nurses, alert.arrivedBy)} 도착 · 후속 기록 대기`
                : alert.arrivedBy
                  ? `${nurseName(ward.nurses, alert.arrivedBy)} 도착`
                  : '도착 대기'}
          </span>
        )}

        {patternLines.map((f) => (
          <span key={f.item} className={styles.pattern} data-level={f.level}>
            <strong>{PATTERN_LEVEL_LABEL[f.level]}</strong> · {f.summary}
            {f.quality === 'insufficient' && <span className={styles.weak}> · 데이터 부족</span>}
            {f.replay && <span className={styles.replay}> 재생</span>}
          </span>
        ))}

        {/* 감시 중은 평소 상태라 따로 쓰지 않는다. 감시 안 됨만 이유를 회색으로 */}
        {unmonitored && (
          <span className={styles.unmonitored}>
            감시 안 됨 ·{' '}
            {monitoring.reason ? MONITORING_REASON_LABEL[monitoring.reason] : '이유 모름'} (
            {formatAgo(monitoring.since, now)}부터)
          </span>
        )}

        <span className={styles.line}>
          위치:{' '}
          {position ? (
            <>
              {zone?.label ?? '구역 모름'}
              {position.state !== 'valid' && (
                <span className={styles.state} data-state={position.state}>
                  {' '}
                  · {POSITION_STATE_LABEL[position.state]}
                  {position.state !== 'degraded' && ` (${formatAgo(position.measuredAt, now)})`}
                </span>
              )}
            </>
          ) : (
            '태그 없음'
          )}
        </span>

        <span className={styles.line}>
          {visit
            ? // 서버는 이름이 없으면 사번을 싣는다
              `마지막 방문: ${nurseName(ward.nurses, visit.nurseName)} · ${formatAgo(visit.startedAt, now)}`
            : '방문 기록 없음'}
        </span>
      </button>
    </li>
  )
}
