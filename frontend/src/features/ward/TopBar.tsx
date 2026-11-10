// 상단 바: 병동 이름 · 서버 연결 · 현재 시각 · 센서 상태 · 화면(낮·야간, 멀리 보기) · 소리 · 로그인 간호사 (계획서 3절)
import { formatTimeWithSeconds } from '../../lib/time.ts'
import {
  MODE_SETTINGS,
  resolveMode,
  useDisplay,
  type Mode,
  type ModeSetting,
} from '../../platform/display.ts'
import { usePlatform, useSoundUnlocked } from '../../platform/index.ts'
import type { ConnectionStatus, WardState } from '../../realtime/index.ts'
import { useAuth } from '../auth/session.ts'
import { inUseDevices } from '../devices/inUse.ts'
import { SensorStatus } from '../devices/SensorStatus.tsx'
import styles from './TopBar.module.css'

const STATUS_LABEL: Record<ConnectionStatus, string> = {
  connecting: '연결 중',
  syncing: '동기화 중',
  live: '실시간',
  reconnecting: '연결 끊김 · 재연결 중',
  stopped: '중지',
}

const MODE_LABEL: Record<Mode, string> = { day: '주간', night: '야간' }

function modeText(mode: ModeSetting, now: number): string {
  return mode === 'auto' ? `자동(${MODE_LABEL[resolveMode(mode, now)]})` : MODE_LABEL[mode]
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
  const mode = useDisplay((d) => d.mode)
  const setMode = useDisplay((d) => d.setMode)
  const far = useDisplay((d) => d.density === 'far')
  const setDensity = useDisplay((d) => d.setDensity)
  // 누를 때마다 자동 → 주간 → 야간
  const nextMode = MODE_SETTINGS[(MODE_SETTINGS.indexOf(mode) + 1) % MODE_SETTINGS.length]

  return (
    <header className={styles.bar}>
      <h1 className={styles.ward}>{ward?.wardName ?? '병동'}</h1>
      <span className={styles.status} data-status={status}>
        {STATUS_LABEL[status]}
      </span>
      <time className={styles.clock}>{formatTimeWithSeconds(new Date(now).toISOString())}</time>
      {ward && (
        <SensorStatus
          devices={inUseDevices(Object.values(ward.devices), ward.patients)}
          now={now}
        />
      )}
      <span className={styles.spacer} />
      <button
        type="button"
        className={styles.toggle}
        title="누를 때마다 자동(서울 22~07시 야간) → 주간 → 야간"
        onClick={() => setMode(nextMode)}
      >
        화면 {modeText(mode, now)}
      </button>
      <button
        type="button"
        className={styles.toggle}
        aria-pressed={far}
        title="떨어져서 볼 때 이름·경보·경과 시간을 크게"
        onClick={() => setDensity(far ? 'normal' : 'far')}
      >
        멀리 보기
      </button>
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
