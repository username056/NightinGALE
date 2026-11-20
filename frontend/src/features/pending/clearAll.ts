// 시연 정리: 병동의 미처리를 서버에서 한 번에 정리한다(상단 바 간호사 이름을 두 번 눌러 실행).
// 되돌릴 수 없다. 종류별로 화면에서 한 건씩 할 때와 같은 API 를 부른다.
//  - 확인 전 경보: 현장 확인으로 닫는다. 낙상·낙상 의심은 오경보(NOT_FALL), 그 밖(이탈 접근 등)은 확인함(CHECKED)
//  - 검토 대기 초안: 폐기
//  - 복사 필요(전송 실패): 복사 완료로 표시
//  - 환자 미정 구술: 서버에 폐기 API 가 없어 남긴다(환자를 골라야 초안이 된다)
import { api } from '../../api/endpoints.ts'
import type { PendingItem } from '../../api/types.ts'

export interface ClearResult {
  done: number
  failed: number
  /** 정리할 수 없어 남긴 것(환자 미정 구술) */
  skipped: number
}

async function clearOne(item: PendingItem): Promise<'done' | 'skipped'> {
  switch (item.kind) {
    case 'unconfirmed_event': {
      const fall = item.eventKind === 'fall' || item.eventKind === 'fall_suspected'
      await api.confirmAlert(item.eventId, fall ? 'NOT_FALL' : 'CHECKED')
      return 'done'
    }
    case 'draft_review': {
      const draft = await api.draft(item.draftId)
      await api.discardDraft(item.draftId, draft.version)
      return 'done'
    }
    case 'uncopied_record':
      await api.markCopied(item.draftId)
      return 'done'
    case 'binding_needed':
      return 'skipped'
  }
}

export async function clearAllPending(wardId: string): Promise<ClearResult> {
  const { items } = await api.pending(wardId)
  const result: ClearResult = { done: 0, failed: 0, skipped: 0 }
  for (const item of items) {
    try {
      result[await clearOne(item)]++
    } catch {
      result.failed++
    }
  }
  return result
}
