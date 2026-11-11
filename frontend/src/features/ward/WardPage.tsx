// 병동 화면 하나에 모든 것을 둔다. 왼쪽은 "어디에 누가 있나", 오른쪽은 "무엇을 처리해야 하나"(계획서 3절).
import { useCallback, useMemo, useState } from 'react'
import { useNavigate, useParams, useSearchParams } from 'react-router'
import { config } from '../../config.ts'
import { useNow } from '../../hooks/useNow.ts'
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
import { DemoPanel } from '../demo/DemoPanel.tsx'
import { BindingPanel } from '../drafts/BindingPanel.tsx'
import { DraftPanel } from '../drafts/DraftPanel.tsx'
import type { Selection } from '../drafts/selection.ts'
import { SidePanel } from '../drafts/SidePanel.tsx'
import { AnchorSignals } from '../devices/AnchorSignals.tsx'
import { WardMap } from '../map/WardMap.tsx'
import { PatientList } from '../patients/PatientList.tsx'
import { usePatients } from '../patients/usePatients.ts'
import { PendingList } from '../pending/PendingList.tsx'
import { usePending } from '../pending/usePending.ts'
import { TopBar } from './TopBar.tsx'
import styles from './WardPage.module.css'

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
  // 시연 패널은 ?demo=1 일 때만(계획서 3절). 시연 API(/api/dev/*)가 목에만 있어 실제 서버 모드에서는 열지 않는다
  const [searchParams] = useSearchParams()
  const demo = config.useMock && searchParams.get('demo') === '1'
  const reset = useCallback(() => {
    setSelection(null)
    setPatientId(null)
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

  return (
    <>
      <section className={styles.banner} aria-label="경보">
        <AlertBanner ward={ward} now={now} />
      </section>
      <main className={styles.map}>
        <WardMap
          layout={ward.layout}
          patients={ward.patients}
          positions={Object.values(ward.positions)}
          now={now}
          alerted={alerted}
          selectedId={patientId}
          onSelect={togglePatient}
        />
        {demo && <DemoPanel ward={ward} onReset={reset} />}
      </main>
      <aside className={styles.side} data-signals={ward.layout.signalAnchors ? '' : undefined}>
        <section className={styles.panel} aria-labelledby="patients-title">
          <h2 id="patients-title" className={styles.panelTitle}>
            환자
          </h2>
          <div className={styles.panelBody}>
            <PatientList ward={ward} now={now} selectedId={patientId} onSelect={togglePatient} />
          </div>
        </section>
        <section className={styles.panel} aria-labelledby="pending-title">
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
        {ward.layout.signalAnchors && (
          // 환자·업무 패널과 성격이 다른 장치 상태라, 바탕 위에 따로 띄운 카드로 나눈다
          <section className={styles.system} aria-labelledby="signals-title">
            <div className={styles.systemCard}>
              <h2 id="signals-title" className={styles.systemTitle}>
                장치 · 앵커 신호
              </h2>
              <AnchorSignals
                anchors={ward.layout.signalAnchors}
                signals={ward.anchorSignals}
                now={now}
              />
            </div>
          </section>
        )}
      </aside>

      {/* 미처리 항목을 누르면 오른쪽 열을 덮으며 열린다(계획서 3절). 아래 목록은 그대로 살아 있다 */}
      {selection?.kind === 'binding' && (
        <div className={styles.overlay}>
          <SidePanel key={selection.dictationId} title="확인 필요" onClose={close}>
            <BindingPanel
              item={pendingItems.find(
                (i): i is Extract<typeof i, { kind: 'binding_needed' }> =>
                  i.kind === 'binding_needed' && i.dictationId === selection.dictationId,
              )}
              pendingItems={pendingItems}
              nurses={ward.nurses}
              now={now}
              onDraftReady={openDraft}
            />
          </SidePanel>
        </div>
      )}
      {selection?.kind === 'draft' && (
        // 구술 원문과 DAR 을 나란히 두려고 오른쪽 열보다 넓게 연다
        <div className={`${styles.overlay} ${styles.wide}`}>
          <SidePanel key={selection.draftId} title="간호기록 초안" onClose={close}>
            <DraftPanel key={selection.draftId} draftId={selection.draftId} ward={ward} />
          </SidePanel>
        </div>
      )}
    </>
  )
}
