// 환자·미처리·알림 서랍: 화면 오른쪽 끝에 붙은 손잡이(세로 버튼)와 그 뒤 화면 밖에 숨은 목록 상자가 한 판이다.
// 버튼을 누르면 판 전체가 왼쪽으로 끌려 나오고, 닫으면 그대로 밀려 들어간다.
// 지도 위에 카드를 늘 띄우지 않아 도면이 가려지지 않는다. 한 번에 하나만 열린다.
// 목록에서 항목을 열면(환자 EMR·미처리 상세) 같은 서랍이 왼쪽으로 넓어지며 상세로 바뀐다. 누른 자리에서 결과가 열리고,
// 화면 왼쪽(경보 카드·지도)은 가리지 않는다. 상세 위 "← 목록"으로 돌아간다.
import { useState, type ReactNode } from 'react'
import styles from './WardTools.module.css'

export type ToolKey = 'patients' | 'pending' | 'alerts'

export interface ToolItem {
  key: ToolKey
  label: string
  count: number
  /** 급한 것이 있으면 숫자를 강조한다(미처리) */
  urgent?: boolean
  /** 상자 제목 옆 요약. 없으면 "n건" */
  summary?: string
  content: ReactNode
  /** 목록에서 연 상세(환자 EMR·미처리 상세). 있으면 서랍이 넓어지며 목록 대신 상세를 보인다 */
  detail?: ToolDetail | null
}

export interface ToolDetail {
  /** 상세가 바뀌면 바뀌는 값(내용을 새로 그리고 짧게 바뀌어 보인다) */
  id: string
  /** 상세 영역 이름(스크린 리더·테스트) */
  label: string
  title: ReactNode
  /** 상세 × 버튼 이름. × 는 서랍을 닫는다 */
  closeLabel: string
  /** ← 목록 */
  onBack(): void
  /** 다음 항목 → (없으면 버튼을 숨긴다) */
  onNext?: () => void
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
  // 열린 채로 다른 목록으로 바꾼 경우의 새 목록. 그 목록만 짧게 바뀌어 보인다(열 때는 내용이 판과 함께 그대로 끌려 나온다).
  // 목록이 보이기 시작하는 렌더에서 함께 정해야 한다. 나중에 붙이면 그때 애니메이션이 다시 돌아 깜빡여 보였다
  const [prevOpen, setPrevOpen] = useState<ToolKey | null>(open)
  const [swapped, setSwapped] = useState<ToolKey | null>(null)
  if (open !== prevOpen) {
    setPrevOpen(open)
    setSwapped(open && prevOpen ? open : null)
  }
  // 지금 보이는 목록의 상세. 있으면 서랍이 넓어진다(닫히는 동안에도 마지막 상태 그대로)
  const detail = items.find((item) => item.key === shown)?.detail ?? null
  return (
    // 버튼·상자 안에 초점이 있으면 Esc: 상세면 목록으로, 목록이면 닫는다
    <div
      className={styles.tools}
      data-open={open ?? undefined}
      data-wide={detail ? '' : undefined}
      onKeyDown={(e) => {
        if (e.key !== 'Escape' || !open) return
        if (detail) detail.onBack()
        else onOpen(null)
      }}
    >
      {/* 손잡이(버튼 묶음)와 상자가 한 판. 열고 닫을 때 판 전체가 오른쪽 화면 끝에서 끌려 나오고 들어간다 */}
      <div className={styles.slider}>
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
        {/* 상자 틀은 하나. 열린 채로 환자·미처리·알림을 바꾸면 틀은 그대로, 내용만 바뀐다.
          내용은 모두 그려 두고 CSS 로만 숨긴다(스크롤 위치·불러온 데이터 유지) */}
        <div className={styles.drop} data-open={open ? '' : undefined}>
          {items.map((item) => (
            <section
              key={item.key}
              id={`tool-${item.key}`}
              className={styles.pane}
              data-key={item.key}
              data-active={shown === item.key || undefined}
              data-swapped={swapped === item.key || undefined}
              data-detail={item.detail ? '' : undefined}
              aria-label={item.label}
            >
              {item.detail && (
                <section
                  key={item.detail.id}
                  className={styles.detail}
                  aria-label={item.detail.label}
                >
                  <header className={styles.head}>
                    <button
                      type="button"
                      className={styles.back}
                      aria-label={`${item.label} 목록으로`}
                      onClick={item.detail.onBack}
                    >
                      ← 목록
                    </button>
                    <h2 className={styles.detailTitle}>{item.detail.title}</h2>
                    {item.detail.onNext && (
                      <button type="button" className={styles.next} onClick={item.detail.onNext}>
                        다음 항목 →
                      </button>
                    )}
                    <button
                      type="button"
                      className={styles.close}
                      aria-label={item.detail.closeLabel}
                      onClick={() => onOpen(null)}
                    >
                      ×
                    </button>
                  </header>
                  <div className={styles.detailBody} data-scroll-box>
                    {item.detail.content}
                  </div>
                </section>
              )}
              {/* 목록은 상세가 열려 있어도 그려 둔다(돌아왔을 때 스크롤 위치 유지) */}
              <header className={styles.head}>
                <h2 className={styles.title}>{item.label}</h2>
                <span className={styles.headCount}>{item.summary ?? `${item.count}건`}</span>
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
    </div>
  )
}
