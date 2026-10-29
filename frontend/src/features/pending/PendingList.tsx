// 뼈대: 종류·대상만 한 줄씩. 눌러서 초안 패널 열기·확인 필요 선택은 FE-05 에서 채운다.
import type { PendingItem } from '../../api/types.ts'
import type { ConnectionStatus, WardState } from '../../realtime/index.ts'
import { EVENT_KIND_LABEL } from '../alerts/labels.ts'
import styles from './PendingList.module.css'
import { usePending } from './usePending.ts'

export function PendingList({ ward, status }: { ward: WardState; status: ConnectionStatus }) {
  const { data, isPending, isError } = usePending(ward.wardId, ward.pendingRevision, status)
  const nameOf = (id: string) => ward.patients.find((p) => p.emrPatientId === id)?.name ?? id

  if (isPending) return <p className={styles.note}>불러오는 중…</p>
  if (isError) return <p className={styles.note}>미처리 목록을 불러오지 못했습니다</p>
  if (data.items.length === 0) return <p className={styles.note}>미처리 없음</p>

  return (
    <ul className={styles.list} aria-label="미처리 목록">
      {data.items.map((item) => (
        <li key={item.id} className={styles.item}>
          {describe(item, nameOf)}
        </li>
      ))}
    </ul>
  )
}

function describe(item: PendingItem, nameOf: (id: string) => string) {
  switch (item.kind) {
    case 'unconfirmed_event':
      return `${EVENT_KIND_LABEL[item.eventKind]} 확정 대기 · ${nameOf(item.emrPatientId)}`
    case 'binding_needed':
      return `확인 필요 · "${item.text}" (${item.candidates.length}명 후보)`
    case 'draft_review':
      return `초안 검토 대기 · ${nameOf(item.emrPatientId)}`
    case 'uncopied_record':
      return `복사 안 한 기록 · ${nameOf(item.emrPatientId)}`
  }
}
