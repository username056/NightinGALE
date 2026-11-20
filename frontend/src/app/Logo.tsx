// NightinGALE 로고: 기호(십자 테두리 + 심전도 선) + 글씨.
// 그림은 간호사 앱 로고 벡터(android/staff-app/.../drawable 의 ic_logo_symbol_* · logo_wordmark)를 그대로 SVG 로 옮긴 것이다.
// 글씨는 CSS mask 로 그려 화면 글자색(주간 남색 · 야간 밝은색)을 따른다.
// draw 를 켜면 앱 시작 화면처럼 심전도 선이 왼쪽부터 한 번 차오른다(움직임 줄이기 설정이면 바로 다 보인다).
import cross from '../assets/logo/symbol-cross.svg'
import line from '../assets/logo/symbol-line.svg'
import track from '../assets/logo/symbol-track.svg'
import wordmark from '../assets/logo/wordmark.svg'
import type { CSSProperties } from 'react'
import styles from './Logo.module.css'

export function Logo({ draw = false, className }: { draw?: boolean; className?: string }) {
  return (
    <span
      className={`${styles.logo} ${className ?? ''}`}
      role="img"
      aria-label="NightinGALE"
      data-draw={draw || undefined}
    >
      <span className={styles.symbol} aria-hidden>
        <img src={track} alt="" className={styles.track} />
        <img src={line} alt="" className={styles.line} />
        <img src={cross} alt="" />
      </span>
      <span
        className={styles.wordmark}
        aria-hidden
        style={{ '--wordmark': `url("${wordmark}")` } as CSSProperties}
      />
    </span>
  )
}
