// 검토 중 초안: Focus·D·A·R 을 고쳐 저장하고, 확정자·낙상 확인 결과를 골라 확정한다.
// 저장·확정 모두 version 을 보내고, 409 면 onConflict 로 최신본을 다시 받는다.
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { ApiError } from '../../api/client.ts'
import { api } from '../../api/endpoints.ts'
import type { Draft, FallCheckResult, Nurse } from '../../api/types.ts'
import { useAuth } from '../auth/session.ts'
import styles from './DraftEditor.module.css'
import {
  DAR_KEYS,
  DAR_LABEL,
  FALL_CHECK_LABEL,
  pickDar,
  unsureKeys,
  UNSURE,
  type DarFields,
} from './format.ts'
import { draftKey } from './useDraft.ts'

interface Props {
  draft: Draft
  nurses: Nurse[]
  onConflict(): void
}

const FALL_CHECKS = Object.keys(FALL_CHECK_LABEL) as FallCheckResult[]

export function DraftEditor({ draft, nurses, onConflict }: Props) {
  const { nurse } = useAuth()
  const queryClient = useQueryClient()
  const [fields, setFields] = useState<DarFields>(() => pickDar(draft))
  const [confirmedBy, setConfirmedBy] = useState(() =>
    nurses.some((n) => n.id === nurse?.id) ? nurse!.id : '',
  )
  const [fallCheck, setFallCheck] = useState<FallCheckResult | null>(draft.fallCheckResult)
  const [reason, setReason] = useState('')

  const dirty = DAR_KEYS.some((k) => fields[k] !== draft[k])
  // 경보 처리 기록이면 낙상 확인 결과를 같이 남긴다(축소 2순위)
  const isEventRecord = draft.source.kind === 'event'

  const onError = (error: Error) => {
    if (error instanceof ApiError && error.isConflict) onConflict()
    else void queryClient.invalidateQueries({ queryKey: draftKey(draft.id) })
  }
  const onSuccess = (saved: Draft) => queryClient.setQueryData(draftKey(saved.id), saved)

  const save = useMutation({
    mutationFn: () => api.updateDraft(draft.id, { version: draft.version, ...fields }),
    onSuccess,
    onError,
  })

  const confirm = useMutation({
    mutationFn: async () => {
      let version = draft.version
      if (dirty) version = (await api.updateDraft(draft.id, { version, ...fields })).version
      return api.confirmDraft(draft.id, {
        version,
        confirmedBy,
        ...(isEventRecord && fallCheck ? { fallCheckResult: fallCheck } : {}),
        ...(isEventRecord && fallCheck === 'false_alarm'
          ? { falseAlarmReason: reason.trim() }
          : {}),
      })
    },
    onSuccess,
    onError,
  })

  const blockers = [
    ...unsureKeys(fields).map((k) => `${DAR_LABEL[k]}에 ${UNSURE}가 남아 있습니다`),
    ...(confirmedBy ? [] : ['확정자를 고르세요']),
    ...(isEventRecord && !fallCheck ? ['낙상 확인 결과를 고르세요'] : []),
    ...(isEventRecord && fallCheck === 'false_alarm' && !reason.trim()
      ? ['오경보 사유를 적으세요']
      : []),
  ]
  const busy = save.isPending || confirm.isPending
  const error = [save.error, confirm.error].find(
    (e): e is Error => !!e && !(e instanceof ApiError && e.isConflict),
  )

  return (
    <form
      className={styles.editor}
      onSubmit={(e) => {
        e.preventDefault()
        if (blockers.length === 0) confirm.mutate()
      }}
    >
      <fieldset className={styles.fields} disabled={busy}>
        <legend className={styles.legend}>간호기록 (DAR)</legend>
        {DAR_KEYS.map((k) => {
          const unsure = fields[k].includes(UNSURE)
          return (
            <label key={k} className={styles.field} data-unsure={unsure || undefined}>
              <span className={styles.label}>
                {DAR_LABEL[k]}
                {unsure && <span className={styles.unsure}>확인 필요</span>}
              </span>
              {k === 'focus' ? (
                <input
                  value={fields[k]}
                  onChange={(e) => setFields({ ...fields, [k]: e.target.value })}
                />
              ) : (
                <textarea
                  rows={2}
                  value={fields[k]}
                  onChange={(e) => setFields({ ...fields, [k]: e.target.value })}
                />
              )}
            </label>
          )
        })}
      </fieldset>

      <fieldset className={styles.confirm} disabled={busy}>
        <legend className={styles.legend}>확정</legend>
        <label className={styles.inline}>
          확정자
          <select value={confirmedBy} onChange={(e) => setConfirmedBy(e.target.value)}>
            <option value="">고르세요</option>
            {nurses.map((n) => (
              <option key={n.id} value={n.id}>
                {n.name}
              </option>
            ))}
          </select>
        </label>

        {isEventRecord && (
          <div className={styles.fallCheck} role="radiogroup" aria-label="낙상 확인 결과">
            <span>낙상 확인 결과</span>
            {FALL_CHECKS.map((value) => (
              <label key={value} className={styles.inline}>
                <input
                  type="radio"
                  name="fallCheck"
                  checked={fallCheck === value}
                  onChange={() => setFallCheck(value)}
                />
                {FALL_CHECK_LABEL[value]}
              </label>
            ))}
          </div>
        )}
        {isEventRecord && fallCheck === 'false_alarm' && (
          <label className={styles.field}>
            <span className={styles.label}>오경보 사유</span>
            <input
              value={reason}
              placeholder="예) 보호자가 침대 옆 바닥에 누움"
              onChange={(e) => setReason(e.target.value)}
            />
          </label>
        )}
      </fieldset>

      {blockers.length > 0 && (
        <ul className={styles.blockers} aria-label="확정 전 확인할 것">
          {blockers.map((b) => (
            <li key={b}>{b}</li>
          ))}
        </ul>
      )}
      {error && (
        <p className={styles.error} role="alert">
          {error.message}
        </p>
      )}

      <div className={styles.actions}>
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
