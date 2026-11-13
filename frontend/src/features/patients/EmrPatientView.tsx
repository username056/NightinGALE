// 환자 EMR 화면: Mock EMR 환자 화면처럼 위에 환자 정보, 아래에 간호기록. 환자 ID 하나만 받는다.
// 어디에서 열지(지도 마커 → 환자 카드 → 이 화면)는 이 컴포넌트가 정하지 않는다.
// alerts 를 주면 간호기록 제목줄의 '알림' 버튼으로 그 환자의 경보 이력을 볼 수 있다.
import type { ReactNode } from 'react'
import { EmrPatientInfo } from './EmrPatientInfo.tsx'
import styles from './EmrPatientView.module.css'
import { NursingRecords } from './NursingRecords.tsx'

export function EmrPatientView({
  emrPatientId,
  alerts,
}: {
  emrPatientId: string
  /** 이 환자의 경보 이력(간호기록 자리에 바꿔 보인다) */
  alerts?: ReactNode
}) {
  return (
    <div className={styles.view}>
      <EmrPatientInfo emrPatientId={emrPatientId} />
      <NursingRecords emrPatientId={emrPatientId} alerts={alerts} />
    </div>
  )
}
