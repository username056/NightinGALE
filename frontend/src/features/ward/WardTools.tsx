// 환자·미처리·알림 버튼: 화면 오른쪽 가장자리에 세로로 놓인 작은 버튼. 누르면 버튼 묶음이 왼쪽으로 비켜나고
// 목록 상자가 화면 오른쪽 끝에서 밀려 들어온다.
// 지도 위에 카드를 늘 띄우지 않아 도면이 가려지지 않는다. 한 번에 하나만 열린다.
import { useState, type ReactNode } from 'react'
import styles from './WardTools.module.css'

export type ToolKey = 'patients' | 'pending' | 'alerts'

export interface ToolItem {
  key: ToolKey
  label: string
  count: number
  /** 급한 것이 있으면 숫자를 강조한다(미처리) */
  urgent?: boolean
  content: ReactNode
}

const ICONS: Record<ToolKey, ReactNode> = {
  // 클립보드(할 일)
  pending: (
    <svg
      viewBox="0 0 24 24"
      width="18"
      height="18"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
    >
      <rect x="5" y="4" width="14" height="17" rx="2.5" />
      <path d="M9 4.5h6M9 10h6M9 14h6M9 18h3" strokeLinecap="round" />
    </svg>
  ),
  // 종(알림)
  alerts: (
    <svg
      viewBox="0 0 24 24"
      width="18"
      height="18"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
    >
      <path d="M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 2h-15z" strokeLinejoin="round" />
      <path d="M10 20.5a2 2 0 0 0 4 0" strokeLinecap="round" />
    </svg>
  ),
  // 사람 둘
  patients: (
    <svg
      viewBox="0 0 24 24"
      width="18"
      height="18"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
    >
      <circle cx="9" cy="8" r="3.2" />
      <path d="M3.5 19c.6-3.2 2.8-5 5.5-5s4.9 1.8 5.5 5" strokeLinecap="round" />
      <circle cx="16.5" cy="9" r="2.6" />
      <path d="M15.5 14.2c2.4.1 4.3 1.7 4.9 4.6" strokeLinecap="round" />
    </svg>
  ),
}

export function WardTools({
  items,
  open,
  onOpen,
}: {
  items: ToolItem[]
  open: ToolKey | null
  onOpen(key: ToolKey | null): void
}) {
  // 닫히는 동안에도 마지막 내용을 보이게(빠지는 애니메이션 중 빈 상자가 되지 않게)
  const [last, setLast] = useState<ToolKey | null>(open)
  if (open && open !== last) setLast(open)
  const shown = open ?? last
  return (
    // 버튼·상자 안에 초점이 있으면 Esc 로 닫는다
    <div
      className={styles.tools}
      data-open={open ?? undefined}
      onKeyDown={(e) => {
        if (e.key === 'Escape' && open) onOpen(null)
      }}
    >
      <div className={styles.group} role="group" aria-label="병동 목록">
        {items.map((item) => (
          <button
            key={item.key}
            type="button"
            className={styles.button}
            aria-expanded={open === item.key}
            aria-controls={`tool-${item.key}`}
            onClick={() => onOpen(open === item.key ? null : item.key)}
          >
            <span className={styles.icon} aria-hidden>
              {ICONS[item.key]}
            </span>
            <span className={styles.label}>{item.label}</span>
            <span className={styles.count} data-urgent={item.urgent || undefined}>
              {item.count}
            </span>
          </button>
        ))}
      </div>
      {/* 상자 틀은 하나. 열고 닫을 때만 오른쪽에서 들어오고 나간다. 열린 채로 환자·미처리·알림을 바꾸면 틀은 그대로, 내용만 바뀐다.
          내용은 모두 그려 두고 CSS 로만 숨긴다(스크롤 위치·불러온 데이터 유지) */}
      <div className={styles.drop} data-open={open ? '' : undefined}>
        {items.map((item) => (
          <section
            key={item.key}
            id={`tool-${item.key}`}
            className={styles.pane}
            data-key={item.key}
            data-active={shown === item.key || undefined}
            aria-label={item.label}
          >
            <header className={styles.head}>
              <h2 className={styles.title}>{item.label}</h2>
              <span className={styles.headCount}>{item.count}건</span>
              <button
                type="button"
                className={styles.close}
                aria-label={`${item.label} 닫기`}
                onClick={() => onOpen(null)}
              >
                ×
              </button>
            </header>
            <div className={styles.body} data-scroll-box>
              {item.content}
            </div>
          </section>
        ))}
      </div>
    </div>
  )
}
