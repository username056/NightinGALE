// 화면 상태 = 스냅샷 + 그 뒤 봉투(계획서 5절). 모두 순수 함수다.
import type {
  DeviceStatus,
  MonitoringChange,
  IsoTime,
  Nurse,
  Patient,
  PatternFinding,
  Position,
  SafetyEvent,
  Visit,
  WardLayout,
  WardSnapshot,
} from '../api/types.ts'
import { seoulDate } from '../lib/time.ts'
import type { Envelope, WardMessage } from './envelope.ts'

export interface WardState {
  wardId: string
  wardName: string
  /** 마지막으로 반영한 봉투 순번 */
  seq: number
  layout: WardLayout
  nurses: Nurse[]
  patients: Patient[]
  /** 환자 명단이 EMR 장애로 오래됐거나 비었다(스냅샷 emrStale). 재연결해 스냅샷을 다시 받을 때 바뀐다 */
  emrStale: boolean
  /** 환자 명단을 EMR 에서 마지막으로 읽은 시각. 읽은 적 없으면 null */
  emrFetchedAt: IsoTime | null
  /** targetId → 위치 */
  positions: Record<string, Position>
  /** eventId → 닫히지 않은 경보 */
  openEvents: Record<string, SafetyEvent>
  /** emrPatientId → 마지막 방문 */
  lastVisits: Record<string, Visit>
  /** deviceId → 상태 */
  devices: Record<string, DeviceStatus>
  /** emrPatientId → 감시 상태 */
  monitoring: Record<string, MonitoringChange>
  /** `${emrPatientId}:${item}` → 마지막 이상행동 판정 */
  patterns: Record<string, PatternEntry>
  /** 미처리 목록을 다시 조회해야 할 때마다 1씩 오른다. 미처리 자체는 REST 로 받는다 */
  pendingRevision: number
  /** EMR 이 바뀌어 환자 목록을 다시 조회해야 할 때마다 1씩 오른다(patient.changed) */
  patientsRevision: number
  /** uwb.range 의 anchorId → 최근 수신. 스냅샷에는 없고 봉투로만 쌓는다 */
  anchorSignals: Record<string, AnchorSignal>
}

/** 앵커 하나의 최근 수신 기록. 판정은 화면에서 지금 시각과 함께 한다(features/map/anchorSignal.ts) */
export interface AnchorSignal {
  /** 마지막으로 받은 시각(ms, 서버 수신 시각) */
  lastAt: number
  /** 받은 묶음마다 [수신 시각 ms, 성공 수, 전체 수]. 최근 SIGNAL_WINDOW_MS 만 둔다 */
  batches: [at: number, ok: number, total: number][]
  /** 마지막 성공 거리(cm). 아직 없으면 null */
  lastDistanceCm: number | null
}

/** 판정과 받은 날(Asia/Seoul YYYY-MM-DD). 회복은 받은 날만 보인다(서버 스냅샷 규칙과 같다) */
export interface PatternEntry {
  finding: PatternFinding
  receivedOn: string
}

export const patternKey = (f: Pick<PatternFinding, 'emrPatientId' | 'item'>) =>
  `${f.emrPatientId}:${f.item}`

export const SIGNAL_WINDOW_MS = 10_000

const isOkRange = (r: { status: number; distanceCm: number }) =>
  r.status === 0 && r.distanceCm !== 0xffff

/** 서버에 등록된 배치가 없을 때(스냅샷 layout=null). 지도는 빈 칸으로 그린다 */
export const EMPTY_LAYOUT: WardLayout = {
  configVersion: '',
  unit: 'm',
  bounds: [0, 0, 10, 10],
  zones: [],
  walls: [],
  anchors: [],
  beds: [],
  doors: [],
  mmwaveSensors: [],
}

function byKey<T>(items: T[], key: (item: T) => string): Record<string, T> {
  return Object.fromEntries(items.map((item) => [key(item), item]))
}

