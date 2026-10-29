import { useQuery } from '@tanstack/react-query'
import { api } from '../../api/endpoints.ts'

export const draftKey = (draftId: string) => ['draft', draftId] as const

export function useDraft(draftId: string) {
  return useQuery({
    queryKey: draftKey(draftId),
    queryFn: ({ signal }) => api.draft(draftId, signal),
  })
}
