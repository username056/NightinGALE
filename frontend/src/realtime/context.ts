import { createContext, useContext } from 'react'
import { browserSocketFactory, type SocketFactory } from './socket.ts'

/** 목 모드에서는 main.tsx 가 가짜 WebSocket 팩토리로 바꿔 넣는다 */
export const SocketFactoryContext = createContext<SocketFactory>(browserSocketFactory)

export function useSocketFactory(): SocketFactory {
  return useContext(SocketFactoryContext)
}
