// 무대 기준 크기와, 지금 무대가 실제로 몇 px 로 펼쳐졌는지 알려 주는 컨텍스트.
// 기준은 시연 화면(1296×864, 3:2)이다. 창 비율이 다르면 무대가 기준보다 넓어지거나 높아진다(platform/stage.ts).
import { createContext, useContext } from 'react'
import type { StageSize } from '../platform/stage.ts'

export const STAGE_WIDTH = 1296
export const STAGE_HEIGHT = 864

export const StageSizeContext = createContext<StageSize>({
  scale: 1,
  width: STAGE_WIDTH,
  height: STAGE_HEIGHT,
})

/** 지금 무대 크기(무대 px). 무대 밖(테스트)에서는 기준 크기 */
export function useStage(): StageSize {
  return useContext(StageSizeContext)
}
