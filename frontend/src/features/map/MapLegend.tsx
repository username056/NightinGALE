// 위치 상태 범례. 지도 왼쪽 아래에 겹쳐 둔다
import type { SafetyEventKind } from '../../api/types.ts'
import { AlertShape } from '../alerts/AlertShape.tsx'
import markerStyles from './PatientMarkers.module.css'
import styles from './MapLegend.module.css'

const ITEMS = [
  { state: 'valid', label: '측정' },
  { state: 'degraded', label: '부정확' },
  { state: 'stale', label: '오래됨(n초 전)' },
] as const

// 경보는 종류마다 모양이 다르다(색을 못 구분해도 보이게)
const ALERTS: { kind: SafetyEventKind; label: string }[] = [
  { kind: 'fall', label: '낙상' },
  { kind: 'exit_approach', label: '이탈 접근' },
  { kind: 'pattern_change', label: '패턴 변화' },
]

export function MapLegend() {
  return (
    <ul className={styles.legend} aria-label="위치 표시 범례">
      {ITEMS.map((item) => (
        <li key={item.state}>
          <svg viewBox="-0.35 -0.35 0.7 0.7" className={styles.swatch} aria-hidden>
            <g className={markerStyles.marker} data-state={item.state}>
              <circle className={markerStyles.dot} r={0.26} />
            </g>
          </svg>
          {item.label}
        </li>
      ))}
      {ALERTS.map((item) => (
        <li key={item.kind}>
          <svg viewBox="-0.4 -0.4 0.8 0.8" className={styles.swatch} aria-hidden>
            <g className={markerStyles.marker} data-state="valid" data-alert={item.kind}>
              <AlertShape className={markerStyles.dot} kind={item.kind} r={0.26} />
            </g>
          </svg>
          {item.label}
        </li>
      ))}
      <li>
        <span className={styles.lost}>이름 · 위치 미상</span>
      </li>
      <li>
        <span className={styles.replay}>재생</span> 시뮬레이터 데이터
      </li>
    </ul>
  )
}
