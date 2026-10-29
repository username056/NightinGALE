// 미처리 3종(+검토 대기 초안)을 한 줄씩 보여 준다. 누르면 초안 패널이나 확인 필요 선택이 열린다.
import type { UseQueryResult } from '@tanstack/react-query'
import type { PendingList as PendingData, PendingItem } from '../../api/types.ts'
import { formatAgo } from '../../lib/time.ts'
import type { WardState } from '../../realtime/index.ts'
import { EVENT_KIND_LABEL } from '../alerts/labels.ts'
import { sameSelection, selectionOf, type Selection } from '../drafts/selection.ts'
import styles from './PendingList.module.css'

interface Props {
  query: UseQueryResult<PendingData>
  ward: WardState
  now: number
  selected: Selection | null
  onSelect(selection: Selection): void
}

const KIND_LABEL: Record<PendingItem['kind'], string> = {
  unconfirmed_event: '경보 확정',
  binding_needed: '확인 필요',
  draft_review: '검토 대기',
  uncopied_record: '복사 안 함',
}

export function PendingList({ query, ward, now, selected, onSelect }: Props) {
  const { data, isPending, isError } = query

  if (isPending) return <p className={styles.note}>불러오는 중…</p>
  if (isError) return <p className={styles.note}>미처리 목록을 불러오지 못했습니다</p>
  if (data.items.length === 0) return <p className={styles.note}>미처리 없음</p>

  const patientOf = (id: string) => ward.patients.find((p) => p.emrPatientId === id)

  return (
    <ul className={styles.list} aria-label="미처리 목록">
      {data.items.map((item) => {
        const target = selectionOf(item)
        const { title, meta } = describe(item, now, patientOf)
        return (
          <li key={item.id}>
            <button
              type="button"
              className={styles.item}
              data-kind={item.kind}
              aria-current={sameSelection(target, selected) || undefined}
              disabled={!target}
              onClick={() => target && onSelect(target)}
            >
              <span className={styles.badge}>{KIND_LABEL[item.kind]}</span>
              <span className={styles.title}>{title}</span>
              <span className={styles.meta}>{meta}</span>
            </button>
          </li>
        )
      })}
    </ul>
  )
}

function describe(
  item: PendingItem,
  now: number,
  patientOf: (id: string) => { name: string; roomLabel: string; bedLabel: string } | undefined,
): { title: string; meta: string } {
  switch (item.kind) {
    case 'unconfirmed_event': {
      const name = patientOf(item.emrPatientId)?.name ?? item.emrPatientId
      return {
        title: `${EVENT_KIND_LABEL[item.eventKind]} · ${name}`,
        meta: item.draftId ? formatAgo(item.occurredAt, now) : '초안 준비 전',
      }
    }
    case 'binding_needed':
      return {
        title: `"${item.text}"`,
        meta: `${item.nurseName} · 후보 ${item.candidates.length}명 · ${formatAgo(item.createdAt, now)}`,
      }
    case 'draft_review': {
      const p = patientOf(item.emrPatientId)
      return {
        title: p ? `${p.name} · ${p.roomLabel} ${p.bedLabel}` : item.emrPatientId,
        meta: formatAgo(item.createdAt, now),
      }
    }
    case 'uncopied_record': {
      const p = patientOf(item.emrPatientId)
      return {
        title: p ? `${p.name} · ${p.roomLabel} ${p.bedLabel}` : item.emrPatientId,
        meta: `확정 ${formatAgo(item.confirmedAt, now)}`,
      }
    }
  }
}
