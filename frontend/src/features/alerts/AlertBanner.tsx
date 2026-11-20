// 경보 배너: 현장 확인 전(open) 경보 중 가장 급한 한 건 + "외 n건"(누르면 나머지 목록). 종류별 색(계획서 3절 W4).
// 후속 기록만 남은 경보(앱이 현장 확인했거나, 낙상 경보에 간호사가 도착함)는 배너에 올리지 않고 환자 카드에만 보인다.
// 순서: 도착 전 경보 → IEC 60601-1-8 우선순위 → 최근 것. 표시등도 우선순위를 따른다.
// 아무도 도착하지 않은 채 오래되면 배너가 맥박처럼 강해진다(alerts/escalation.ts).
// 경보가 없으면 "전원 감시 중 · n명"처럼 정상이라는 것도 보인다.
// 도착·현장 확인은 서버가 safety.event.updated 로 알려 준 값을 그대로 쓴다.
import { useState, type ReactNode } from 'react'
import type { SafetyEvent } from '../../api/types.ts'
import { config } from '../../config.ts'
import { formatAgo, formatTime } from '../../lib/time.ts'
import { useSoundUnlocked } from '../../platform/index.ts'
import type { WardState } from '../../realtime/index.ts'
import styles from './AlertBanner.module.css'
import { AlertIcon } from './AlertShape.tsx'
import { nurseName } from '../drafts/format.ts'
import { escalationOf, formatWaiting } from './escalation.ts'
import {
  byPriority,
  EVENT_KIND_LABEL,
  EVENT_PRIORITY,
  alertPlace,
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
  // 대응할 경보가 없으면 카드를 띄우지 않는다(후속 기록 대기·감시 상태 카드도 두지 않는다. 지난 경보는 오른쪽 알림에서 본다)
  if (events.length === 0) return null

  const [top, ...rest] = events

  // 카드 = 경보 색 머리띠(표시등·종류·외 n건) + 흰 몸통(환자 → 장소·근거 → 시각·도착 상태)
  return (
    <div className={styles.wrap}>
      <div
        className={styles.banner}
        data-kind={top.kind}
        data-priority={EVENT_PRIORITY[top.kind]}
        data-escalation={escalationOf(top, now)}
        role="alert"
      >
        <div className={styles.head}>
          <EventHead event={top} />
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
        <div className={styles.body}>
          <EventBody event={top} ward={ward} now={now} onLocate={onLocate}>
            {config.alertSound && !soundOn && (
              <span className={styles.soundOff} title="화면을 한 번 누르면 경보음이 켜집니다">
                소리 꺼짐
              </span>
            )}
          </EventBody>
        </div>
      </div>
      {showOthers && rest.length > 0 && (
        <ul className={styles.others} aria-label="다른 열린 경보">
          {rest.map((e) => (
            <li key={e.id} className={styles.other} data-kind={e.kind}>
              <div className={styles.otherHead}>
                <EventHead event={e} />
              </div>
              <EventBody event={e} ward={ward} now={now} onLocate={onLocate} />
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}

/** 머리: 우선순위 표시등 + 경보 종류 */
function EventHead({ event }: { event: SafetyEvent }) {
  const priority = EVENT_PRIORITY[event.kind]
  return (
    <>
      <span className={styles.lamp} data-priority={priority}>
        {PRIORITY_LABEL[priority]}
      </span>
      <strong className={styles.kind}>
        <AlertIcon kind={event.kind} />
        {EVENT_KIND_LABEL[event.kind]}
      </strong>
    </>
  )
}

/** 몸통: 환자 이름(크게) · 장소, 근거, 발생 시각과 도착 상태 */
function EventBody({
  event,
  ward,
  now,
  onLocate,
  children,
}: {
  event: SafetyEvent
  ward: WardState
  now: number
  onLocate?(emrPatientId: string): void
  /** 시각 줄 끝에 덧붙일 것(소리 꺼짐) */
  children?: ReactNode
}) {
  const patient = ward.patients.find((p) => p.emrPatientId === event.emrPatientId)
  // 낙상은 넘어진 곳(구역)이 먼저, 그 밖은 병실·침상이 먼저(alerts/labels.ts)
  const place = alertPlace(event, patient, ward.layout.zones)
  const escalation = escalationOf(event, now)
  const name = patient?.name ?? event.emrPatientId ?? '환자 미확인'
  const who = (
    <>
      <span className={styles.name}>{name}</span>
      {place && <span className={styles.place}> · {place}</span>}
    </>
  )

  return (
    <>
      {onLocate && event.emrPatientId ? (
        <button
          type="button"
          className={`${styles.who} ${styles.locate}`}
          title="지도에서 보기"
          onClick={() => onLocate(event.emrPatientId!)}
        >
          {who}
        </button>
      ) : (
        <span className={styles.who}>{who}</span>
      )}
      {event.evidence && <span className={styles.evidence}>{event.evidence}</span>}
      <span className={styles.meta}>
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
        {children}
      </span>
    </>
  )
}
