// 병동 화면. 쿼터뷰 지도를 바닥에 깔고 상단 바·경보·미처리·환자·범례를 카드로 띄운다(디자인 v2).
import { useCallback, useEffect, useMemo, useState } from 'react'
import { useNavigate, useParams, useSearchParams } from 'react-router'
import { useNow } from '../../hooks/useNow.ts'
import { useTween } from '../../platform/animation.ts'
import { DEFAULT_VIEW, isoView, type IsoView } from '../../lib/geometry.ts'
import {
  useWardStore,
  useWardSync,
  type ConnectionStatus,
  type WardState,
} from '../../realtime/index.ts'
import type { SafetyEventKind } from '../../api/types.ts'
import { AlertBanner } from '../alerts/AlertBanner.tsx'
import { byPriority, needsResponse } from '../alerts/labels.ts'
import { useAlertSound } from '../alerts/useAlertSound.ts'
import { useAuth } from '../auth/session.ts'
import { BindingPanel } from '../drafts/BindingPanel.tsx'
import { DraftPanel } from '../drafts/DraftPanel.tsx'
import type { Selection } from '../drafts/selection.ts'
import { SidePanel } from '../drafts/SidePanel.tsx'
import { MapLegend } from '../map/MapLegend.tsx'
import { WardMap } from '../map/WardMap.tsx'
import { PatientList } from '../patients/PatientList.tsx'
import { usePatients } from '../patients/usePatients.ts'
import { PendingList } from '../pending/PendingList.tsx'
import { usePending } from '../pending/usePending.ts'
import { TopBar } from './TopBar.tsx'
import styles from './WardPage.module.css'

function viewFromParam(value: string | null): IsoView {
  const [rotate, elevation] = (value ?? '').split(',').map(Number)
  const ok = (n: number, max: number) => Number.isFinite(n) && n >= 0 && n <= max
  return ok(rotate, 90) && ok(elevation, 90) && elevation > 0
    ? isoView(rotate, elevation)
    : DEFAULT_VIEW
}

/** 패널이 빠지는 시간(ms). WardPage.module.css 의 slide-out 과 같게 */
const PANEL_LEAVE_MS = 260

/**
 * 값이 null 이 된 뒤에도 ms 동안 마지막 값을 들고 있다(닫히는 애니메이션용).
 * 열려 있는 동안 다른 값으로 바뀌면 바로 그 값을 쓴다
 */
function useLeaving<T>(value: T | null, ms: number) {
  const [kept, setKept] = useState<T | null>(value)
  // 새 값은 렌더 중에 바로 맞춘다(렌더 중 상태 조정)
  if (value !== null && value !== kept) setKept(value)
  const leaving = value === null && kept !== null
  useEffect(() => {
    if (!leaving) return
    const timer = setTimeout(() => setKept(null), ms)
    return () => clearTimeout(timer)
  }, [leaving, ms])
  return { shown: value ?? kept, leaving }
}

export function WardPage() {
  const { wardId = '' } = useParams()
  useWardSync(wardId)
  const ward = useWardStore((s) => s.ward)
  const status = useWardStore((s) => s.status)
  const now = useNow()
  const { signOut } = useAuth()
  const navigate = useNavigate()

  return (
    <div className={styles.page}>
      <div className={styles.top}>
        <TopBar
          ward={ward}
          status={status}
          now={now}
          onSignOut={() => {
            signOut()
            navigate('/login')
          }}
        />
      </div>
      {ward ? (
        <WardBody key={ward.wardId} ward={ward} status={status} now={now} />
      ) : (
        <p className={styles.loading}>병동 상태를 불러오는 중…</p>
      )}
    </div>
  )
}

