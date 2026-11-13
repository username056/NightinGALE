// 환자 정보(API-07). 모양은 Mock EMR 환자 화면의 "환자 정보"를 따른다. 항목도 같다:
// 환자 ID·이름·생년월일·성별·진단·입원일·병실·침상·낙상 고위험·상태. '마지막 변경'은 서버 API-07 에 없어 두지 않는다.
// 1280×720 화면에서 간호기록이 함께 보이도록 두 항목씩 한 줄에 놓는다. 수정 칸은 두지 않는다(대시보드는 EMR 을 고치지 않음).
import { Fragment, useId } from 'react'
import type { EmrPatientStatus, PatientDetail } from '../../api/emr.ts'
import { formatTime, seoulDate } from '../../lib/time.ts'
import styles from './EmrPatientInfo.module.css'
import { emrErrorText } from './emrErrors.ts'
import { usePatientDetail } from './usePatientDetail.ts'

const SEX: Record<string, string> = { F: '여', M: '남' }
const STATUS: Record<EmrPatientStatus, string> = { ADMITTED: '입원', DISCHARGED: '퇴원' }

/** "2026-11-12 21:00"(서울) */
const dateTime = (iso: string) => `${seoulDate(iso)} ${formatTime(iso)}`

function items(p: PatientDetail): [label: string, value: string][] {
  return [
    ['환자 ID', p.emrPatientId],
    ['이름', p.name],
    ['생년월일', p.birthDate ?? '-'],
    ['성별', p.sex ? (SEX[p.sex] ?? p.sex) : '-'],
    ['진단', p.diagnosis ?? '-'],
    ['입원일', p.admittedAt ?? '-'],
    ['병실·침상', `${p.roomName} ${p.bedNo}번`],
    ['낙상 고위험', p.fallHighRisk ? '예' : '아니요'],
    ['상태', STATUS[p.status] ?? p.status],
  ]
}

export function EmrPatientInfo({ emrPatientId }: { emrPatientId: string }) {
  const titleId = useId()
  const query = usePatientDetail(emrPatientId)
  const patient = query.data

  return (
    <section className={styles.info} aria-labelledby={titleId}>
      <h3 id={titleId} className={styles.title}>
        환자 정보
      </h3>
      {query.error && (
        <p role="alert" className={styles.error}>
          {emrErrorText(query.error, '환자 정보')}
        </p>
      )}
      {patient ? (
        <>
          <dl className={styles.items}>
            {items(patient).map(([label, value]) => (
              <Fragment key={label}>
                <dt>{label}</dt>
                <dd>{value}</dd>
              </Fragment>
            ))}
          </dl>
          {patient.emrStale && (
            <p className={styles.stale}>
              EMR 이 응답하지 않아 {dateTime(patient.emrFetchedAt)}에 읽은 정보입니다.
            </p>
          )}
        </>
      ) : (
        !query.error && <p className={styles.loading}>환자 정보를 불러오는 중…</p>
      )}
    </section>
  )
}
