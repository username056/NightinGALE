// 경보 종류별 모양. 색을 구분하기 어려워도 종류가 보이게 지도 마커와 배너·카드·미처리 아이콘에 같이 쓴다.
// 낙상(의심 포함)은 삼각형, 이탈 접근은 사각형, 패턴 변화는 육각형. 보통 환자 마커는 원이다.
import type { SafetyEventKind } from '../../api/types.ts'
import styles from './AlertShape.module.css'

function points(list: [number, number][]): string {
  return `M${list.map(([x, y]) => `${x.toFixed(3)},${y.toFixed(3)}`).join('L')}Z`
}

function polygon(sides: number, radius: number, startDeg: number): string {
  return points(
    Array.from({ length: sides }, (_, i) => {
      const a = ((startDeg + (360 / sides) * i) * Math.PI) / 180
      return [radius * Math.cos(a), radius * Math.sin(a)]
    }),
  )
}

/** 반지름 r 인 원과 눈으로 비슷한 크기가 되게 맞춘 경로 */
function shapePath(kind: SafetyEventKind, r: number): string {
  switch (kind) {
    case 'fall':
    case 'fall_suspected':
      return polygon(3, r * 1.3, -90)
    case 'exit_approach':
      return polygon(4, r * 1.2, 45)
    case 'pattern_change':
      return polygon(6, r * 1.08, 0)
  }
}

/** SVG 안에 그리는 모양. 지도 마커용 */
export function AlertShape({
  kind,
  r,
  className,
}: {
  kind: SafetyEventKind
  r: number
  className?: string
}) {
  return <path className={className} d={shapePath(kind, r)} />
}

/** 글자 옆에 붙이는 아이콘. 글자색(currentColor)으로 칠한다 */
export function AlertIcon({ kind }: { kind: SafetyEventKind }) {
  return (
    <svg className={styles.icon} viewBox="-1 -1 2 2" aria-hidden>
      <AlertShape kind={kind} r={0.72} />
    </svg>
  )
}