function WardBody({
  ward: synced,
  status,
  now,
}: {
  ward: WardState
  status: ConnectionStatus
  now: number
}) {
  // EMR 이 바뀌면(patient.changed) 다시 조회한 명단으로 바꿔 아래 모든 영역이 같은 명단을 본다
  const patients = usePatients(synced, status)
  const ward = useMemo(() => ({ ...synced, patients }), [synced, patients])
  const pending = usePending(ward.wardId, ward.pendingRevision, status)
  const [selection, setSelection] = useState<Selection | null>(null)
  const close = useCallback(() => setSelection(null), [])
  const openDraft = useCallback((draftId: string) => setSelection({ kind: 'draft', draftId }), [])
  const pendingItems = pending.data?.items ?? []
  useAlertSound(ward)

  // 환자 카드와 지도 마커가 같이 강조할 환자. 같은 환자를 다시 누르면 푼다
  const [patientId, setPatientId] = useState<string | null>(null)
  const togglePatient = useCallback(
    (id: string) => setPatientId((current) => (current === id ? null : id)),
    [],
  )
  const [searchParams] = useSearchParams()
  // 시점 비교용: ?view=회전,내려다보는각(예: 30,50). 없거나 틀리면 기본 시점
  const picked = useMemo(() => viewFromParam(searchParams.get('view')), [searchParams])
  // 평면(위에서 본 도면) ↔ 입체(쿼터뷰). 바꿀 때 시점이 0.7초에 걸쳐 돌아간다
  const [flat, setFlat] = useState(false)
  const [rotate, elevation] = useTween(flat ? [0, 90] : [picked.rotate, picked.elevation], 700)
  const view = useMemo(() => isoView(rotate, elevation), [rotate, elevation])
  // 경보 배너의 환자 이름을 누르면 그 환자를 고른다(지도 카메라가 그 환자로 간다). 이미 골랐으면 그대로 둔다
  const locate = useCallback((id: string) => setPatientId(id), [])
  // 지도 빈 곳을 누르면 기본 화면으로: 고른 환자·열린 패널을 모두 푼다
  const clearAll = useCallback(() => {
    setPatientId(null)
    setSelection(null)
  }, [])

  // 환자별로 가장 급한 경보 종류. 지도 마커 모양·색을 정한다
  const alerted = useMemo(() => {
    const byPatient = new Map<string, SafetyEventKind>()
    for (const e of Object.values(ward.openEvents).filter(needsResponse).sort(byPriority)) {
      // 환자 미확인 경보는 지도 마커에 붙일 환자가 없다
      if (e.emrPatientId && !byPatient.has(e.emrPatientId)) byPatient.set(e.emrPatientId, e.kind)
    }
    return byPatient
  }, [ward.openEvents])

  // 오른쪽 패널이 열리면 지도를 왼쪽으로 밀어 가려지는 부분을 줄인다
  const shift = selection ? selection.kind : undefined
  // 닫힌 패널도 빠지는 애니메이션 동안은 그린다
  const { shown, leaving } = useLeaving(selection, PANEL_LEAVE_MS)

  return (
    <>
      {/* 바닥 레이어: 쿼터뷰 지도가 무대 전체에 깔린다. 나머지는 그 위에 뜬 카드다 */}
      <main className={styles.map} data-shift={shift}>
        <WardMap
          layout={ward.layout}
          patients={ward.patients}
          positions={Object.values(ward.positions)}
          now={now}
          alerted={alerted}
          selectedId={patientId}
          onSelect={togglePatient}
          view={view}
          onBackground={clearAll}
        />
      </main>
      {/* 경보는 왼쪽 위 카드. 대응할 경보가 열려 있으면 다른 카드를 어둡게 눌러 경보만 떠 보이게 한다 */}
      <section
        className={styles.banner}
        aria-label="경보"
        data-alerting={Object.values(ward.openEvents).some(needsResponse) || undefined}
      >
        <AlertBanner ward={ward} now={now} onLocate={locate} />
      </section>
      <div className={`${styles.card} ${styles.legend}`}>
        <div className={styles.viewToggle} role="group" aria-label="지도 보기">
          <button type="button" aria-pressed={!flat} onClick={() => setFlat(false)}>
            입체
          </button>
          <button type="button" aria-pressed={flat} onClick={() => setFlat(true)}>
            평면
          </button>
        </div>
        <MapLegend />
      </div>
      <aside className={styles.side} aria-label="병동 카드">
        <section className={`${styles.card} ${styles.patients}`} aria-labelledby="patients-title">
          <h2 id="patients-title" className={styles.panelTitle}>
            환자
          </h2>
          <div className={styles.panelBody}>
            <PatientList ward={ward} now={now} selectedId={patientId} onSelect={togglePatient} />
          </div>
        </section>
        <section className={`${styles.card} ${styles.pending}`} aria-labelledby="pending-title">
          <h2 id="pending-title" className={styles.panelTitle}>
            미처리
          </h2>
          <div className={styles.panelBody}>
            <PendingList
              query={pending}
              ward={ward}
              now={now}
              selected={selection}
              onSelect={setSelection}
            />
          </div>
        </section>
      </aside>

      {/* 미처리 항목을 누르면 오른쪽 카드가 빠진 뒤 열린다. 닫으면 먼저 빠지고, 그 뒤 카드가 돌아온다 */}
      {shown?.kind === 'binding' && (
        <div className={styles.overlay} data-leaving={leaving || undefined}>
          <SidePanel key={shown.dictationId} title="확인 필요" onClose={close}>
            <BindingPanel
              item={pendingItems.find(
                (i): i is Extract<typeof i, { kind: 'binding_needed' }> =>
                  i.kind === 'binding_needed' && i.dictationId === shown.dictationId,
              )}
              pendingItems={pendingItems}
              nurses={ward.nurses}
              now={now}
              onDraftReady={openDraft}
            />
          </SidePanel>
        </div>
      )}
      {shown?.kind === 'draft' && (
        // 구술 원문과 DAR 을 나란히 두려고 오른쪽 열보다 넓게 연다
        <div className={`${styles.overlay} ${styles.wide}`} data-leaving={leaving || undefined}>
          <SidePanel key={shown.draftId} title="간호기록 초안" onClose={close}>
            <DraftPanel key={shown.draftId} draftId={shown.draftId} ward={ward} />
          </SidePanel>
        </div>
      )}
    </>
  )
}
