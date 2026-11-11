// 경보 배너: 현장 확인 전(open) 경보 중 가장 급한 한 건 + "외 n건"(누르면 나머지 목록). 종류별 색(계획서 3절 W4).
// 후속 기록만 남은 경보(앱이 현장 확인했거나, 낙상 경보에 간호사가 도착함)는 배너에 올리지 않고 환자 카드에만 보인다.
// 순서: 도착 전 경보 → IEC 60601-1-8 우선순위 → 최근 것. 표시등도 우선순위를 따른다.
// 아무도 도착하지 않은 채 오래되면 배너가 맥박처럼 강해진다(alerts/escalation.ts).
// 경보가 없으면 "전원 감시 중 · n명"처럼 정상이라는 것도 보인다.
// 도착·현장 확인은 서버가 safety.event.updated 로 알려 준 값을 그대로 쓴다.
import { useState } from 'react'
import type { SafetyEvent } from '../../api/types.ts'
import { formatAgo, formatTime } from '../../lib/time.ts'
import { useSoundUnlocked } from '../../platform/index.ts'
import type { WardState } from '../../realtime/index.ts'
import styles from './AlertBanner.module.css'
import { AlertIcon } from './AlertShape.tsx'
import { nurseName } from '../drafts/format.ts'
import { escalationOf, formatWaiting } from './escalation.ts'
import {
  awaitingFollowup,
  byPriority,
  EVENT_KIND_LABEL,
  EVENT_PRIORITY,
  eventPlace,
  needsResponse,
  PRIORITY_LABEL,
} from './labels.ts'

interface Props {
  ward: WardState
  now: number
  /** 환자 이름을 누르면 지도에서 그 환자로 카메라를 옮긴다(디자인 v2) */
  onLocate?(emrPatientId: string): void
}

export function AlertBanner({ ward, now, onLocate }: Props) {
  const soundOn = useSoundUnlocked()
  const [showOthers, setShowOthers] = useState(false)
  const events = Object.values(ward.openEvents).filter(needsResponse).sort(byPriority)
  if (events.length === 0) return <AllClear ward={ward} />

  const [top, ...rest] = events

  return (
    <div className={styles.wrap}>
      <div
        className={styles.banner}
        data-kind={top.kind}
        data-priority={EVENT_PRIORITY[top.kind]}
        data-escalation={escalationOf(top, now)}
        role="alert"
      >
        <EventLine event={top} ward={ward} now={now} onLocate={onLocate} />
        {!soundOn && (
          <span className={styles.soundOff} title="상단의 근무 시작을 누르면 경보음이 납니다">
            소리 꺼짐
          </span>
        )}
        {rest.length > 0 && (
          <button
            type="button"
            className={styles.more}
            aria-expanded={showOthers}
            onClick={() => setShowOthers((v) => !v)}
          >
            외 {rest.length}건
          </button>
        )}
      </div>
      {showOthers && rest.length > 0 && (
        <ul className={styles.others} aria-label="다른 열린 경보">
          {rest.map((e) => (
            <li key={e.id} className={styles.other} data-kind={e.kind}>
              <EventLine event={e} ward={ward} now={now} onLocate={onLocate} />
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}

// 경보가 없을 때도 정상인지 확인할 수 있게 감시 상태를 같이 보인다.
// 감시 안 됨은 경보처럼 급하지 않으니 회색으로, 누가 빠졌는지 이름을 쓴다.
function AllClear({ ward }: { ward: WardState }) {
  const total = ward.patients.length
  const unmonitored = ward.patients.filter(
    (p) => ward.monitoring[p.emrPatientId]?.status === 'not_monitoring',
  )
  const followups = Object.values(ward.openEvents).filter(awaitingFollowup).length
  // EMR 장애면 환자 명단이 오래됐거나 비었다. "전원 감시 중 · 0명"처럼 정상으로 보이지 않게 한다
  const clear = unmonitored.length === 0 && !ward.emrStale

  return (
    <div className={styles.empty} data-clear={clear || undefined}>
      <span className={styles.clearDot} aria-hidden />
      <span>열린 경보 없음</span>
      {followups > 0 && <span>후속 기록 대기 {followups}건</span>}
      {ward.emrStale ? (
        <span className={styles.emrStale} role="status">
          EMR 연결 안 됨 ·{' '}
          {ward.emrFetchedAt
            ? `환자 명단 ${formatTime(ward.emrFetchedAt)} 기준`
            : '환자 명단을 받지 못함'}
        </span>
      ) : unmonitored.length === 0 ? (
        <span className={styles.clear}>전원 감시 중 · {total}명</span>
      ) : (
        <span>
          감시 중 {total - unmonitored.length}/{total}명 · 감시 안 됨{' '}
          {unmonitored.map((p) => p.name).join(', ')}
        </span>
      )}
    </div>
  )
}

function EventLine({
  event,
  ward,
  now,
  onLocate,
}: {
  event: SafetyEvent
  ward: WardState
  now: number
  onLocate?(emrPatientId: string): void
}) {
  const patient = ward.patients.find((p) => p.emrPatientId === event.emrPatientId)
  const zone = ward.layout.zones.find((z) => z.id === event.zoneId)
  // 서버 경보는 병실·침상이 비어 오기도 한다. 그때는 환자 명단의 병실·침상, 그다음 구역 이름
  const place =
    eventPlace(event) ||
    (patient ? `${patient.roomLabel} ${patient.bedLabel}` : '') ||
    zone?.label ||
    ''
  const priority = EVENT_PRIORITY[event.kind]
  const escalation = escalationOf(event, now)

  return (
    <>
      <span className={styles.lamp} data-priority={priority}>
        {PRIORITY_LABEL[priority]}
      </span>
      <strong className={styles.kind}>
        <AlertIcon kind={event.kind} />
        {EVENT_KIND_LABEL[event.kind]}
      </strong>
      {onLocate && event.emrPatientId ? (
        <button
          type="button"
          className={`${styles.who} ${styles.locate}`}
          title="지도에서 보기"
          onClick={() => onLocate(event.emrPatientId!)}
        >
          {patient?.name ?? event.emrPatientId}
          {place && ` · ${place}`}
        </button>
      ) : (
        <span className={styles.who}>
          {patient?.name ?? event.emrPatientId ?? '환자 미확인'}
          {place && ` · ${place}`}
        </span>
      )}
      {event.evidence && <span className={styles.evidence}>{event.evidence}</span>}
      <time className={styles.time} dateTime={event.occurredAt}>
        {formatTime(event.occurredAt)} ({formatAgo(event.occurredAt, now)})
      </time>
      {event.arrivedBy && event.arrivedAt ? (
        <span className={styles.arrived}>
          {nurseName(ward.nurses, event.arrivedBy)} 도착 · {formatTime(event.arrivedAt)}
        </span>
      ) : escalation > 0 ? (
        // 오래 기다릴수록 강하게. 얼마나 기다렸는지 같이 쓴다
        <span className={styles.overdue} data-escalation={escalation}>
          도착 대기 {formatWaiting(event.occurredAt, now)}
        </span>
      ) : (
        <span className={styles.waiting}>도착 대기</span>
      )}
    </>
  )
}
