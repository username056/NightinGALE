// 확인 필요: 구술만으로 환자를 정하지 못했을 때 후보 중에서 고른다.
// 고르면 resolve 를 보내고, 서버가 만든 초안이 미처리에 나타날 때까지 기다렸다가 연다.
import { useMutation } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { api } from '../../api/endpoints.ts'
import type { Nurse, PendingItem } from '../../api/types.ts'
import { formatAgo } from '../../lib/time.ts'
import styles from './BindingPanel.module.css'
import { nurseName } from './format.ts'

type BindingItem = Extract<PendingItem, { kind: 'binding_needed' }>

interface Waiting {
  emrPatientId: string
  name: string
  text: string
  /** 고르기 전부터 있던 초안. 이것과 다른 초안이 오면 새로 만든 것이다 */
  known: Set<string>
}

interface Props {
  /** 미처리에서 찾은 항목. 다른 곳에서 먼저 처리했으면 없다 */
  item: BindingItem | undefined
  pendingItems: PendingItem[]
  /** 서버는 구술한 간호사를 사번으로 싣는다. 이름은 병동 간호사 명단에서 찾는다 */
  nurses: Nurse[]
  now: number
  onDraftReady(draftId: string): void
}

export function BindingPanel({ item, pendingItems, nurses, now, onDraftReady }: Props) {
  const [chosen, setChosen] = useState<string | null>(null)
  const [waiting, setWaiting] = useState<Waiting | null>(null)
  const resolve = useMutation({
    mutationFn: (v: { dictationId: string; emrPatientId: string }) =>
      api.resolveDictation(v.dictationId, v.emrPatientId),
  })

  useEffect(() => {
    if (!waiting) return
    const ready = pendingItems.find(
      (i) =>
        i.kind === 'draft_review' &&
        i.emrPatientId === waiting.emrPatientId &&
        !waiting.known.has(i.draftId),
    )
    if (ready && ready.kind === 'draft_review') onDraftReady(ready.draftId)
  }, [waiting, pendingItems, onDraftReady])

  if (waiting) {
    return (
      <div className={styles.waiting} role="status">
        <p className={styles.quote}>"{waiting.text}"</p>
        <p>
          <strong>{waiting.name}</strong> 님으로 정했습니다. 초안을 만드는 중…
        </p>
        <p className={styles.hint}>초안이 오면 바로 열립니다. 닫아도 미처리 목록에 나타납니다.</p>
      </div>
    )
  }

  if (!item) return <p className={styles.hint}>이미 처리된 항목입니다.</p>

  const submit = () => {
    const candidate = item.candidates.find((c) => c.emrPatientId === chosen)
    if (!candidate) return
    const known = new Set(
      pendingItems.flatMap((i) => ('draftId' in i && i.draftId ? [i.draftId] : [])),
    )
    resolve.mutate(
      { dictationId: item.dictationId, emrPatientId: candidate.emrPatientId },
      {
        onSuccess: () =>
          setWaiting({
            emrPatientId: candidate.emrPatientId,
            name: candidate.name ?? candidate.emrPatientId,
            text: item.text,
            known,
          }),
      },
    )
  }

  return (
    <div className={styles.binding}>
      <p className={styles.quote}>"{item.text}"</p>
      <p className={styles.hint}>
        {nurseName(nurses, item.nurseName)} · {formatAgo(item.createdAt, now)} · 구술만으로 환자를
        정하지 못했습니다
      </p>

      <fieldset className={styles.candidates} disabled={resolve.isPending}>
        <legend>어느 환자 기록인가요?</legend>
        {item.candidates.map((c) => (
          <label key={c.emrPatientId} className={styles.candidate}>
            <input
              type="radio"
              name="candidate"
              value={c.emrPatientId}
              checked={chosen === c.emrPatientId}
              onChange={() => setChosen(c.emrPatientId)}
            />
            {/* EMR 장애·연결 없는 태그면 이름·병실·침상이 비어 온다 */}
            <strong>{c.name ?? c.emrPatientId}</strong>
            <span>{[c.roomLabel, c.bedLabel].filter(Boolean).join(' ')}</span>
          </label>
        ))}
      </fieldset>

      {resolve.isError && (
        <p className={styles.error} role="alert">
          {resolve.error.message}
        </p>
      )}

      <button
        type="button"
        className={styles.submit}
        disabled={!chosen || resolve.isPending}
        onClick={submit}
      >
        {resolve.isPending ? '보내는 중…' : '이 환자로 정하기'}
      </button>
    </div>
  )
}
