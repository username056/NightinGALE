// 화면 상태 = 스냅샷 + 그 뒤 봉투(계획서 5절). 모두 순수 함수다.
import type {
  DeviceStatus,
  MonitoringChange,
  Nurse,
  Patient,
  Position,
  SafetyEvent,
  Visit,
  WardLayout,
  WardSnapshot,
} from '../api/types.ts'
import type { Envelope, WardMessage } from './envelope.ts'

export interface WardState {
  wardId: string
  wardName: string
  /** 마지막으로 반영한 봉투 순번 */
  seq: number
  layout: WardLayout
  nurses: Nurse[]
  patients: Patient[]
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

export const SIGNAL_WINDOW_MS = 10_000

const isOkRange = (r: { status: number; distanceCm: number }) =>
  r.status === 0 && r.distanceCm !== 0xffff

function byKey<T>(items: T[], key: (item: T) => string): Record<string, T> {
  return Object.fromEntries(items.map((item) => [key(item), item]))
}

export function fromSnapshot(s: WardSnapshot): WardState {
  return {
    wardId: s.wardId,
    wardName: s.wardName,
    seq: s.seq,
    layout: s.layout,
    nurses: s.nurses,
    patients: s.patients,
    positions: byKey(s.positions, (p) => p.targetId),
    openEvents: byKey(
      s.openEvents.filter((e) => !e.closedAt),
      (e) => e.id,
    ),
    lastVisits: byKey(s.lastVisits, (v) => v.emrPatientId),
    devices: byKey(s.devices, (d) => d.deviceId),
    monitoring: byKey(s.monitoring, (m) => m.emrPatientId),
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
