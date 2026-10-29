// 뼈대: 이름·병실·침상·낙상 고위험·마지막 방문. 카드 모양과 지도 연동은 FE-10 에서 채운다.
import { formatAgo } from '../../lib/time.ts'
import type { WardState } from '../../realtime/index.ts'
import styles from './PatientList.module.css'

export function PatientList({ ward, now }: { ward: WardState; now: number }) {
  const withAlert = new Set(Object.values(ward.openEvents).map((e) => e.emrPatientId))
  // 경보 있는 환자가 위로(계획서 3절)
  const patients = [...ward.patients].sort(
    (a, b) => Number(withAlert.has(b.emrPatientId)) - Number(withAlert.has(a.emrPatientId)),
  )

  return (
    <ul className={styles.list}>
      {patients.map((p) => {
        const visit = ward.lastVisits[p.emrPatientId]
        return (
          <li key={p.emrPatientId} className={styles.item}>
            <div className={styles.head}>
              <strong>{p.name}</strong>
              <span>
                {p.roomLabel} {p.bedLabel}
              </span>
              {p.fallHighRisk && <span className={styles.risk}>낙상 고위험</span>}
              {withAlert.has(p.emrPatientId) && <span className={styles.alert}>경보</span>}
            </div>
            <div className={styles.visit}>
              {visit
                ? `마지막 방문: ${visit.nurseName} · ${formatAgo(visit.startedAt, now)}`
                : '방문 기록 없음'}
            </div>
          </li>
        )
      })}
    </ul>
  )
}
