// 환자 카드: 이름·병실·침상·낙상 고위험(EMR), 열린 경보, 감시 안 됨, 지금 위치, 마지막 방문(계획서 3절 W4).
// 경보 있는 환자가 위로 온다. 카드를 누르면 지도 마커와 함께 강조되고, 마커를 누르면 그 카드로 스크롤한다.
import { useEffect, useRef } from 'react'
import type { Patient } from '../../api/types.ts'
import { formatAgo, formatTime } from '../../lib/time.ts'
import type { WardState } from '../../realtime/index.ts'
import { AlertIcon } from '../alerts/AlertShape.tsx'
import { escalationOf } from '../alerts/escalation.ts'
import { byPriority, EVENT_KIND_LABEL } from '../alerts/labels.ts'
import { POSITION_STATE_LABEL } from '../map/labels.ts'
import { MONITORING_REASON_LABEL } from './labels.ts'
import styles from './PatientList.module.css'

interface Props {
  ward: WardState
  now: number
  selectedId: string | null
  onSelect(emrPatientId: string): void
}

export function PatientList({ ward, now, selectedId, onSelect }: Props) {
  const events = Object.values(ward.openEvents)
  const alertOf = (id: string) => events.filter((e) => e.emrPatientId === id).sort(byPriority)[0]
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
  // 지도에서 골랐을 때도 카드가 보이게 한다
  useEffect(() => {
    if (selected) ref.current?.scrollIntoView?.({ block: 'nearest' })
  }, [selected])

  const visit = ward.lastVisits[p.emrPatientId]
  const monitoring = ward.monitoring[p.emrPatientId]
  const unmonitored = monitoring?.status === 'not_monitoring'
  const position = Object.values(ward.positions).find((x) => x.emrPatientId === p.emrPatientId)
  const zone = ward.layout.zones.find((z) => z.id === position?.zoneId)

  return (
    <li>
      <button
        ref={ref}
        type="button"
        className={styles.card}
        aria-pressed={selected}
        data-alert={alert ? alert.kind : undefined}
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
            {alert.deliveryFailed
              ? '전달 안 됨'
              : alert.arrivedBy
                ? `${alert.arrivedBy} 도착`
                : '도착 대기'}
          </span>
        )}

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
            ? `마지막 방문: ${visit.nurseName} · ${formatAgo(visit.startedAt, now)}`
            : '방문 기록 없음'}
        </span>
      </button>
    </li>
  )
}
