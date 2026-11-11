// 검토 중 초안: 서버 양식의 칸(Focus·D·A·R)을 고쳐 저장하고 확정한다. 확정자는 토큰의 간호사다(서버가 정함).
// 저장(PATCH fields)·확정 모두 version 을 보내고, version 충돌이면 onConflict 로 최신본을 다시 받는다.
// 폐기는 초안만 지우고 경보는 그대로 둔다. 낙상 후속 기록의 "오경보로 종료"는 경보를 낙상 아님으로 닫고,
// 서버가 같은 트랜잭션에서 그 경보의 후속 초안을 모두 폐기한다(요청 하나라 중간 상태가 없다).
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { ApiError } from '../../api/client.ts'
import { api } from '../../api/endpoints.ts'
import type { Draft } from '../../api/types.ts'
import styles from './DraftEditor.module.css'
import { refreshPending } from '../pending/usePending.ts'
import { changedFields, initialValues, missingFields, type FieldValues } from './format.ts'
import { draftKey } from './useDraft.ts'

interface Props {
  draft: Draft
  onConflict(): void
  /** discarded: 초안만 폐기, falseAlarm: 경보를 낙상 아님으로 닫고 후속 초안 폐기 */
  onDiscarded(reason: 'discarded' | 'falseAlarm'): void
}

const VERSION_CONFLICT = 'CHARTING_DRAFT_VERSION_CONFLICT'

const WARNING_TEXT: Record<string, (name: string | null) => string> = {
  OTHER_PATIENT_NAME: (name) => `다른 환자 이름(${name ?? '?'})이 들어 있습니다`,
  NAME_CHECK_UNAVAILABLE: () => 'EMR 이 응답하지 않아 다른 환자 이름 검사를 하지 못했습니다',
}

const isVersionConflict = (e: unknown) =>
  e instanceof ApiError && e.isConflict && (e.code === VERSION_CONFLICT || e.code === undefined)

