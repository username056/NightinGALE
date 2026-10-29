import { create } from 'zustand'
import type { WardState } from './reducer.ts'
import type { ConnectionStatus } from './sync.ts'

export interface WardStore {
  /** 첫 스냅샷 전에는 null. 끊겨도 마지막 상태를 남긴다 */
  ward: WardState | null
  status: ConnectionStatus
}

// 실시간 상태는 이 스토어 하나에만 둔다(계획서 4절). 쓰는 쪽은 WardSync 뿐이다.
export const useWardStore = create<WardStore>()(() => ({ ward: null, status: 'stopped' }))
