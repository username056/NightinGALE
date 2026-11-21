// 병동 화면(디자인 v2). 병동 지도를 바닥에 깔고, 그 위에 상단 바·경보 카드(왼쪽 위)·범례(오른쪽 아래)를 띄운다.
// 환자·미처리·알림은 오른쪽 서랍(WardTools). 목록에서 연 상세(환자 EMR·미처리 상세)도 그 서랍이 넓어지며 연다.
// 화면 왼쪽(경보 카드·지도)은 서랍이 넓어져도 가리지 않는다.
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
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
import { sameSelection, selectionOf, type Selection } from '../drafts/selection.ts'
import { config } from '../../config.ts'
import { withDemoPositions } from '../map/demoPositions.ts'
import {
  homeWardLayout,
  homeWardMapLabels,
  isLabLayout,
  isRestrictedZone,
} from '../map/extension.ts'
import { homeStretch, keepOut, stretchPositions } from '../map/homeStretch.ts'
import { pointInPolygon } from '../../lib/geometry.ts'
import { MapLegend } from '../map/MapLegend.tsx'
import { WardMap } from '../map/WardMap.tsx'
import { EmrPatientView } from '../patients/EmrPatientView.tsx'
import { PatientList } from '../patients/PatientList.tsx'
import { usePatients } from '../patients/usePatients.ts'
import { PendingList } from '../pending/PendingList.tsx'
import { visibleProgress } from '../pending/captureProgress.ts'
import { usePending } from '../pending/usePending.ts'
import { TopBar } from './TopBar.tsx'
import { WardTools, type ToolDetail, type ToolKey } from './WardTools.tsx'
import styles from './WardPage.module.css'

function viewFromParam(value: string | null): IsoView {
  const [rotate, elevation] = (value ?? '').split(',').map(Number)
  const ok = (n: number, max: number) => Number.isFinite(n) && n >= 0 && n <= max
  return ok(rotate, 90) && ok(elevation, 90) && elevation > 0
    ? isoView(rotate, elevation)
    : DEFAULT_VIEW
}

