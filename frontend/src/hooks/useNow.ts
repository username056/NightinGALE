import { useEffect, useState } from 'react'

/** 현재 시각(ms). 상단 시계와 "n초 전" 표시를 주기적으로 다시 그린다 */
export function useNow(intervalMs = 1000): number {
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    const id = setInterval(() => setNow(Date.now()), intervalMs)
    return () => clearInterval(id)
  }, [intervalMs])
  return now
}
