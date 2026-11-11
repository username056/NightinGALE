// 초안 패널: 왼쪽에 서버가 정한 값(환자·양식·상태·구술 원문), 오른쪽에 Focus·D·A·R.
// 검토 중이면 고치고 확정한다. 확정하면 서버가 EMR 로 자동 전송하고, 확실히 실패한 기록만 복사해 붙여 넣는다.
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useCallback, useState } from 'react'
import { api } from '../../api/endpoints.ts'
import type { Draft } from '../../api/types.ts'
import { formatDateTime } from '../../lib/time.ts'
import type { WardState } from '../../realtime/index.ts'
import { CopyRecord } from './CopyRecord.tsx'
import { DraftEditor } from './DraftEditor.tsx'
import styles from './DraftPanel.module.css'
import { refreshPending } from '../pending/usePending.ts'
import { nurseName, SPEAKER_LABEL, STATUS_LABEL, TEMPLATE_LABEL } from './format.ts'
import { draftKey, useDraft } from './useDraft.ts'

export function DraftPanel({ draftId, ward }: { draftId: string; ward: WardState }) {
  const query = useDraft(draftId)
  const queryClient = useQueryClient()
  const [notice, setNotice] = useState<string | null>(null)
  const [discarded, setDiscarded] = useState<'discarded' | 'falseAlarm' | null>(null)

  // 앱이나 다른 PC 에서 먼저 고쳤다. 최신본으로 바꾸고 알린다(계획서 9절)
  const onConflict = useCallback(() => {
    setNotice('다른 곳에서 먼저 고쳤습니다. 최신본을 불러왔으니 내용을 다시 확인하세요.')
    void queryClient.invalidateQueries({ queryKey: draftKey(draftId) })
  }, [queryClient, draftId])

  if (discarded)
    return (
      <p className={styles.note}>
        {discarded === 'falseAlarm'
          ? '오경보로 종료했습니다. 경보를 낙상 아님으로 닫고 후속 초안과 음성을 폐기했습니다.'
          : '초안과 음성을 폐기했습니다. 경보는 그대로입니다.'}
      </p>
    )
  if (query.isPending) return <p className={styles.note}>초안을 불러오는 중…</p>
  if (query.isError) return <p className={styles.note}>초안을 불러오지 못했습니다</p>

  const draft = query.data
  const patientId = draft.patientMatch.patientId
  const patient = ward.patients.find((p) => p.emrPatientId === patientId)
  const fromAi = draft.aiFields.some((f) => f.source === 'FALLBACK')
    ? '규칙 대체(AI 실패)'
    : 'AI 초안'

  return (
    <div className={styles.draft}>
      <aside className={styles.source} aria-label="서버가 정한 값">
        <p className={styles.patient}>
          <strong>{patient?.name ?? patientId ?? '환자 미정'}</strong>
          {patient && (
            <span>
              {patient.roomLabel} {patient.bedLabel}
            </span>
          )}
        </p>
        <dl className={styles.meta}>
          <dt>상태</dt>
          <dd data-status={draft.status}>{STATUS_LABEL[draft.status]}</dd>
          <dt>양식</dt>
          <dd>{TEMPLATE_LABEL[draft.templateType]}</dd>
          <dt>녹음</dt>
          <dd>{nurseName(ward.nurses, draft.staffId)}</dd>
          <dt>작성</dt>
          <dd>{fromAi}</dd>
          {draft.confirmedBy && draft.confirmedAt && (
            <>
              <dt>확정</dt>
              <dd>
                {nurseName(ward.nurses, draft.confirmedBy)} · {formatDateTime(draft.confirmedAt)}
              </dd>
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
        <blockquote className={styles.dictation}>
          {draft.utterances.length === 0
            ? '(구술 없음)'
            : draft.utterances.map((u) => (
                <p key={u.utteranceId} className={styles.utterance}>
                  {u.speaker !== 'NURSE' && (
                    <span className={styles.speaker}>
                      {SPEAKER_LABEL[u.speaker] ?? u.speakerLabel}
                    </span>
                  )}
                  {u.text}
                </p>
              ))}
        </blockquote>
      </aside>

      <div className={styles.main}>
        {notice && (
          <p className={styles.notice} role="status">
            {notice}
          </p>
        )}
        {draft.status === 'DRAFT' ? (
          // 저장·확정으로 version 이 바뀌면 새 값으로 다시 시작한다
          <DraftEditor
            key={draft.version}
            draft={draft}
            onConflict={onConflict}
            onDiscarded={(reason) => {
              setDiscarded(reason)
              queryClient.removeQueries({ queryKey: draftKey(draftId) })
              void refreshPending(queryClient)
            }}
          />
        ) : (
          <>
            <DarView draft={draft} />
            <AfterConfirm draft={draft} />
          </>
        )}
      </div>
    </div>
  )
}

/** 확정 뒤: 전송 결과에 따라 기다리기·다시 보내기·복사 */
function AfterConfirm({ draft }: { draft: Draft }) {
  switch (draft.status) {
    case 'CONFIRMED':
    case 'SENDING':
      return <p className={styles.note}>EMR 로 보내는 중입니다…</p>
    case 'SENT':
      return <p className={styles.note}>EMR 에 저장됐습니다. 따로 붙여 넣지 않아도 됩니다.</p>
    case 'SEND_UNKNOWN':
      return <Resend draft={draft} />
    case 'SEND_FAILED':
    case 'COPIED':
      return <CopyRecord draft={draft} />
    default:
      return null
  }
}

function Resend({ draft }: { draft: Draft }) {
  const queryClient = useQueryClient()
  const resend = useMutation({
    mutationFn: () => api.resendDraft(draft.draftId),
    onSettled: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: draftKey(draft.draftId) }),
        refreshPending(queryClient),
      ]),
  })
  return (
    <div className={styles.resend}>
      <p className={styles.note}>
        EMR 에 저장됐는지 확인하지 못했습니다. 다시 보내도 같은 기록이 두 번 들어가지 않습니다.
      </p>
      <button
        type="button"
        className={styles.secondary}
        disabled={resend.isPending}
        onClick={() => resend.mutate()}
      >
        {resend.isPending ? '보내는 중…' : 'EMR 로 다시 보내기'}
      </button>
      {resend.isError && (
        <p role="alert" className={styles.error}>
          {resend.error.message}
        </p>
      )}
    </div>
  )
}

function DarView({ draft }: { draft: Draft }) {
  return (
    <dl className={styles.view}>
      {draft.fields.map((f) => (
        <div key={f.fieldKey} className={styles.viewRow}>
          <dt>{f.label}</dt>
          <dd>{f.value ?? ''}</dd>
        </div>
      ))}
    </dl>
  )
}
