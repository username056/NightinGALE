// 병동 화면. 쿼터뷰 지도를 바닥에 깔고 상단 바·경보·미처리·환자·범례를 카드로 띄운다(디자인 v2).
import { useCallback, useEffect, useMemo, useState } from 'react'
import { useNavigate, useParams, useSearchParams } from 'react-router'
import { useNow } from '../../hooks/useNow.ts'
import { useTween } from '../../platform/animation.ts'
import { usePlatform } from '../../platform/index.ts'
import { DEFAULT_VIEW, isoView, type IsoView } from '../../lib/geometry.ts'
import {
  useWardStore,
  useWardSync,
  type ConnectionStatus,
  type WardState,
} from '../../realtime/index.ts'
import type { SafetyEventKind } from '../../api/types.ts'
import { AlertBanner } from '../alerts/AlertBanner.tsx'
import { AlertHistory } from '../alerts/AlertHistory.tsx'
import { byPriority, needsResponse } from '../alerts/labels.ts'
import { useAlertSound } from '../alerts/useAlertSound.ts'
import { useAuth } from '../auth/session.ts'
import { BindingPanel } from '../drafts/BindingPanel.tsx'
import { DraftPanel } from '../drafts/DraftPanel.tsx'
import type { Selection } from '../drafts/selection.ts'
import { SidePanel } from '../drafts/SidePanel.tsx'
import { config } from '../../config.ts'
import { withDemoPositions } from '../map/demoPositions.ts'
import { homeWardLayout, homeWardMapLabels } from '../map/extension.ts'
import { MapLegend } from '../map/MapLegend.tsx'
import { WardMap } from '../map/WardMap.tsx'
import { EmrPatientView } from '../patients/EmrPatientView.tsx'
import { PatientList } from '../patients/PatientList.tsx'
import { usePatients } from '../patients/usePatients.ts'
import { PendingList } from '../pending/PendingList.tsx'
import { usePending } from '../pending/usePending.ts'
import { TopBar } from './TopBar.tsx'
import { WardTools, type ToolKey } from './WardTools.tsx'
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
  const { sound } = usePlatform()

  return (
    // 브라우저는 사용자 클릭 전 소리를 막는다(계획서 2절 6번). 화면을 처음 누를 때 경보음을 켠다
    <div
      className={styles.page}
      onPointerDownCapture={() => {
        if (!sound.isUnlocked()) void sound.unlock()
      }}
    >
      <div className={styles.top}>
        <TopBar
          ward={ward}
          status={status}
          now={now}
          onSignOut={() => {
            signOut()
            navigate('/login')
          }}
          onBuilding={() => navigate('/')}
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

  // 상단 바에서 펼친 상자(미처리·환자). 한 번에 하나
  const [open, setOpen] = useState<ToolKey | null>(null)
  // 환자 카드와 지도 마커가 같이 강조할 환자. 같은 환자를 다시 누르면 푼다.
  // 지도에서 환자를 고르면 환자 상자를 펼쳐 그 카드를 보인다
  const [patientId, setPatientId] = useState<string | null>(null)
  // 지도 카메라가 따라갈 환자. 경보 배너에서 고를 때만 정한다(마커를 누를 때는 지도가 움직이지 않는다)
  const [focusId, setFocusId] = useState<string | null>(null)
  // 왼쪽에 EMR(환자 정보·간호기록)을 띄울 환자. 환자 목록에서 누를 때만 연다
  const [emrId, setEmrId] = useState<string | null>(null)
  const pickFromList = useCallback(
    (id: string) => {
      const next = patientId === id ? null : id
      setPatientId(next)
      setFocusId(null)
      setEmrId(next)
      // 왼쪽 상자는 하나만: 미처리 상세가 열려 있으면 닫는다
      if (next) setSelection(null)
    },
    [patientId],
  )
  const togglePatient = useCallback(
    (id: string) => {
      if (patientId !== id) setOpen('patients')
      setPatientId(patientId === id ? null : id)
      setFocusId(null)
    },
    [patientId],
  )
  // 오른쪽 상자 바꾸기. 왼쪽 상자(환자 EMR·미처리 상세)는 그 목록에서 연 것이라, 상자를 닫거나(×·같은 버튼·Esc)
  // 다른 목록으로 바꾸면 같이 닫는다
  const openTool = useCallback((key: ToolKey | null) => {
    setOpen(key)
    if (key !== 'patients') {
      setEmrId(null)
      setPatientId(null)
    }
    if (key !== 'pending') setSelection(null)
  }, [])
  // 미처리 항목을 고르면 그 상세(초안·확인 필요)를 EMR 처럼 왼쪽에 연다. 오른쪽 목록은 그대로 둔다
  const select = useCallback((next: Selection | null) => {
    setSelection(next)
    if (next) setEmrId(null)
  }, [])
  const [searchParams] = useSearchParams()
  // 시점 비교용: ?view=회전,내려다보는각(예: 30,50). 없거나 틀리면 기본 시점
  const picked = useMemo(() => viewFromParam(searchParams.get('view')), [searchParams])
  // 평면(위에서 본 도면) ↔ 입체(쿼터뷰). 바꿀 때 시점이 0.7초에 걸쳐 돌아간다
  // 병동에 들어오면 평면(위에서 본 도면)으로 시작한다
  const [flat, setFlat] = useState(true)
  const [rotate, elevation] = useTween(flat ? [0, 90] : [picked.rotate, picked.elevation], 700)
  const view = useMemo(() => isoView(rotate, elevation), [rotate, elevation])
  // 경보 배너의 환자 이름을 누르면 그 환자를 고른다(지도 카메라가 그 환자로 간다). 이미 골랐으면 그대로 둔다
  const locate = useCallback((id: string) => {
    setPatientId(id)
    setFocusId(id)
  }, [])
  // 지도 빈 곳을 누르면 기본 화면으로: 고른 환자·열린 패널을 모두 푼다
  const clearAll = useCallback(() => {
    setPatientId(null)
    setFocusId(null)
    setEmrId(null)
    setSelection(null)
    setOpen(null)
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

  // 지도: 실측 도면이면 오른쪽(화장실)을 빼고 위쪽 줄 방을 키워 그린다(표시 전용, 좌표·앵커는 그대로)
  const layout = useMemo(() => homeWardLayout(ward.layout), [ward.layout])
  // 그릴 때만 방 이름을 바꾸고 빗금 벽체를 화장실로(시연용 배치). 위치·목 마커는 위 배치를 쓴다
  const mapLayout = useMemo(() => homeWardMapLabels(layout), [layout])
  // 실제 서버 모드 시연: 태그 없는 환자를 정해 둔 자리(222호·휴게실)에 목 마커로 세운다
  const positions = useMemo(() => {
    const real = Object.values(ward.positions)
    return config.demoMarkers ? withDemoPositions(real, ward.patients, layout, now) : real
    // 시각(now)이 바뀔 때마다 다시 만들지 않는다(목 마커는 움직이지 않음)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [ward.positions, ward.patients, layout])

  // 오른쪽 패널이 열리면 지도를 왼쪽으로 밀어 가려지는 부분을 줄인다
  // 닫힌 패널도 빠지는 애니메이션 동안은 그린다
  const { shown, leaving } = useLeaving(selection, PANEL_LEAVE_MS)
  // EMR 도 미처리 상세처럼 닫을 때 왼쪽으로 흐려지며 빠진 뒤 사라진다
  const emr = useLeaving(emrId, PANEL_LEAVE_MS)

  return (
    <>
      {/* 바닥 레이어: 쿼터뷰 지도가 무대 전체에 깔린다. 나머지는 그 위에 뜬 카드다 */}
      <main className={styles.map}>
        <WardMap
          layout={mapLayout}
          markRestricted
          patients={ward.patients}
          positions={positions}
          now={now}
          alerted={alerted}
          selectedId={patientId}
          focusId={focusId}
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
      {/* 환자 목록에서 고른 환자의 EMR(환자 정보·간호기록). 화면 왼쪽에 연다 */}
      {emr.shown && (
        <section
          className={styles.emr}
          aria-label="환자 EMR"
          data-leaving={emr.leaving || undefined}
        >
          <header className={styles.emrHead}>
            <h2 className={styles.emrTitle}>
              {ward.patients.find((p) => p.emrPatientId === emr.shown)?.name ?? emr.shown} · EMR
            </h2>
            <button
              type="button"
              className={styles.emrClose}
              aria-label="EMR 닫기"
              onClick={() => setEmrId(null)}
            >
              ×
            </button>
          </header>
          <div className={styles.emrBody} data-scroll-box>
            <EmrPatientView
              key={emr.shown}
              emrPatientId={emr.shown}
              alerts={<AlertHistory ward={ward} now={now} emrPatientId={emr.shown} />}
            />
          </div>
        </section>
      )}

      {/* 환자·미처리·알림: 화면 오른쪽 가장자리의 작은 버튼. 누르면 버튼이 왼쪽으로 비켜나고 오른쪽에서 목록이 들어온다 */}
      <WardTools
        open={open}
        onOpen={openTool}
        items={[
          {
            key: 'patients',
            label: '환자',
            count: ward.patients.length,
            content: (
              <PatientList ward={ward} now={now} selectedId={patientId} onSelect={pickFromList} />
            ),
          },
          {
            key: 'pending',
            label: '미처리',
            count: pendingItems.length,
            urgent: pendingItems.length > 0,
            content: (
              <PendingList
                query={pending}
                ward={ward}
                now={now}
                selected={selection}
                onSelect={select}
              />
            ),
          },
          {
            key: 'alerts',
            label: '알림',
            // 대응할 경보 수(열린 경보). 이력은 상자 안에서 본다
            count: Object.values(ward.openEvents).filter(needsResponse).length,
            urgent: Object.values(ward.openEvents).some(needsResponse),
            content: <AlertHistory ward={ward} now={now} />,
          },
        ]}
      />

      {/* 미처리 항목을 누르면 오른쪽 카드가 빠진 뒤 열린다. 닫으면 먼저 빠지고, 그 뒤 카드가 돌아온다 */}
      {shown?.kind === 'binding' && (
        <div className={styles.left} data-leaving={leaving || undefined}>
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
        <div className={styles.left} data-leaving={leaving || undefined}>
          <SidePanel key={shown.draftId} title="간호기록 초안" onClose={close}>
            <DraftPanel key={shown.draftId} draftId={shown.draftId} ward={ward} />
          </SidePanel>
        </div>
      )}
    </>
  )
}
