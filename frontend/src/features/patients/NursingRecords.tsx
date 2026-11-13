// 환자 EMR 간호기록(서버 GET /api/patients/{emrPatientId}/nursing-records). 모양은 Mock EMR 환자 화면의 간호기록을
// 따른다: 제목·건수·새로고침, 기록마다 양식 배지·기록 번호, 간호 일시 줄, 칸 표.
// 병동에서 EMR 에 직접 쓴 기록과 우리가 보낸 기록이 함께 온다. 작성자·받은 시각·출처는 보이지 않는다(대시보드에서 필요 없음).
// 기록 글은 사람이 쓴 글이라 텍스트로만 넣는다(HTML 로 해석하지 않는다).
// 어디에서 열지(환자 카드 등)는 이 컴포넌트가 정하지 않는다. 환자 ID 만 받는다.
import { useId } from 'react'
import type { EmrNursingRecord } from '../../api/emr.ts'
import { formatTime, seoulDate } from '../../lib/time.ts'
import { emrErrorText } from './emrErrors.ts'
import styles from './NursingRecords.module.css'
import { useNursingRecords } from './useNursingRecords.ts'

/** "2026-11-12 21:00"(서울) */
const recordedTime = (iso: string) => `${seoulDate(iso)} ${formatTime(iso)}`

export function NursingRecords({ emrPatientId }: { emrPatientId: string }) {
  const titleId = useId()
  const query = useNursingRecords(emrPatientId)
  const records = query.data

  return (
    <section className={styles.records} aria-labelledby={titleId}>
      <header className={styles.toolbar}>
        <h3 id={titleId} className={styles.title}>
          간호기록
        </h3>
        {records && <span className={styles.count}>{records.length}건</span>}
        <button type="button" className={styles.refresh} onClick={() => void query.refetch()}>
          새로고침
        </button>
        <span className={styles.hint}>5초마다 새로 불러옵니다</span>
      </header>

      {/* 다시 부르다 실패해도 앞서 받은 기록은 그대로 둔다 */}
      {query.error && (
        <p role="alert" className={styles.error}>
          {emrErrorText(query.error, '간호기록')}
        </p>
      )}
      {records ? (
        records.length > 0 ? (
          <ol className={styles.list} aria-label="간호기록 목록">
            {records.map((r) => (
              <RecordCard key={r.recordId} record={r} />
            ))}
          </ol>
        ) : (
          <p className={styles.empty}>간호기록이 없습니다.</p>
        )
      ) : (
        !query.error && <p className={styles.empty}>간호기록을 불러오는 중…</p>
      )}
    </section>
  )
}

function RecordCard({ record: r }: { record: EmrNursingRecord }) {
  // 우리 양식이 아니면 표시 이름이 없어 EMR 이 준 양식 이름을 그대로 쓴다
  const template = r.templateName ?? r.templateType
  return (
    <li className={styles.record} aria-label={`${template} ${r.recordId}`}>
      <h4 className={styles.recordTitle}>
        <span className={styles.badge}>{template}</span>
        {r.recordId}
      </h4>
      <p className={styles.meta}>간호 일시 {recordedTime(r.recordedAt)}</p>
      <table className={styles.fields}>
        <tbody>
          {r.fields.map((f) => (
            <tr key={f.fieldKey}>
              <th scope="row">{f.label}</th>
              <td>{f.value ?? '—'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </li>
  )
}
