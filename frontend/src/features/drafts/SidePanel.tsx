import type { ReactNode } from 'react'
import styles from './SidePanel.module.css'

/** 오른쪽 열을 덮는 패널의 틀. Esc·닫기 버튼으로 닫는다 */
export function SidePanel({
  title,
  onClose,
  children,
}: {
  title: string
  onClose(): void
  children: ReactNode
}) {
  return (
    <section
      className={styles.panel}
      aria-label={title}
      onKeyDown={(e) => {
        if (e.key === 'Escape') onClose()
      }}
    >
      <header className={styles.header}>
        <h2 className={styles.title}>{title}</h2>
        <button type="button" className={styles.close} aria-label="닫기" onClick={onClose}>
          ✕
        </button>
      </header>
      <div className={styles.body}>{children}</div>
    </section>
  )
}
