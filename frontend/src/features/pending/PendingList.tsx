// 미처리 4종(확인 전 경보·환자 미정 구술·검토 대기 초안·전송 실패 기록)을 한 줄씩 보여 준다.
// 누르면 초안 패널이나 확인 필요 선택이 열린다. 확인 전 경보는 앱이 현장 확인하므로 열지 않는다.
import type { UseQueryResult } from '@tanstack/react-query'
import type { PendingList as PendingData, PendingItem } from '../../api/types.ts'
import { formatAgo } from '../../lib/time.ts'
import type { WardState } from '../../realtime/index.ts'
import { EVENT_KIND_LABEL } from '../alerts/labels.ts'
import { nurseName } from '../drafts/format.ts'
import { sameSelection, selectionOf, type Selection } from '../drafts/selection.ts'
import {
  STAGE,
  TOTAL_STEPS,
  formatElapsed,
  visibleProgress,
  type ProgressRow,
} from './captureProgress.ts'
import styles from './PendingList.module.css'

interface Props {
  query: UseQueryResult<PendingData>
  ward: WardState
  now: number
  selected: Selection | null
  onSelect(selection: Selection): void
}

const KIND_LABEL: Record<PendingItem['kind'], string> = {
  unconfirmed_event: '경보 확인',
  binding_needed: '확인 필요',
  draft_review: '검토 대기',
  // EMR 자동 전송이 실패해 직접 붙여 넣어야 하는 기록
  uncopied_record: '전송 실패',
}

export function PendingList({ query, ward, now, selected, onSelect }: Props) {
  const { data, isPending, isError } = query
  const patientOf = (id: string) => ward.patients.find((p) => p.emrPatientId === id)
  const progress = visibleProgress(ward.captureProgress, now)
  const progressList =
    progress.length > 0 ? (
      <ul className={styles.list} aria-label="녹음 처리 중">
        {progress.map((row) => (
          <ProgressItem key={row.progress.visitId} row={row} now={now} patientOf={patientOf} />
        ))}
      </ul>
    ) : null

  let body
  if (isPending) body = <p className={styles.note}>불러오는 중…</p>
  else if (isError) body = <p className={styles.note}>미처리 목록을 불러오지 못했습니다</p>
  else if (data.items.length === 0)
    body = progressList ? null : <p className={styles.note}>미처리 없음</p>
  else body = <Items items={data.items} {...{ ward, now, selected, onSelect, patientOf }} />

  return (
    <>
      {progressList}
      {body}
    </>
  )
}

type PatientOf = (id: string) => { name: string; roomLabel: string; bedLabel: string } | undefined

function ProgressItem({
  row,
  now,
  patientOf,
}: {
  row: ProgressRow
  now: number
  patientOf: PatientOf
}) {
  const p = row.progress
  const stage = STAGE[p.stage]
  const patient = p.emrPatientId ? patientOf(p.emrPatientId) : undefined
  const who = patient
    ? `${patient.name} · ${patient.roomLabel} ${patient.bedLabel}`
    : (p.emrPatientId ?? '환자 미확인')
  let meta: string
  if (row.silent) meta = '소식 없음 · 폰에서 처리하지 못했을 수 있습니다'
  else if (stage.step)
    meta = `${stage.step}/${TOTAL_STEPS} ${stage.detail} · ${formatElapsed(p.startedAt, now)}`
  else meta = p.message ?? stage.detail
  return (
    <li>
      <div
        className={styles.item}
        data-kind="capture_progress"
        data-stage={row.silent ? 'SILENT' : p.stage}
        data-ended={row.ended || undefined}
        role="status"
      >
        <span className={styles.badge}>{row.silent ? '멈춤' : stage.label}</span>
        <span className={styles.title}>{who}</span>
        <span className={styles.meta}>
          {!row.ended && <span className={styles.spinner} aria-hidden />}
          {meta}
        </span>
      </div>
    </li>
  )
}

function Items({
  items,
  ward,
  now,
  selected,
  onSelect,
  patientOf,
}: Omit<Props, 'query'> & { items: PendingItem[]; patientOf: PatientOf }) {
  return (
    <ul className={styles.list} aria-label="미처리 목록">
      {items.map((item) => {
        const target = selectionOf(item)
        const { title, meta } = describe(item, now, patientOf, (id) => nurseName(ward.nurses, id))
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
  nurseOf: (staffId: string) => string | null,
): { title: string; meta: string } {
  switch (item.kind) {
    case 'unconfirmed_event': {
      const name = item.emrPatientId
        ? (patientOf(item.emrPatientId)?.name ?? item.emrPatientId)
        : '환자 미확인'
      return {
        title: `${EVENT_KIND_LABEL[item.eventKind]} · ${name}`,
        // 현장 확인은 앱이 한다. 그 뒤 후속 기록 초안이 검토 대기로 따로 온다
        meta: `현장 확인 전 · ${formatAgo(item.occurredAt, now)}`,
      }
    }
    case 'binding_needed':
      return {
        title: `"${item.text}"`,
        // 서버는 nurseName 에 사번을 싣는다
        meta: `${nurseOf(item.nurseName)} · 후보 ${item.candidates.length}명 · ${formatAgo(item.createdAt, now)}`,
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
