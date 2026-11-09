// 앵커 신호 상태. 오른쪽 열 맨 아래(미처리 아래) 패널에 넣는다(layout.signalAnchors 가 있을 때만).
// uwb.range 로 받은 앵커별 측거를 지금 시각 기준으로 양호·약함·끊김으로 보인다. 모양은 미처리 목록과 같다.
import { useState } from 'react'
import type { AnchorSignal } from '../../realtime/reducer.ts'
import { mergeSignals, summarizeSignal, type SignalLevel } from './anchorSignal.ts'
import styles from './AnchorSignals.module.css'

const LEVEL_LABEL: Record<SignalLevel, string> = {
  good: '양호',
  weak: '약함',
  lost: '끊김',
  none: '수신 없음',
}

interface Props {
  anchors: { id: string; aliases: string[] }[]
  signals: Record<string, AnchorSignal>
  now: number
}

export function AnchorSignals({ anchors, signals, now }: Props) {
  // 앵커별로 마지막 수신 시각(서버)이 바뀐 걸 화면 시계로 언제 봤는지. 서버·화면 시계 차이를 피한다.
  // props 가 바뀐 렌더에서 바로 맞춘다(렌더 중 상태 조정)
  const [seen, setSeen] = useState<Record<string, { lastAt: number; at: number }>>({})
  const merged = anchors.map((a) => mergeSignals(signals, [a.id, ...a.aliases]))
  const changed = anchors.flatMap((a, i) => {
    const m = merged[i]
    return m && seen[a.id]?.lastAt !== m.lastAt
      ? [[a.id, { lastAt: m.lastAt, at: now }] as const]
      : []
  })
  const current = changed.length ? { ...seen, ...Object.fromEntries(changed) } : seen
  if (changed.length) setSeen(current)

  return (
    <ul className={styles.list}>
      {anchors.map((a, i) => {
        const s = summarizeSignal(merged[i], now, current[a.id]?.at)
        const meta =
          s.level === 'none'
            ? '아직 받은 거리가 없음'
            : [
                `${s.hz.toFixed(1)} Hz`,
                s.okRatio === null ? null : `성공 ${Math.round(s.okRatio * 100)}%`,
                s.distanceM === null ? null : `${s.distanceM.toFixed(2)} m`,
                s.ageMs === null || s.ageMs < 1000 ? '방금' : `${Math.floor(s.ageMs / 1000)}초 전`,
              ]
                .filter(Boolean)
                .join(' · ')
        return (
          <li key={a.id} className={styles.item} data-level={s.level}>
            <span className={styles.badge}>{LEVEL_LABEL[s.level]}</span>
            <span className={styles.title}>{a.id}</span>
            <span className={styles.meta}>{meta}</span>
          </li>
        )
      })}
    </ul>
  )
}
