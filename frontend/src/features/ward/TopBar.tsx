// 상단 바: 병동 이름 · 서버 연결 · 현재 시각 · 센서 상태 · 화면(낮·야간) · 소리 · 로그인 간호사 (계획서 3절)
import { formatTimeWithSeconds } from '../../lib/time.ts'
import { resolveMode, useDisplay, type Mode, type ModeSetting } from '../../platform/display.ts'
import { usePlatform, useSoundUnlocked } from '../../platform/index.ts'
import type { ConnectionStatus, WardState } from '../../realtime/index.ts'
import { useAuth } from '../auth/session.ts'
import { inUseDevices } from '../devices/inUse.ts'
import { AnchorSignals } from '../devices/AnchorSignals.tsx'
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

/** 화면 모드 토글 순서. 가운데 자동은 병동 시각(서울 22~07시 야간)을 따른다 */
const MODE_OPTIONS: { value: ModeSetting; label: string; icon: string }[] = [
  { value: 'day', label: '주간', icon: '☀' },
  { value: 'auto', label: '자동', icon: '◐' },
  { value: 'night', label: '야간', icon: '☾' },
]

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
  const resolved = resolveMode(mode, now)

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
          extra={
            ward.layout.signalAnchors
              ? {
                  title: '앵커 신호',
                  content: (
                    <AnchorSignals
                      anchors={ward.layout.signalAnchors}
                      signals={ward.anchorSignals}
                      now={now}
                    />
                  ),
                }
              : undefined
          }
        />
      )}
      <span className={styles.spacer} />
      {/* 주간 · 자동 · 야간. 고른 칸으로 바탕이 미끄러진다 */}
      <div
        className={styles.modes}
        role="radiogroup"
        aria-label="화면 모드"
        data-mode={mode}
        data-resolved={resolved}
      >
        {MODE_OPTIONS.map((o) => (
          <button
            key={o.value}
            type="button"
            role="radio"
            aria-checked={mode === o.value}
            title={
              o.value === 'auto'
                ? `자동: 서울 22~07시 야간(지금 ${MODE_LABEL[resolved]})`
                : `${o.label} 화면으로 고정`
            }
            onClick={() => setMode(o.value)}
          >
            <span aria-hidden>{o.icon}</span>
            {o.label}
          </button>
        ))}
      </div>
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
