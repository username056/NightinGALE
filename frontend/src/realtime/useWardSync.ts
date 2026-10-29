import { useEffect } from 'react'
import { api } from '../api/endpoints.ts'
import { useSocketFactory } from './context.ts'
import { wardSocketUrl } from './socket.ts'
import { useWardStore } from './store.ts'
import { WardSync } from './sync.ts'

/** 병동 화면이 떠 있는 동안 실시간 동기화를 돌린다 */
export function useWardSync(wardId: string) {
  const socketFactory = useSocketFactory()

  useEffect(() => {
    useWardStore.setState({ ward: null, status: 'connecting' })
    const sync = new WardSync({
      wardId,
      url: wardSocketUrl(wardId),
      socketFactory,
      fetchSnapshot: api.snapshot,
      onState: (ward) => useWardStore.setState({ ward }),
      onStatus: (status) => useWardStore.setState({ status }),
    })
    sync.start()
    return () => sync.stop()
  }, [wardId, socketFactory])
}
