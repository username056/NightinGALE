// 뼈대: 최신 열린 경보 한 줄 + "외 n건". 전달 상태·경보음·스타일은 FE-09 에서 채운다.
import type { WardState } from '../../realtime/index.ts'
import styles from './AlertBanner.module.css'
import { EVENT_KIND_LABEL } from './labels.ts'

export function AlertBanner({ ward }: { ward: WardState }) {
  const events = Object.values(ward.openEvents).sort((a, b) =>
    b.occurredAt.localeCompare(a.occurredAt),
  )
  if (events.length === 0) {
    return <div className={styles.empty}>열린 경보 없음</div>
  }

  const [latest, ...rest] = events
  const patient = ward.patients.find((p) => p.emrPatientId === latest.emrPatientId)
  const place = [latest.roomLabel, latest.bedLabel].filter(Boolean).join(' ')
  const arrival = latest.arrivedBy ? `${latest.arrivedBy} 도착` : '도착 대기'

  return (
    <div className={styles.banner} role="alert">
      <strong>{EVENT_KIND_LABEL[latest.kind]}</strong>
      <span>{patient?.name ?? latest.emrPatientId}</span>
      <span>{place}</span>
      <span>수신 {latest.receivedCount}대</span>
      <span>{arrival}</span>
      {rest.length > 0 && <span className={styles.more}>외 {rest.length}건</span>}
    </div>
  )
}
