// 모든 화면을 무대 하나에 그린다. 기준 1296×864(시연 화면)를 창에 맞춰 늘이고 줄이고, 창 비율이 다르면 무대를 넓혀
// 빈 띠 없이 화면을 꽉 채운다(디자인 v2). 시연 화면에서는 배율이 정확히 1이라 글자·선이 흐려지지 않는다.
import type { CSSProperties, ReactNode } from 'react'
import { useStageSize } from '../platform/stage.ts'
import styles from './Stage.module.css'
import { STAGE_HEIGHT, STAGE_WIDTH, StageSizeContext } from './stageSize.ts'

export function Stage({ children }: { children: ReactNode }) {
  const size = useStageSize(STAGE_WIDTH, STAGE_HEIGHT)
  return (
    <div className={styles.viewport}>
      <div
        className={styles.stage}
        style={
          {
            '--stage-scale': size.scale,
            width: size.width,
            height: size.height,
          } as CSSProperties
        }
      >
        <StageSizeContext value={size}>{children}</StageSizeContext>
      </div>
    </div>
  )
}
