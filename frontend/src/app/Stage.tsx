// 모든 화면을 1280×720 무대 하나에 그린다. 창이 크거나 작으면 무대째 비율을 지켜 늘이고 줄여
// 어느 모니터·프로젝터에서도 같은 배치로 보인다(디자인 v2).
import type { CSSProperties, ReactNode } from 'react'
import { useStageScale } from '../platform/stage.ts'
import styles from './Stage.module.css'

export const STAGE_WIDTH = 1280
export const STAGE_HEIGHT = 720

export function Stage({ children }: { children: ReactNode }) {
  const scale = useStageScale(STAGE_WIDTH, STAGE_HEIGHT)
  return (
    <div className={styles.viewport}>
      <div
        className={styles.stage}
        style={
          {
            '--stage-scale': scale,
            width: STAGE_WIDTH,
            height: STAGE_HEIGHT,
          } as CSSProperties
        }
      >
        {children}
      </div>
    </div>
  )
}
