// 상단 바: 홈(건물) · 병동 이름 · 서버 연결 · 현재 시각 · 센서 상태 · 화면(낮·야간) · 로그인 간호사 (계획서 3절)
// 경보음은 화면을 처음 누를 때 켠다(WardPage). 따로 '근무 시작' 버튼을 두지 않는다
import { formatTimeWithSeconds } from '../../lib/time.ts'
import { resolveMode, useDisplay, type Mode, type ModeSetting } from '../../platform/display.ts'
import type { ConnectionStatus, WardState } from '../../realtime/index.ts'
import { useAuth } from '../auth/session.ts'
import { HOME_FLOOR, homeWardName } from '../building/building.ts'
import { WardSwitch } from '../building/WardSwitch.tsx'
import { inUseDevices } from '../devices/inUse.ts'
import { AnchorSignals } from '../devices/AnchorSignals.tsx'
import { SensorStatus } from '../devices/SensorStatus.tsx'
import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { clearAllPending } from '../pending/clearAll.ts'
import { refreshPending } from '../pending/usePending.ts'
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
  /** 병원 건물 화면으로 */
  onBuilding?(): void
}

export function TopBar({ ward, status, now, onSignOut, onBuilding }: TopBarProps) {
  const { nurse } = useAuth()
  const mode = useDisplay((d) => d.mode)
  const setMode = useDisplay((d) => d.setMode)
  const resolved = resolveMode(mode, now)

  return (
    <header className={styles.bar}>
      {onBuilding && (
        <button
          type="button"
          className={styles.back}
          onClick={onBuilding}
          title="병원 건물(홈)으로"
        >
          <svg
            aria-hidden
            viewBox="0 0 24 24"
            width="15"
            height="15"
            fill="none"
            stroke="currentColor"
            strokeWidth="2"
          >
            <path d="M4 11.5 12 5l8 6.5" strokeLinecap="round" strokeLinejoin="round" />
            <path d="M6.5 10v9h11v-9" strokeLinejoin="round" />
          </svg>
          홈
        </button>
      )}
      {/* 병동 이름은 건물 구성(building.ts)의 이름을 쓴다. 서버 이름과 다를 수 있다 */}
      <WardSwitch
        current={HOME_FLOOR.level}
        name={ward ? homeWardName() : '병동'}
        titleClassName={styles.ward}
      />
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
      <ClearPendingName wardId={ward?.wardId ?? null} name={nurse?.name ?? ''} />
      <button type="button" className={styles.link} onClick={onSignOut}>
        로그아웃
      </button>
    </header>
  )
}

/**
 * 간호사 이름. 시연 정리용으로 누르면 병동 미처리를 서버에서 바로 모두 정리한다(features/pending/clearAll.ts, 되돌릴 수 없음).
 * 화면에는 아무 표시도 하지 않는다(이름 그대로). 끝나면 미처리 목록을 다시 불러온다
 */
function ClearPendingName({ wardId, name }: { wardId: string | null; name: string }) {
  const queryClient = useQueryClient()
  const [busy, setBusy] = useState(false)

  const onClick = async () => {
    if (!wardId || busy) return
    setBusy(true)
    try {
      await clearAllPending(wardId)
    } catch {
      // 표시하지 않는다. 미처리 목록은 그대로 남아 보인다
    } finally {
      setBusy(false)
      void refreshPending(queryClient)
    }
  }

  return (
    <button type="button" className={styles.link} onClick={() => void onClick()}>
      {name}
    </button>
  )
}
