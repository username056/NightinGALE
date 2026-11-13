// 알림: 병동 경보 이력(GET /api/alerts, 최신순). 열린 경보뿐 아니라 확인·종료된 경보까지 시간순으로 보인다.
// 실시간 경보 배너(AlertBanner)는 그대로 두고, 이 목록은 지난 경보를 돌아보는 용도다.
// 경보가 새로 열리거나 닫히면(openEvents 가 바뀌면) 다시 부르고, 그 밖에도 30초마다 부른다.
// emrPatientId 를 주면 그 환자 경보만 보인다(EMR 화면의 알림)
import { useQuery } from '@tanstack/react-query'
import { api } from '../../api/endpoints.ts'
import type { AlertStatus, AlertSummary, AlertType } from '../../api/types.ts'
import { formatAgo, formatTime, seoulDate } from '../../lib/time.ts'
import type { WardState } from '../../realtime/index.ts'
import styles from './AlertHistory.module.css'

const TYPE_LABEL: Record<AlertType, string> = {
  FALL: '낙상',
  FALL_SUSPECT: '낙상 의심',
  EXIT_APPROACH: '이탈 접근',
  BEHAVIOR: '패턴 변화',
}

/** 경보 색(배너와 같은 우선순위 색) */
const TYPE_TONE: Record<AlertType, 'fall' | 'exit' | 'pattern'> = {
  FALL: 'fall',
  FALL_SUSPECT: 'fall',
  EXIT_APPROACH: 'exit',
  BEHAVIOR: 'pattern',
}

const STATUS_LABEL: Record<AlertStatus, string> = {
  OPEN: '대응 전',
  CONFIRMED: '확인됨',
  CLOSED: '종료',
}

const RESULT_LABEL: Record<string, string> = {
  FALL: '낙상 맞음',
  NOT_FALL: '오경보',
  CHECKED: '확인함',
}

const POLL_MS = 30_000

export function AlertHistory({
  ward,
  now,
  emrPatientId,
}: {
  ward: WardState
  now: number
  /** 있으면 이 환자 경보만 */
  emrPatientId?: string
}) {
  // 열린 경보가 바뀌면 이력도 다시 부른다
  const openKey = Object.values(ward.openEvents)
    .map((e) => `${e.id}:${e.status}:${e.arrivedAt ?? ''}`)
    .sort()
    .join('|')
  const query = useQuery({
    queryKey: ['alerts', ward.wardId, emrPatientId ?? null, openKey],
    queryFn: ({ signal }) => api.alerts(50, signal, emrPatientId),
    refetchInterval: POLL_MS,
    placeholderData: (previous) => previous,
  })

  if (query.isPending) return <p className={styles.empty}>불러오는 중…</p>
  if (query.isError) return <p className={styles.empty}>경보 이력을 불러오지 못했습니다.</p>
  const items = query.data.items
  if (items.length === 0)
    return (
      <p className={styles.empty}>
        {emrPatientId ? '이 환자의 경보 이력이 없습니다.' : '경보 이력이 없습니다.'}
      </p>
    )

  return (
    <ol className={styles.list} aria-label={emrPatientId ? '환자 경보 이력' : '경보 이력'}>
      {items.map((a) => (
        <Item key={a.alertId} alert={a} ward={ward} now={now} />
      ))}
    </ol>
  )
}

function Item({ alert: a, ward, now }: { alert: AlertSummary; ward: WardState; now: number }) {
  const patient = ward.patients.find((p) => p.emrPatientId === a.emrPatientId)
  const nurse = (staffId: string | null) =>
    staffId ? (ward.nurses.find((n) => n.id === staffId)?.name ?? staffId) : null
  const place = [a.roomName ?? patient?.roomLabel, a.bedNo !== null ? `${a.bedNo}번 침상` : null]
    .filter(Boolean)
    .join(' ')
  const arrived = nurse(a.arrivedBy)
  return (
    <li className={styles.item} data-tone={TYPE_TONE[a.type]} data-status={a.status}>
      <div className={styles.head}>
        <span className={styles.type}>{TYPE_LABEL[a.type]}</span>
        <span className={styles.status} data-status={a.status}>
          {STATUS_LABEL[a.status]}
          {a.result && ` · ${RESULT_LABEL[a.result] ?? a.result}`}
        </span>
        <time className={styles.time} dateTime={a.occurredAt}>
          {seoulDate(a.occurredAt)} {formatTime(a.occurredAt)}
        </time>
      </div>
      <div className={styles.who}>
        {patient?.name ?? '환자 미확인'}
        {place && <span className={styles.place}> · {place}</span>}
      </div>
      <div className={styles.meta}>
        {formatAgo(a.occurredAt, now)}
        {arrived && a.arrivedAt && ` · ${arrived} 도착 ${formatTime(a.arrivedAt)}`}
      </div>
    </li>
  )
}
