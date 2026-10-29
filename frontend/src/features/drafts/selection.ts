import type { PendingItem } from '../../api/types.ts'

/** 오른쪽 열을 덮는 패널에 무엇을 열었나. 미처리 항목을 누르면 정해진다 */
export type Selection =
  { kind: 'draft'; draftId: string } | { kind: 'binding'; dictationId: string }

/** 초안이 아직 없는 경보(도착·구술 전)는 열 것이 없어 null */
export function selectionOf(item: PendingItem): Selection | null {
  switch (item.kind) {
    case 'binding_needed':
      return { kind: 'binding', dictationId: item.dictationId }
    case 'unconfirmed_event':
      return item.draftId ? { kind: 'draft', draftId: item.draftId } : null
    case 'draft_review':
    case 'uncopied_record':
      return { kind: 'draft', draftId: item.draftId }
  }
}

export function sameSelection(a: Selection | null, b: Selection | null): boolean {
  if (!a || !b || a.kind !== b.kind) return false
  return a.kind === 'draft'
    ? a.draftId === (b as typeof a).draftId
    : a.dictationId === (b as typeof a).dictationId
}
