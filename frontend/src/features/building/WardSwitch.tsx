// 병동 이동: 상단 바의 병동 이름과 아래 꺾쇠(2병동 ▾)를 한 버튼으로 묶었다. 누르면 건물의 병동(2병동 = 내 병동,
// 3·4병동 = 시연)이 아래로 펼쳐지고, 골라 바로 옮긴다. 메뉴 밖을 누르거나 Esc 로 닫는다.
// 병동 이름은 제목(h1)으로 남기고 그 안에 버튼을 둔다(제목 이름 = 병동 이름)
import { useState, type ReactNode } from 'react'
import { useNavigate } from 'react-router'
import { useAuth } from '../auth/session.ts'
import { FLOORS, floorLabel, type Floor } from './building.ts'
import styles from './WardSwitch.module.css'

const WARDS = FLOORS.filter((f) => f.kind === 'ward' && (f.home || f.demo))

export function WardSwitch({
  current,
  name,
  titleClassName,
}: {
  current: number
  name: ReactNode
  /** 병동 이름 제목(h1)의 모양(상단 바 스타일) */
  titleClassName?: string
}) {
  const { session } = useAuth()
  const navigate = useNavigate()
  const [open, setOpen] = useState(false)

  const go = (floor: Floor) => {
    setOpen(false)
    if (floor.level === current) return
    if (floor.demo) navigate(`/demo-wards/${encodeURIComponent(floor.demo)}`)
    else if (session) navigate(`/wards/${encodeURIComponent(session.wardId)}`)
  }

  return (
    <div
      className={styles.wrap}
      onBlur={(e) => {
        if (!e.currentTarget.contains(e.relatedTarget as Node | null)) setOpen(false)
      }}
      onKeyDown={(e) => {
        if (e.key === 'Escape') setOpen(false)
      }}
    >
      <h1 className={titleClassName}>
        <button
          type="button"
          className={styles.toggle}
          aria-haspopup="menu"
          aria-expanded={open}
          title="다른 병동 보기"
          onClick={() => setOpen((v) => !v)}
        >
          {name}
          <span className={styles.chevron} aria-hidden />
        </button>
      </h1>
      {open && (
        <ul className={styles.menu} role="menu" aria-label="병동 이동">
          {WARDS.map((f) => (
            <li key={f.level} role="none">
              <button
                type="button"
                role="menuitem"
                className={styles.item}
                aria-current={f.level === current || undefined}
                onClick={() => go(f)}
              >
                <span className={styles.level}>{floorLabel(f)}</span>
                <span className={styles.name}>{f.name}</span>
                {f.level === current && <span className={styles.here}>지금</span>}
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