/** 서랍이 밀려 들어가는 시간(ms). WardTools.module.css 의 .slider 닫힘 전환과 같게 */
const DRAWER_CLOSE_MS = 320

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
  const inProgress = visibleProgress(ward.captureProgress, now).length
  useAlertSound(ward)

  // 상단 바에서 펼친 상자(미처리·환자). 한 번에 하나
  const [open, setOpen] = useState<ToolKey | null>(null)
  // 환자 카드와 지도 마커가 같이 강조할 환자. 같은 환자를 다시 누르면 푼다.
  // 지도에서 환자를 고르면 환자 상자를 펼쳐 그 카드를 보인다
  const [patientId, setPatientId] = useState<string | null>(null)
  // 지도 카메라가 따라갈 환자. 경보 배너에서 고를 때만 정한다(마커를 누를 때는 지도가 움직이지 않는다)
  const [focusId, setFocusId] = useState<string | null>(null)
  // 서랍에 EMR(환자 정보·간호기록)을 띄울 환자. 환자 목록에서 누를 때만 연다
  const [emrId, setEmrId] = useState<string | null>(null)
  const pickFromList = useCallback((id: string) => {
    setPatientId(id)
    setFocusId(null)
    setEmrId(id)
    setSelection(null)
  }, [])
  // EMR 에서 ← 목록
  const backFromEmr = useCallback(() => {
    setEmrId(null)
    setPatientId(null)
  }, [])
  const togglePatient = useCallback(
    (id: string) => {
      if (patientId !== id) setOpen('patients')
      setPatientId(patientId === id ? null : id)
      setFocusId(null)
    },
    [patientId],
  )
  // 서랍 바꾸기. 상세(환자 EMR·미처리 상세)는 그 목록에서 연 것이라, 다른 목록으로 바꾸면 바로 닫는다.
  // 서랍을 닫을 때(×·같은 버튼·Esc·지도 빈 곳)는 밀려 들어가는 동안 상세를 그대로 두고, 다 들어간 뒤 닫는다(아래 효과)
  const closing = useRef<ReturnType<typeof setTimeout> | undefined>(undefined)
  useEffect(() => () => clearTimeout(closing.current), [])
  const openTool = useCallback((key: ToolKey | null) => {
    clearTimeout(closing.current)
    setOpen(key)
    if (key !== 'patients') setPatientId(null)
    if (!key) {
      closing.current = setTimeout(() => {
        setEmrId(null)
        setSelection(null)
      }, DRAWER_CLOSE_MS)
      return
    }
    if (key !== 'patients') setEmrId(null)
    if (key !== 'pending') setSelection(null)
  }, [])
  // 미처리 항목을 고르면 그 상세(초안·확인 필요)를 서랍에 연다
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
    setFocusId(null)
    openTool(null)
  }, [openTool])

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
  // 2병동 시연: 실험 방(앵커가 둘러싼 범위)의 움직임을 지도 전체로 늘리고 부드럽게 그린다(homeStretch, 그림 전용)
  // config.homeStretch(기본 켬): 앵커와 같은 지도 전체 기준으로 마커를 늘려 그린다. 부드럽게는 config.homeSmooth(기본 끔)
  const stretch = useMemo(
    () => (config.homeStretch && isLabLayout(ward.layout) ? homeStretch(layout) : null),
    [ward.layout, layout],
  )
  const mapLayout = useMemo(() => {
    const drawn = homeWardMapLabels(layout)
    // 앵커와 서버 판정용 출입문(doors, 실제 좌표라 늘린 지도와 자리가 다르다)은 2병동 지도에 그리지 않는다
    return { ...drawn, anchors: [], doors: [] }
  }, [layout])
  // 실제 서버 모드 시연: 태그 없는 환자를 정해 둔 자리(222호·휴게실)에 목 마커로 세운다
  const positions = useMemo(() => {
    // 늘린 위치의 구역은 그린 지도 기준으로 다시 잡는다(목록의 "위치"가 지도와 같게)
    // 늘려 그린 위치는 출입 금지 칸 밖으로 밀고(마커가 그 칸에 서지 않게), 구역은 그린 지도 기준으로 다시 잡는다
    const blocked = mapLayout.zones.filter(isRestrictedZone)
    const real = stretchPositions(Object.values(ward.positions), stretch, config.homeSmooth).map(
      (p) => {
        if (!stretch || p.x === null || p.y === null) return p
        const [x, y] = keepOut([p.x, p.y], blocked, mapLayout.bounds)
        return {
          ...p,
          x,
          y,
          zoneId: mapLayout.zones.find((z) => pointInPolygon({ x, y }, z.polygon))?.id ?? null,
        }
      },
    )

    return config.demoMarkers ? withDemoPositions(real, ward.patients, layout, now) : real
    // 시각(now)이 바뀔 때마다 다시 만들지 않는다(목 마커는 움직이지 않음)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [ward.positions, ward.patients, layout, stretch, mapLayout])
  // 환자 목록의 "위치"도 지도와 같은 위치를 본다(시연 목 마커 포함). 지도에 서 있는데 목록이 "태그 없음"이면 어긋나 보인다
  const listWard = useMemo(
    () => ({
      ...ward,
      // 목록의 구역 이름도 그린 지도 이름(221호·스테이션 등)을 쓴다
      layout: mapLayout,
      // 2병동 시연: 태그를 찬 환자만 목록에 둔다(태그 없는 환자는 지도에도 서지 않는다)
      patients: isLabLayout(ward.layout)
        ? ward.patients.filter((p) => p.tagId !== null)
        : ward.patients,
      positions: Object.fromEntries(positions.map((p) => [p.targetId, p])),
    }),
    [ward, positions, mapLayout],
  )

  // 서랍 상세: 환자 목록에서 연 EMR
  const emrDetail: ToolDetail | null = emrId
    ? {
        id: emrId,
        label: '환자 EMR',
        title: `${ward.patients.find((p) => p.emrPatientId === emrId)?.name ?? emrId} · EMR`,
        closeLabel: 'EMR 닫기',
        onBack: backFromEmr,
        content: (
          <EmrPatientView
            key={emrId}
            emrPatientId={emrId}
            alerts={<AlertHistory ward={ward} now={now} emrPatientId={emrId} />}
          />
        ),
      }
    : null
  // 서랍 상세: 미처리에서 연 초안·확인 필요. 다음 항목은 열 수 있는 미처리를 차례로(끝이면 처음으로)
  const openable = pendingItems.map(selectionOf).filter((s): s is Selection => s !== null)
  const at = openable.findIndex((s) => sameSelection(s, selection))
  const nextItem = openable.length > 1 && at >= 0 ? openable[(at + 1) % openable.length] : null
  const pendingDetail: ToolDetail | null = !selection
    ? null
    : {
        id: selection.kind === 'draft' ? selection.draftId : selection.dictationId,
        label: selection.kind === 'draft' ? '간호기록 초안' : '확인 필요',
        title: selection.kind === 'draft' ? '간호기록 초안' : '확인 필요',
        closeLabel: '닫기',
        onBack: close,
        onNext: nextItem ? () => select(nextItem) : undefined,
        content:
          selection.kind === 'draft' ? (
            <DraftPanel key={selection.draftId} draftId={selection.draftId} ward={ward} />
          ) : (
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
          ),
      }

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
      {/* 환자·미처리·알림: 화면 오른쪽 끝의 서랍. 손잡이를 누르면 목록 상자가 통째로 끌려 나오고,
          목록에서 항목을 열면 서랍이 왼쪽으로 넓어지며 그 상세(EMR·초안·확인 필요)로 바뀐다 */}
      <WardTools
        open={open}
        onOpen={openTool}
        items={[
          {
            key: 'patients',
            label: '환자',
            count: listWard.patients.length,
            content: (
              <PatientList
                ward={listWard}
                now={now}
                selectedId={patientId}
                onSelect={pickFromList}
              />
            ),
            detail: emrDetail,
          },
          {
            key: 'pending',
            label: '미처리',
            // 녹음 처리 중인 줄도 센다. 앱에서 녹음이 끝나자마자 여기서 진행이 보이게
            count: pendingItems.length + inProgress,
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
            detail: pendingDetail,
          },
          {
            key: 'alerts',
            label: '알림',
            // 대응할 경보 수(열린 경보). 이력은 상자 안에서 본다
            count: Object.values(ward.openEvents).filter(needsResponse).length,
            urgent: Object.values(ward.openEvents).some(needsResponse),
            // 상자 안은 이력이라, 제목 옆 숫자가 무엇인지 밝힌다
            summary: `열린 경보 ${Object.values(ward.openEvents).filter(needsResponse).length}건`,
            content: <AlertHistory ward={ward} now={now} />,
          },
        ]}
      />
    </>
  )
}