/** receivedAt 은 스냅샷을 받은 시각. 스냅샷의 판정은 그날 받은 것으로 본다 */
export function fromSnapshot(
  s: WardSnapshot,
  receivedAt: IsoTime = new Date().toISOString(),
): WardState {
  const receivedOn = seoulDate(receivedAt)
  return {
    wardId: s.wardId,
    wardName: s.wardName,
    seq: s.seq,
    layout: s.layout ?? EMPTY_LAYOUT,
    nurses: s.nurses,
    patients: s.patients,
    emrStale: s.emrStale,
    emrFetchedAt: s.emrFetchedAt,
    positions: byKey(s.positions, (p) => p.targetId),
    openEvents: byKey(
      s.openEvents.filter((e) => !e.closedAt),
      (e) => e.id,
    ),
    lastVisits: byKey(s.lastVisits, (v) => v.emrPatientId),
    devices: byKey(s.devices, (d) => d.deviceId),
    monitoring: byKey(s.monitoring, (m) => m.emrPatientId),
    patterns: Object.fromEntries(
      (s.patterns ?? []).map((finding) => [patternKey(finding), { finding, receivedOn }]),
    ),
    pendingRevision: 0,
    patientsRevision: 0,
    anchorSignals: {},
  }
}

export type IngestResult =
  | { kind: 'applied'; state: WardState }
  | { kind: 'duplicate' }
  | { kind: 'gap'; expected: number; got: number }

/** seq 를 검사하고 적용한다. gap 이면 호출한 쪽이 스냅샷부터 다시 맞춘다 */
export function ingest(state: WardState, env: Envelope): IngestResult {
  const expected = state.seq + 1
  if (env.seq < expected) return { kind: 'duplicate' }
  if (env.seq > expected) return { kind: 'gap', expected, got: env.seq }
  return { kind: 'applied', state: applyMessage(state, env) }
}

/** seq 검사 없이 봉투 하나를 반영한다. 모르는 type 은 seq 만 올린다 */
export function applyMessage(state: WardState, env: Envelope): WardState {
  const next = { ...state, seq: env.seq }
  const msg = env as WardMessage

  switch (msg.type) {
    case 'position.updated':
      return { ...next, positions: { ...state.positions, [msg.payload.targetId]: msg.payload } }

    case 'safety.event.created':
    case 'safety.event.updated': {
      const event = msg.payload
      const openEvents = { ...state.openEvents }
      if (event.closedAt) delete openEvents[event.id]
      else openEvents[event.id] = event
      return { ...next, openEvents, pendingRevision: state.pendingRevision + 1 }
    }

    case 'visit.changed': {
      const visit = msg.payload
      const current = state.lastVisits[visit.emrPatientId]
      if (current && current.id !== visit.id && current.startedAt > visit.startedAt) return next
      return { ...next, lastVisits: { ...state.lastVisits, [visit.emrPatientId]: visit } }
    }

    case 'charting.binding.needed':
    case 'charting.draft.ready':
    case 'pending.changed':
      return { ...next, pendingRevision: state.pendingRevision + 1 }

    case 'device.status':
      return { ...next, devices: { ...state.devices, [msg.payload.deviceId]: msg.payload } }

    case 'monitoring.changed':
      return {
        ...next,
        monitoring: { ...state.monitoring, [msg.payload.emrPatientId]: msg.payload },
      }

    case 'pattern.detected': {
      // 나중에 받은 판정이 이긴다(서버 PatternStates 와 같다)
      const entry: PatternEntry = { finding: msg.payload, receivedOn: seoulDate(env.ts) }
      return { ...next, patterns: { ...state.patterns, [patternKey(msg.payload)]: entry } }
    }

    case 'patient.changed':
      return { ...next, patientsRevision: state.patientsRevision + 1 }

    case 'uwb.range': {
      const p = msg.payload
      const at = Date.parse(p.receivedAt)
      if (!p.anchorId || Number.isNaN(at)) return next
      const prev = state.anchorSignals[p.anchorId]
      const ok = p.ranges.filter(isOkRange)
      const batches = [
        ...(prev?.batches ?? []),
        [at, ok.length, p.ranges.length] as [number, number, number],
      ].filter(([t]) => at - t <= SIGNAL_WINDOW_MS)
      const signal: AnchorSignal = {
        lastAt: Math.max(at, prev?.lastAt ?? 0),
        batches,
        lastDistanceCm: ok.at(-1)?.distanceCm ?? prev?.lastDistanceCm ?? null,
      }
      return { ...next, anchorSignals: { ...state.anchorSignals, [p.anchorId]: signal } }
    }

    default:
      return next
  }
}
