// 확정한 기록을 EMR 입력창에 붙여 넣도록 복사한다. 클립보드에 넣은 뒤에만 copied 를 알린다.
// http 주소나 권한 거부로 자동 복사가 안 되면 글을 선택해 두고 직접 복사하게 한다(계획서 9절).
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { api } from '../../api/endpoints.ts'
import type { Draft } from '../../api/types.ts'
import { usePlatform, type CopyResult } from '../../platform/index.ts'
import styles from './CopyRecord.module.css'
import { toEmrText } from './format.ts'
import { draftKey } from './useDraft.ts'

const MANUAL_REASON: Record<Exclude<CopyResult, 'copied'>, string> = {
  unavailable: '이 주소(HTTPS 아님)에서는 자동 복사를 쓸 수 없습니다.',
  failed: '브라우저가 클립보드 접근을 막았습니다.',
}

export function CopyRecord({ draft }: { draft: Draft }) {
  const { clipboard } = usePlatform()
  const queryClient = useQueryClient()
  const [manual, setManual] = useState<Exclude<CopyResult, 'copied'> | null>(null)
  const [justCopied, setJustCopied] = useState(false)
  const text = toEmrText(draft)

  const markCopied = useMutation({
    mutationFn: () => api.markCopied(draft.id),
    onSuccess: (saved) => queryClient.setQueryData(draftKey(saved.id), saved),
  })

  const done = () => {
    setManual(null)
    setJustCopied(true)
    // 다시 복사할 때는 서버에 또 알리지 않는다
    if (draft.status === 'confirmed') markCopied.mutate()
  }

  const copy = async () => {
    setJustCopied(false)
    const result = await clipboard.copy(text)
    if (result === 'copied') done()
    else setManual(result)
  }

  return (
    <div className={styles.copy}>
      <div className={styles.row}>
        <button
          type="button"
          className={styles.primary}
          disabled={markCopied.isPending}
          onClick={() => void copy()}
        >
          {draft.status === 'copied' ? '다시 복사' : '복사'}
        </button>
        {justCopied && !markCopied.isPending && !markCopied.isError && (
          <span role="status" className={styles.ok}>
            복사했습니다. EMR 간호기록 입력창에 붙여 넣으세요.
          </span>
        )}
      </div>
      {markCopied.isError && (
        <p role="alert" className={styles.error}>
          복사는 됐지만 서버에 알리지 못했습니다: {markCopied.error.message}
        </p>
      )}
      {manual && <ManualCopy text={text} reason={MANUAL_REASON[manual]} onDone={done} />}
    </div>
  )
}

function ManualCopy({ text, reason, onDone }: { text: string; reason: string; onDone(): void }) {
  const ref = useRef<HTMLTextAreaElement>(null)
  useEffect(() => {
    ref.current?.focus()
    ref.current?.select()
  }, [])

  return (
    <div className={styles.manual}>
      <p className={styles.reason}>{reason} 아래 글이 선택되어 있으니 Ctrl+C 로 복사하세요.</p>
      <textarea
        ref={ref}
        className={styles.text}
        aria-label="복사할 기록"
        readOnly
        rows={5}
        value={text}
        onFocus={(e) => e.currentTarget.select()}
      />
      <button type="button" className={styles.secondary} onClick={onDone}>
        직접 복사했습니다
      </button>
    </div>
  )
}
