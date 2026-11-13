// 모든 화면을 무대 하나에 그린다. 기준 1280×720 을 창에 맞춰 늘이고 줄이고, 창 비율이 다르면 무대를 넓혀
// 빈 띠 없이 화면을 꽉 채운다(디자인 v2).
import type { CSSProperties, ReactNode } from 'react'
import { useStageSize } from '../platform/stage.ts'
import styles from './Stage.module.css'

export const STAGE_WIDTH = 1280
export const STAGE_HEIGHT = 720

export function Stage({ children }: { children: ReactNode }) {
  const { scale, width, height } = useStageSize(STAGE_WIDTH, STAGE_HEIGHT)
  return (
    <div className={styles.viewport}>
      <div
        className={styles.stage}
        style={
          {
            '--stage-scale': scale,
            width,
            height,
          } as CSSProperties
        }
      >
        {children}
      </div>
    </div>
  )
}
