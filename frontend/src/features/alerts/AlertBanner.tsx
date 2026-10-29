// 경보 배너: 최신 열린 경보 한 건 + "외 n건"(누르면 나머지 목록). 종류별 색(계획서 3절 W4).
// 수신 폰 수·"전달 안 됨"·도착은 서버가 safety.event.updated 로 알려 준 값을 그대로 쓴다.
import { useState } from 'react'
import type { SafetyEvent } from '../../api/types.ts'
import { formatAgo, formatTime } from '../../lib/time.ts'
import { useSoundUnlocked } from '../../platform/index.ts'
import type { WardState } from '../../realtime/index.ts'
import styles from './AlertBanner.module.css'
import { EVENT_KIND_LABEL } from './labels.ts'

export function AlertBanner({ ward, now }: { ward: WardState; now: number }) {
  const soundOn = useSoundUnlocked()
  const [showOthers, setShowOthers] = useState(false)
  const events = Object.values(ward.openEvents).sort((a, b) =>
    b.occurredAt.localeCompare(a.occurredAt),
  )
  if (events.length === 0) {
    return <div className={styles.empty}>열린 경보 없음</div>
  }

  const [latest, ...rest] = events

  return (
    <div className={styles.wrap}>
      <div className={styles.banner} data-kind={latest.kind} role="alert">
        <EventLine event={latest} ward={ward} now={now} />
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

function EventLine({ event, ward, now }: { event: SafetyEvent; ward: WardState; now: number }) {
  const patient = ward.patients.find((p) => p.emrPatientId === event.emrPatientId)
  const zone = ward.layout.zones.find((z) => z.id === event.zoneId)
  const place = [event.roomLabel, event.bedLabel].filter(Boolean).join(' ') || zone?.label || ''

  return (
    <>
      <strong className={styles.kind}>{EVENT_KIND_LABEL[event.kind]}</strong>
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
      ) : (
        <span className={styles.waiting}>도착 대기</span>
      )}
    </>
  )
}
