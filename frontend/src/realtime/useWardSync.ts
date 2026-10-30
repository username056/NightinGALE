import { useEffect } from 'react'
import { authToken, socketProtocols } from '../api/auth.ts'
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
      protocols: socketProtocols,
      onTokenExpired: authToken.expired,
      // 핸드셰이크 거부(401)는 브라우저에서 그냥 끊김으로 보인다. 토큰이 틀렸으면 /me 가 401 을 받아 로그아웃된다
      onConnectFailed: () => {
        if (authToken.get()) api.me().catch(() => {})
      },
    })
    sync.start()
    return () => sync.stop()
  }, [wardId, socketFactory])
}
