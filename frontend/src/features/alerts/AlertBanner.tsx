// 경보 배너: 가장 급한 열린 경보 한 건 + "외 n건"(누르면 나머지 목록). 종류별 색(계획서 3절 W4).
// 순서: 도착 전 경보 → IEC 60601-1-8 우선순위 → 최근 것. 표시등도 우선순위를 따른다.
// 아무도 도착하지 않은 채 오래되면 배너가 맥박처럼 강해진다(alerts/escalation.ts).
// 경보가 없으면 "전원 감시 중 · n명"처럼 정상이라는 것도 보인다.
// 수신 폰 수·"전달 안 됨"·도착은 서버가 safety.event.updated 로 알려 준 값을 그대로 쓴다.
import { useState } from 'react'
import type { SafetyEvent } from '../../api/types.ts'
import { formatAgo, formatTime } from '../../lib/time.ts'
import { useSoundUnlocked } from '../../platform/index.ts'
import type { WardState } from '../../realtime/index.ts'
import styles from './AlertBanner.module.css'
import { AlertIcon } from './AlertShape.tsx'
import { escalationOf, formatWaiting } from './escalation.ts'
import { byPriority, EVENT_KIND_LABEL, EVENT_PRIORITY, PRIORITY_LABEL } from './labels.ts'

export function AlertBanner({ ward, now }: { ward: WardState; now: number }) {
  const soundOn = useSoundUnlocked()
  const [showOthers, setShowOthers] = useState(false)
  const events = Object.values(ward.openEvents).sort(byPriority)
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
        <EventLine event={top} ward={ward} now={now} />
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
              <EventLine event={e} ward={ward} now={now} />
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

  return (
    <div className={styles.empty} data-clear={unmonitored.length === 0 || undefined}>
      <span className={styles.clearDot} aria-hidden />
      <span>열린 경보 없음</span>
      {unmonitored.length === 0 ? (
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

function EventLine({ event, ward, now }: { event: SafetyEvent; ward: WardState; now: number }) {
  const patient = ward.patients.find((p) => p.emrPatientId === event.emrPatientId)
  const zone = ward.layout.zones.find((z) => z.id === event.zoneId)
  const place = [event.roomLabel, event.bedLabel].filter(Boolean).join(' ') || zone?.label || ''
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
      <span className={styles.who}>
        {patient?.name ?? event.emrPatientId} · {place}
      </span>
      <span className={styles.evidence}>{event.evidence}</span>
      <time className={styles.time} dateTime={event.occurredAt}>
        {formatTime(event.occurredAt)} ({formatAgo(event.occurredAt, now)})
      </time>
      {event.deliveryFailed ? (
        <span className={styles.failed}>전달 안 됨</span>
      ) : (
        <span>수신 {event.receivedCount}대</span>
      )}
      {event.arrivedBy && event.arrivedAt ? (
        <span className={styles.arrived}>
          {event.arrivedBy} 도착 · {formatTime(event.arrivedAt)}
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