export function DraftEditor({ draft, onConflict, onDiscarded }: Props) {
  const queryClient = useQueryClient()
  const [values, setValues] = useState<FieldValues>(() => initialValues(draft))
  // 폐기는 되돌릴 수 없어 한 번 더 누르게 한다
  const [armed, setArmed] = useState<'discard' | 'falseAlarm' | null>(null)

  const changed = changedFields(draft, values)
  const dirty = changed.length > 0
  const isFallFollowup = draft.templateType === 'FALL_FOLLOWUP'
  const alertId = isFallFollowup ? draft.alertId : null

  // 응답은 일부 값만 오므로 저장·확정 뒤에는 초안을 다시 부른다. 서버가 pending.changed 를 보내지 않아 미처리도 같이
  const refresh = () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: draftKey(draft.draftId) }),
      refreshPending(queryClient),
    ])
  const onError = (error: Error) => {
    if (isVersionConflict(error)) onConflict()
    else void refresh()
  }

  const saveFields = (version: number) =>
    api.updateDraftFields(draft.draftId, {
      version,
      fields: changed.map((f) => ({ fieldKey: f.fieldKey, value: values[f.fieldKey] || null })),
    })

  const save = useMutation({
    mutationFn: () => saveFields(draft.version),
    onSuccess: refresh,
    onError,
  })

  const confirm = useMutation({
    mutationFn: async () => {
      let version = draft.version
      if (dirty) version = (await saveFields(version)).version
      return api.confirmDraft(draft.draftId, { version })
    },
    onSuccess: refresh,
    onError,
  })

  // 초안만 지운다. 경보는 바꾸지 않는다(중복·잘못 붙은 구술 정리)
  const discard = useMutation({
    mutationFn: () => api.discardDraft(draft.draftId, draft.version),
    onSuccess: () => onDiscarded('discarded'),
    onError,
  })

  // 경보를 낙상 아님으로 닫는다. 서버가 이 초안을 포함한 후속 기록을 함께 폐기한다
  const falseAlarm = useMutation({
    mutationFn: () => api.confirmAlert(alertId!, 'NOT_FALL'),
    onSuccess: () => onDiscarded('falseAlarm'),
  })

  const blockers = [
    ...(draft.patientMatch.status === 'REVIEW_REQUIRED' ? ['환자를 먼저 정하세요'] : []),
    ...missingFields(draft.fields, values).map((f) => `${f.label}을(를) 채우세요`),
  ]
  const busy = save.isPending || confirm.isPending || discard.isPending || falseAlarm.isPending
  const error = [save.error, confirm.error, discard.error].find(
    (e): e is Error => !!e && !isVersionConflict(e),
  )
  const errorMessage =
    error?.message ??
    (falseAlarm.error instanceof ApiError && falseAlarm.error.code === 'ALERT_NOT_OPEN'
      ? '이미 현장에서 확인된 경보라 오경보로 종료할 수 없습니다. 기록이 필요 없으면 초안만 폐기하세요.'
      : falseAlarm.error?.message)

  return (
    <form
      className={styles.editor}
      onSubmit={(e) => {
        e.preventDefault()
        if (blockers.length === 0) confirm.mutate()
      }}
    >
      {draft.generationState === 'GENERATING' && (
        <p className={styles.hint} role="status">
          AI 초안을 만드는 중입니다. 직접 적어도 됩니다.
        </p>
      )}
      {draft.generationState === 'FAILED' && (
        <p className={styles.hint}>AI 초안을 만들지 못했습니다. 직접 적어 주세요.</p>
      )}
      {draft.warnings.length > 0 && (
        <ul className={styles.warnings} aria-label="초안 경고">
          {draft.warnings.map((w) => (
            <li key={`${w.code}:${w.fieldKey ?? ''}:${w.name ?? ''}`}>
              {(WARNING_TEXT[w.code] ?? (() => w.code))(w.name)}
            </li>
          ))}
        </ul>
      )}

      <fieldset className={styles.fields} disabled={busy}>
        <legend className={styles.legend}>간호기록 (DAR)</legend>
        {draft.fields.map((f) => {
          const value = values[f.fieldKey] ?? ''
          const onChange = (next: string) => setValues({ ...values, [f.fieldKey]: next })
          return (
            <label key={f.fieldKey} className={styles.field}>
              <span className={styles.label}>{f.label}</span>
              {f.fieldKey === 'focus' ? (
                <input value={value} maxLength={40} onChange={(e) => onChange(e.target.value)} />
              ) : (
                <textarea
                  rows={2}
                  value={value}
                  maxLength={1000}
                  onChange={(e) => onChange(e.target.value)}
                />
              )}
            </label>
          )
        })}
      </fieldset>

      {isFallFollowup && (
        <p className={styles.hint}>
          확정하면 연결된 낙상 경보가 낙상 맞음으로 닫힙니다. 낙상이 아니었으면 오경보로 종료하세요.
        </p>
      )}

      {blockers.length > 0 && (
        <ul className={styles.blockers} aria-label="확정 전 확인할 것">
          {blockers.map((b) => (
            <li key={b}>{b}</li>
          ))}
        </ul>
      )}
      {errorMessage && (
        <p className={styles.error} role="alert">
          {errorMessage}
        </p>
      )}

      <div className={styles.actions}>
        <button
          type="button"
          className={styles.secondary}
          disabled={busy}
          onClick={() => {
            if (armed !== 'discard') {
              setArmed('discard')
              return
            }
            setArmed(null)
            discard.mutate()
          }}
        >
          {discard.isPending
            ? '폐기 중…'
            : armed === 'discard'
              ? '한 번 더 누르면 폐기'
              : '초안 폐기'}
        </button>
        {alertId && (
          <button
            type="button"
            className={styles.secondary}
            disabled={busy}
            onClick={() => {
              if (armed !== 'falseAlarm') {
                setArmed('falseAlarm')
                return
              }
              setArmed(null)
              falseAlarm.mutate()
            }}
          >
            {falseAlarm.isPending
              ? '종료 중…'
              : armed === 'falseAlarm'
                ? '한 번 더 누르면 오경보로 종료'
                : '오경보로 종료'}
          </button>
        )}
        <button
          type="button"
          className={styles.secondary}
          disabled={!dirty || busy}
          onClick={() => save.mutate()}
        >
          {save.isPending ? '저장 중…' : '저장'}
        </button>
        <button type="submit" className={styles.primary} disabled={blockers.length > 0 || busy}>
          {confirm.isPending ? '확정 중…' : dirty ? '저장하고 확정' : '확정'}
        </button>
      </div>
    </form>
  )
}
