// 뼈대: 도면 SVG 는 FE-07, 환자 마커는 FE-08 에서 채운다. 지금은 남은 폭을 채우는 자리만 잡는다.
import type { WardLayout } from '../../api/types.ts'
import styles from './WardMap.module.css'

export function WardMap({ layout }: { layout: WardLayout }) {
  const [minX, minY, maxX, maxY] = layout.bounds
  return (
    <div className={styles.placeholder} aria-label="병동 지도">
      <p>병동 지도</p>
      <p className={styles.meta}>
        {layout.configVersion} · {maxX - minX} × {maxY - minY} m · 구역 {layout.zones.length}개 ·
        앵커 {layout.anchors.length}개
      </p>
    </div>
  )
}
