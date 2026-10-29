// 상단 바: 병동 이름 · 서버 연결 · 현재 시각 · 센서 상태 · 소리 · 로그인 간호사 (계획서 3절)
import { formatTimeWithSeconds } from '../../lib/time.ts'
import { usePlatform, useSoundUnlocked } from '../../platform/index.ts'
import type { ConnectionStatus, WardState } from '../../realtime/index.ts'
import { useAuth } from '../auth/session.ts'
import styles from './TopBar.module.css'

const STATUS_LABEL: Record<ConnectionStatus, string> = {
  connecting: '연결 중',
  syncing: '동기화 중',
  live: '실시간',
  reconnecting: '연결 끊김 · 재연결 중',
  stopped: '중지',
}

interface TopBarProps {
  ward: WardState | null
  status: ConnectionStatus
  now: number
  onSignOut(): void
}

export function TopBar({ ward, status, now, onSignOut }: TopBarProps) {
  const { nurse } = useAuth()
  const { sound } = usePlatform()
  const soundOn = useSoundUnlocked()
  const devices = ward ? Object.values(ward.devices) : []
  const offline = devices.filter((d) => !d.online).length

  return (
    <header className={styles.bar}>
      <h1 className={styles.ward}>{ward?.wardName ?? '병동'}</h1>
      <span className={styles.status} data-status={status}>
        {STATUS_LABEL[status]}
      </span>
      <time className={styles.clock}>{formatTimeWithSeconds(new Date(now).toISOString())}</time>
      {ward && (
        <span className={offline ? styles.warn : styles.muted}>
          센서 {devices.length - offline}/{devices.length}
        </span>
      )}
      <span className={styles.spacer} />
      {soundOn ? (
        <span className={styles.muted}>소리 켜짐</span>
      ) : (
        // 브라우저는 첫 클릭 전 소리를 막는다(계획서 2절 6번). 이 클릭으로 푼다.
        <button type="button" className={styles.start} onClick={() => void sound.unlock()}>
          근무 시작 · 소리 켜기
        </button>
      )}
      <span>{nurse?.name}</span>
      <button type="button" className={styles.link} onClick={onSignOut}>
        로그아웃
      </button>
    </header>
  )
}
