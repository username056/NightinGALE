// 숫자 몇 개를 목표값까지 프레임마다 부드럽게 옮긴다(지도 평면·입체 전환, 디자인 v2).
// requestAnimationFrame 은 브라우저 기능이라 platform 에 둔다. 없거나 움직임 줄이기 설정이면 다음 틱에 바로 목표값이 된다.
import { useEffect, useRef, useState } from 'react'

const easeInOut = (t: number) => (t < 0.5 ? 4 * t * t * t : 1 - (-2 * t + 2) ** 3 / 2)

function reducedMotion() {
  return typeof window.matchMedia === 'function'
    ? window.matchMedia('(prefers-reduced-motion: reduce)').matches
    : false
}

export function useTween(target: readonly number[], durationMs: number): number[] {
  const [value, setValue] = useState<number[]>(() => [...target])
  // 지금 화면에 보이는 값. 전환 도중에 목표가 바뀌면 여기서부터 이어서 간다(프레임 콜백에서만 바꾼다)
  const shown = useRef<number[]>([...target])
  const key = target.join(',')

  useEffect(() => {
    const goal = key.split(',').map(Number)
    const start = shown.current
    const show = (v: number[]) => {
      shown.current = v
      setValue(v)
    }
    if (typeof window.requestAnimationFrame !== 'function' || reducedMotion()) {
      const timer = window.setTimeout(() => show(goal), 0)
      return () => window.clearTimeout(timer)
    }
    const begin = performance.now()
    let frame = 0
    const step = (now: number) => {
      const t = Math.min(1, (now - begin) / durationMs)
      const k = easeInOut(t)
      show(goal.map((g, i) => start[i] + (g - start[i]) * k))
      if (t < 1) frame = window.requestAnimationFrame(step)
    }
    frame = window.requestAnimationFrame(step)
    return () => window.cancelAnimationFrame(frame)
  }, [key, durationMs])

  return value
}
