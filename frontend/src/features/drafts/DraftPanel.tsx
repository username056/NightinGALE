// 초안 패널: 왼쪽에 서버가 정한 값(환자·출처·구술 원문), 오른쪽에 Focus·D·A·R.
// 검토 중이면 고치고 확정하고, 확정했으면 EMR 에 붙여 넣도록 복사한다(계획서 3절, 차팅 MVP 확정·복사).
import { useQueryClient } from '@tanstack/react-query'
import { useCallback, useState } from 'react'
import type { Draft } from '../../api/types.ts'
import { formatDateTime } from '../../lib/time.ts'
import type { WardState } from '../../realtime/index.ts'
import { CopyRecord } from './CopyRecord.tsx'
import { DraftEditor } from './DraftEditor.tsx'
import styles from './DraftPanel.module.css'
import { DAR_KEYS, DAR_LABEL, FALL_CHECK_LABEL, UNSURE } from './format.ts'
import { draftKey, useDraft } from './useDraft.ts'

const STATUS_LABEL: Record<Draft['status'], string> = {
  draft: '검토 중',
  confirmed: '확정 · 복사 전',
  copied: '복사함',
}

export function DraftPanel({ draftId, ward }: { draftId: string; ward: WardState }) {
  const query = useDraft(draftId)
  const queryClient = useQueryClient()
  const [notice, setNotice] = useState<string | null>(null)

  // 앱이나 다른 PC 에서 먼저 고쳤다. 최신본으로 바꾸고 알린다(계획서 9절)
  const onConflict = useCallback(() => {
    setNotice('다른 곳에서 먼저 고쳤습니다. 최신본을 불러왔으니 내용을 다시 확인하세요.')
    void queryClient.invalidateQueries({ queryKey: draftKey(draftId) })
  }, [queryClient, draftId])

  if (query.isPending) return <p className={styles.note}>초안을 불러오는 중…</p>
  if (query.isError) return <p className={styles.note}>초안을 불러오지 못했습니다</p>

  const draft = query.data
  const patient = ward.patients.find((p) => p.emrPatientId === draft.emrPatientId)
  const event = draft.source.kind === 'event' ? ward.openEvents[draft.source.id] : undefined

  return (
    <div className={styles.draft}>
      <aside className={styles.source} aria-label="서버가 정한 값">
        <p className={styles.patient}>
          <strong>{patient?.name ?? draft.emrPatientId}</strong>
          {patient && (
            <span>
              {patient.roomLabel} {patient.bedLabel}
            </span>
          )}
        </p>
        <dl className={styles.meta}>
          <dt>상태</dt>
          <dd data-status={draft.status}>{STATUS_LABEL[draft.status]}</dd>
          <dt>출처</dt>
          <dd>{draft.source.kind === 'event' ? '경보 처리 기록' : '방문 중 구술'}</dd>
          {event && (
            <>
              <dt>근거</dt>
              <dd>{event.evidence}</dd>
            </>
          )}
          <dt>작성</dt>
          <dd>{draft.generatedBy === 'llm' ? 'AI 초안' : '규칙 대체(AI 실패)'}</dd>
          {draft.confirmedBy && draft.confirmedAt && (
            <>
              <dt>확정</dt>
              <dd>
                {draft.confirmedBy} · {formatDateTime(draft.confirmedAt)}
              </dd>
            </>
          )}
          {draft.fallCheckResult && draft.status !== 'draft' && (
            <>
              <dt>낙상 확인</dt>
              <dd>{FALL_CHECK_LABEL[draft.fallCheckResult]}</dd>
            </>
          )}
          {draft.copiedAt && (
            <>
              <dt>복사</dt>
              <dd>{formatDateTime(draft.copiedAt)}</dd>
            </>
          )}
        </dl>
        <h3 className={styles.subTitle}>구술 원문</h3>
        <blockquote className={styles.dictation}>{draft.dictation || '(구술 없음)'}</blockquote>
      </aside>

      <div className={styles.main}>
        {notice && (
          <p className={styles.notice} role="status">
            {notice}
          </p>
        )}
        {draft.status === 'draft' ? (
          // 저장·확정으로 version 이 바뀌면 새 값으로 다시 시작한다
          <DraftEditor
            key={draft.version}
            draft={draft}
            nurses={ward.nurses}
            onConflict={onConflict}
          />
        ) : (
          <>
            <DarView draft={draft} />
            <CopyRecord draft={draft} />
          </>
        )}
      </div>
    </div>
  )
}

function DarView({ draft }: { draft: Draft }) {
  return (
    <dl className={styles.view}>
      {DAR_KEYS.map((k) => (
        <div
          key={k}
          className={styles.viewRow}
          data-unsure={draft[k].includes(UNSURE) || undefined}
        >
          <dt>{DAR_LABEL[k]}</dt>
          <dd>{draft[k]}</dd>
        </div>
      ))}
    </dl>
  )
}
