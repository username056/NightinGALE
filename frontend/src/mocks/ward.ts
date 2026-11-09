// 메모리 안의 가짜 서버. MSW 핸들러(REST)와 가짜 WebSocket 이 같은 상태를 본다.
// 상태를 바꾸면 실제 서버처럼 해당 봉투를 seq 를 올려 내보낸다.
import type {
  AuthNurse,
  DevDeviceRequest,
  DevEventRequest,
  DevMonitoringRequest,
  DevPatientRequest,
  DevProximityRequest,
  Draft,
  DraftConfirm,
  DraftUpdate,
  LoginRequest,
  LoginResponse,
  MonitoringChange,
  MonitoringReason,
  Patient,
  PendingItem,
  PendingList,
  Position,
  PositionState,
  SafetyEvent,
  UwbRangePayload,
  WardLayout,
  WardSnapshot,
} from '../api/types.ts'
import { TOKEN_EXPIRED_CLOSE_CODE } from '../api/auth.ts'
import { pointInPolygon } from '../lib/geometry.ts'
import type { MessagePayloads, MessageType } from '../realtime/envelope.ts'
import { mockLayout } from './layout.ts'
import type { Frame } from './replay.ts'
import { createSeed, type MockData } from './seed.ts'

export type Conflict = { conflict: Draft }

/** 실험실 모드의 환자(박OO, 실험 태그를 단 환자. 서버 EMR P-0002 와 같은 사람·병실·침상) */
export const LAB_PATIENT_ID = 'p-park'

/** 실제 서버의 safety.event payload 중 실험실 모드가 쓰는 것(backend SafetyEventPayload) */
export interface ServerEvent {
  id: string
  kind: string
  status?: string
  result?: SafetyEvent['result']
  emrPatientId?: string | null
  closedAt?: string | null
}

/** "전달 안 됨"·수신 수는 서버가 정한다(계획서 6절). 목은 이 시간 뒤 2대 수신으로 바꾼다 */
const DELIVERY_DELAY_MS = 1500
/** 구술 → 초안 생성(LLM)에 걸리는 시간 흉내 */
const DRAFT_DELAY_MS = 800
const UNSURE_TEXT = '(확인 필요)'
/** 토큰 수명. 서버와 같은 13시간(근무조 12시간 + 교대 여유) */
const TOKEN_TTL_MS = 13 * 60 * 60 * 1000
/** 리셋은 서버 재시작처럼 끊는다(1012 Service Restart) */
const SERVICE_RESTART_CLOSE_CODE = 1012

export class MockWard {
  private data: MockData
  private seq = 0
  private nextId = 1
  /** 연결 → 서버 쪽에서 끊을 때 부를 함수 */
  private readonly listeners = new Map<(message: string) => void, (code: number) => void>()
  /** 발급한 토큰 → 만료 시각(ms)·간호사 */
  private readonly tokens = new Map<string, { expiresAt: number; nurse: AuthNurse }>()
  private readonly now: () => number
  private replayTimers: ReturnType<typeof setTimeout>[] = []
  private layout: WardLayout = mockLayout
  /** 실험실 모드에서 실제 위치를 받는 태그. 이 태그 말고는 지도에 위치를 두지 않는다 */
  private liveTagId: string | null = null
  /** 서버에서 그 태그에 연결된 환자(position.updated 의 emrPatientId). 이 환자의 경보만 옮겨 온다 */
  private serverPatientId: string | null = null
  /** 서버 경보 ID → 목 경보 ID */
  private readonly mirrored = new Map<string, string>()

  constructor(now: () => number = Date.now) {
    this.now = now
    this.data = createSeed(now())
  }

  get wardId() {
    return this.data.wardId
  }

  /**
   * 시나리오 리셋(시연 패널). 서버 재시작처럼 seq 를 0 으로 돌리고 연결을 모두 끊는다.
   * 클라이언트는 재연결하며 스냅샷부터 다시 맞춘다. 앞 시나리오의 예약 작업은 버린다(later)
   */
  reset() {
    this.data = createSeed(this.now())
    this.keepLiveOnly()
    this.seq = 0
    this.closeAll(SERVICE_RESTART_CLOSE_CODE)
  }

  /** 가짜 WebSocket 연결. 돌려준 함수로 끊는다. 서버 쪽에서 끊으면 onClose(닫기 코드)를 부른다 */
  connect(
    listener: (message: string) => void,
    onClose: (code: number) => void = () => {},
  ): () => void {
    this.listeners.set(listener, onClose)
    return () => this.listeners.delete(listener)
  }

  // ---- 로그인 토큰 (API-01, COM-02) ----

  /**
   * 토큰 확인. 서버의 local(permit-all)처럼 토큰이 없으면 통과(none), 있으면 검증한다.
   * 리셋해도 토큰은 그대로다(서버가 재시작해도 같은 키로 서명한 토큰은 유효하다)
   */
  checkToken(token: string | null): 'none' | 'valid' | 'invalid' {
    if (!token) return 'none'
    const issued = this.tokens.get(token)
    return issued && issued.expiresAt > this.now() ? 'valid' : 'invalid'
  }

  /** 시험용. 모든 토큰을 만료시키고 실시간 연결을 4401 로 끊는다(서버 WardSubscriber 와 같음) */
  expireTokens() {
    for (const issued of this.tokens.values()) issued.expiresAt = 0
    this.closeAll(TOKEN_EXPIRED_CLOSE_CODE)
  }

  private closeAll(code: number) {
    const closers = [...this.listeners.values()]
    this.listeners.clear()
    closers.forEach((close) => close(code))
  }

  // ---- 조회 ----

  snapshot(): WardSnapshot {
    const d = this.data
    const lastVisits = new Map<string, (typeof d.visits)[number]>()
    for (const v of d.visits) {
      const current = lastVisits.get(v.emrPatientId)
      if (!current || current.startedAt <= v.startedAt) lastVisits.set(v.emrPatientId, v)
    }
    return structuredClone({
      wardId: d.wardId,
      wardName: d.wardName,
      seq: this.seq,
      layout: this.layout,
      nurses: d.nurses,
      patients: d.patients,
      positions: d.positions,
      openEvents: d.events.filter((e) => !e.closedAt),
      lastVisits: [...lastVisits.values()],
      devices: d.devices,
      monitoring: d.monitoring,
    })
  }

  patients(): Patient[] {
    return structuredClone(this.data.patients)
  }

  pending(): PendingList {
    const d = this.data
    const items: PendingItem[] = []
    for (const e of d.events) {
      if (e.closedAt) continue
      items.push({
        kind: 'unconfirmed_event',
        id: `pending-${e.id}`,
        eventId: e.id,
        eventKind: e.kind,
        emrPatientId: e.emrPatientId,
        draftId: e.draftId,
        occurredAt: e.occurredAt,
      })
    }
    for (const dict of d.dictations) {
      items.push({
        kind: 'binding_needed',
        id: `pending-${dict.id}`,
        dictationId: dict.id,
        text: dict.text,
        nurseName: dict.nurseName,
        candidates: dict.candidates,
        createdAt: dict.createdAt,
      })
    }
    for (const draft of d.drafts) {
      if (draft.status === 'draft' && draft.source.kind === 'visit') {
        items.push({
          kind: 'draft_review',
          id: `pending-${draft.id}`,
          draftId: draft.id,
          emrPatientId: draft.emrPatientId,
          createdAt: this.visitStart(draft.source.id),
        })
      }
      if (draft.status === 'confirmed') {
        items.push({
          kind: 'uncopied_record',
          id: `pending-${draft.id}`,
          draftId: draft.id,
          emrPatientId: draft.emrPatientId,
          confirmedAt: draft.confirmedAt!,
        })
      }
    }
    return structuredClone({ items })
  }

  /** 로그인(API-01). 토큰은 목 전용 문자열이고 13시간 뒤 만료된다 */
  login(request: LoginRequest): LoginResponse | null {
    const account = this.data.accounts.find(
      (a) => a.loginId === request.loginId && a.password === request.password,
    )
    const nurse = account && this.data.nurses.find((n) => n.id === account.nurseId)
    if (!nurse) return null

    const expiresAt = this.now() + TOKEN_TTL_MS
    const token = `mock-token-${nurse.id}-${this.nextId++}`
    // 서버처럼 근무조를 빼면 현재 시각(Asia/Seoul 07~19시 DAY)으로 정한다
    const seoulHour = new Date(this.now() + 9 * 60 * 60 * 1000).getUTCHours()
    const phone = this.data.devices.find(
      (d) => d.kind === 'nurse_phone' && d.label === `${nurse.name} 폰`,
    )
    const me: AuthNurse = {
      staffId: nurse.id,
      name: nurse.name,
      role: 'NURSE',
      wardId: this.data.wardId,
      shift: request.shift ?? (seoulHour >= 7 && seoulHour < 19 ? 'DAY' : 'NIGHT'),
      phoneDeviceId: phone?.deviceId ?? null,
    }
    this.tokens.set(token, { expiresAt, nurse: me })
    return {
      accessToken: token,
      tokenType: 'Bearer',
      expiresAt: new Date(expiresAt).toISOString(),
      nurse: structuredClone(me),
    }
  }

  /** 내 정보(API-02). 유효한 토큰이 아니면 undefined */
  me(token: string | null): AuthNurse | undefined {
    if (this.checkToken(token) !== 'valid') return undefined
    return structuredClone(this.tokens.get(token!)!.nurse)
  }

  draft(id: string): Draft | undefined {
    const draft = this.findDraft(id)
    return draft && structuredClone(draft)
  }

  // ---- 변경 ----

  updateDraft(id: string, update: DraftUpdate): Draft | Conflict | undefined {
    const draft = this.findDraft(id)
    if (!draft) return undefined
    if (draft.version !== update.version || draft.status !== 'draft') {
      return { conflict: structuredClone(draft) }
    }
    Object.assign(draft, {
      focus: update.focus,
      data: update.data,
      action: update.action,
      response: update.response,
      version: draft.version + 1,
    })
    return structuredClone(draft)
  }

  confirmDraft(id: string, body: DraftConfirm): Draft | Conflict | undefined {
    const draft = this.findDraft(id)
    if (!draft) return undefined
    if (draft.version !== body.version || draft.status !== 'draft') {
      return { conflict: structuredClone(draft) }
    }
    const nurse = this.data.nurses.find((n) => n.id === body.confirmedBy)
    Object.assign(draft, {
      status: 'confirmed',
      version: draft.version + 1,
      confirmedBy: nurse?.name ?? body.confirmedBy,
      confirmedAt: this.iso(),
      fallCheckResult: body.fallCheckResult ?? draft.fallCheckResult,
    })

    // 경보 처리 기록을 확정하면 경보가 닫힌다(차팅 계획서 경보 상태 흐름).
    if (draft.source.kind === 'event') {
      const event = this.data.events.find((e) => e.id === draft.source.id)
      if (event && !event.closedAt) {
        event.status = 'closed'
        event.closedAt = this.iso()
        this.emit('safety.event.updated', structuredClone(event))
      }
    }
    this.emit('pending.changed', {})
    return structuredClone(draft)
  }

  markCopied(id: string): Draft | undefined {
    const draft = this.findDraft(id)
    if (!draft || draft.status === 'draft') return undefined
    draft.status = 'copied'
    draft.copiedAt = this.iso()
    this.emit('pending.changed', {})
    return structuredClone(draft)
  }

  /**
   * 확인 필요 구술에 환자를 정한다. 구술은 바로 미처리에서 빠지고, 초안은 LLM 처럼
   * 잠시 뒤 charting.draft.ready 로 도착한다. 후보에 없는 환자면 false
   */
  resolveDictation(dictationId: string, emrPatientId: string): boolean {
    const index = this.data.dictations.findIndex((d) => d.id === dictationId)
    const dictation = this.data.dictations[index]
    const patient = this.data.patients.find((p) => p.emrPatientId === emrPatientId)
    if (!dictation || !patient) return false
    if (!dictation.candidates.some((c) => c.emrPatientId === emrPatientId)) return false

    this.data.dictations.splice(index, 1)
    this.emit('pending.changed', {})

    this.later(() => {
      const visit = [...this.data.visits].reverse().find((v) => v.emrPatientId === emrPatientId)
      const draft: Draft = {
        id: this.id('dr'),
        version: 1,
        status: 'draft',
        source: { kind: 'visit', id: visit?.id ?? this.id('v') },
        emrPatientId,
        focus: '(확인 필요)',
        data: `${patient.roomLabel} ${patient.bedLabel}.`,
        action: dictation.text,
        response: '(확인 필요)',
        dictation: dictation.text,
        generatedBy: 'fallback',
        fallCheckResult: null,
        confirmedBy: null,
        confirmedAt: null,
        copiedAt: null,
      }
      this.data.drafts.push(draft)
      this.emit('charting.draft.ready', { draftId: draft.id, emrPatientId })
    }, DRAFT_DELAY_MS)
    return true
  }

  /** 개발용 경보 생성. 잠시 뒤 폰 2대 수신으로 바뀐다 */
  createEvent(request: DevEventRequest): SafetyEvent | undefined {
    const patient = this.data.patients.find((p) => p.emrPatientId === request.emrPatientId)
    if (!patient) return undefined
    const position = this.data.positions.find((p) => p.emrPatientId === patient.emrPatientId)
    const event: SafetyEvent = {
      id: this.id('ev'),
      kind: request.kind,
      status: 'open',
      result: null,
      emrPatientId: patient.emrPatientId,
      occurredAt: this.iso(),
      zoneId: position?.zoneId ?? patient.zoneId,
      roomLabel: patient.roomLabel,
      bedLabel: patient.bedLabel,
      evidence: EVIDENCE[request.kind],
      receivedCount: 0,
      deliveryFailed: false,
      arrivedBy: null,
      arrivedAt: null,
      closedAt: null,
      draftId: null,
    }
    this.data.events.push(event)
    this.emit('safety.event.created', structuredClone(event))

    // 서버가 정한 시간 안에 받은 폰 수를 알린다. 0대면 "전달 안 됨"
    this.later(() => {
      if (event.closedAt) return
      if (request.deliver === false) event.deliveryFailed = true
      else event.receivedCount = 2
      this.emit('safety.event.updated', structuredClone(event))
    }, DELIVERY_DELAY_MS)
    return structuredClone(event)
  }

  /** 개발용 근접 주입. 방문을 시작하고, 열린 경보가 있으면 도착으로 남긴다 */
  proximity(request: DevProximityRequest): boolean {
    const nurse = this.data.nurses.find((n) => n.id === request.nurseId)
    const patient = this.data.patients.find((p) => p.emrPatientId === request.emrPatientId)
    if (!nurse || !patient) return false

    const visit = {
      id: this.id('v'),
      emrPatientId: patient.emrPatientId,
      nurseName: nurse.name,
      startedAt: this.iso(),
      endedAt: null,
      method: 'replay' as const,
    }
    this.data.visits.push(visit)
    this.emit('visit.changed', structuredClone(visit))

    for (const event of this.data.events) {
      if (event.emrPatientId !== patient.emrPatientId || event.closedAt || event.arrivedAt) continue
      event.arrivedBy = nurse.name
      event.arrivedAt = visit.startedAt
      this.emit('safety.event.updated', structuredClone(event))
      this.later(
        () => this.draftForEvent(event, patient.roomLabel, patient.bedLabel),
        DRAFT_DELAY_MS,
      )
    }
    return true
  }

  /** 개발용 감시 상태 바꾸기. 이유가 null 이면 감시 중으로 되돌린다 */
  setMonitoring({ emrPatientId, reason }: DevMonitoringRequest): boolean {
    if (!this.data.patients.some((p) => p.emrPatientId === emrPatientId)) return false
    this.updateMonitoring(emrPatientId, reason)
    return true
  }

  /** 개발용 장치 상태 바꾸기. 끊으면 마지막 수신 시각은 그대로 둔다 */
  setDevice({ deviceId, online, battery }: DevDeviceRequest): boolean {
    const device = this.data.devices.find((d) => d.deviceId === deviceId)
    if (!device) return false
    device.online = online
    if (battery !== undefined) device.battery = battery
    if (online) device.lastSeenAt = this.iso()
    this.emit('device.status', structuredClone(device))
    return true
  }

  /** 개발용 EMR 변경. 실제 서버처럼 내용 없이 patient.changed 만 보낸다 */
  changePatient({ emrPatientId, ...change }: DevPatientRequest): boolean {
    const patient = this.data.patients.find((p) => p.emrPatientId === emrPatientId)
    if (!patient) return false
    Object.assign(patient, change)
    const reason = change.bedLabel !== undefined ? 'bed' : 'fall_risk'
    this.emit('patient.changed', { emrPatientIds: [emrPatientId], reason })
    return true
  }

  /** 상태가 실제로 바뀔 때만 monitoring.changed 를 보낸다 */
  private updateMonitoring(emrPatientId: string, reason: MonitoringReason | null) {
    const status = reason ? 'not_monitoring' : 'monitoring'
    const current = this.data.monitoring.find((m) => m.emrPatientId === emrPatientId)
    if (current && current.status === status && current.reason === reason) return
    const next: MonitoringChange = { emrPatientId, status, reason, since: this.iso() }
    this.data.monitoring = [
      ...this.data.monitoring.filter((m) => m.emrPatientId !== emrPatientId),
      next,
    ]
    this.emit('monitoring.changed', structuredClone(next))
  }

  /** 도착한 간호사가 구술을 마쳤다고 치고 경보 처리 기록 초안을 만든다(차팅 시나리오 4~5단계) */
  private draftForEvent(event: SafetyEvent, roomLabel: string, bedLabel: string) {
    if (event.closedAt || event.draftId) return
    const isFall = event.kind === 'fall' || event.kind === 'fall_suspected'
    const draft: Draft = {
      id: this.id('dr'),
      version: 1,
      status: 'draft',
      source: { kind: 'event', id: event.id },
      emrPatientId: event.emrPatientId,
      focus: isFall ? '낙상 위험' : '이탈 위험',
      data: `${roomLabel} ${bedLabel}. ${event.evidence}로 경보 발생.`,
      action: isFall ? '침상 옆 바닥에 앉아 있는 환자 확인, 침상으로 이동 도움.' : UNSURE_TEXT,
      response: UNSURE_TEXT,
      dictation: isFall
        ? '침대 옆에 앉아 계셨음, 외상 없음, 침상으로 옮겨 드림'
        : '출입문 앞에서 만나 병실로 모셔 옴',
      generatedBy: 'llm',
      fallCheckResult: isFall ? 'sat_down' : null,
      confirmedBy: null,
      confirmedAt: null,
      copiedAt: null,
    }
    this.data.drafts.push(draft)
    event.draftId = draft.id
    this.emit('safety.event.updated', structuredClone(event))
    this.emit('charting.draft.ready', { draftId: draft.id, emrPatientId: event.emrPatientId })
  }

  /**
   * 위치 재생. tagId 를 단 환자의 position.updated 를 frames 시각대로 보낸다(replay: true).
   * loop 면 끝난 뒤 pauseMs 쉬고 처음부터 다시 한다
   */
  startReplay(frames: Frame[], tagId: string, { loop = false, pauseMs = 4000 } = {}) {
    this.stopReplay()
    const emrPatientId = this.data.patients.find((p) => p.tagId === tagId)?.emrPatientId ?? null

    const run = () => {
      // 앞 회차 타이머는 모두 끝났다
      this.replayTimers = []
      const startedAt = this.now()
      for (const frame of frames) {
        const timer = setTimeout(
          () => this.applyFrame(frame, tagId, emrPatientId, startedAt),
          frame.atMs,
        )
        this.replayTimers.push(timer)
      }
      if (loop) this.replayTimers.push(setTimeout(run, (frames.at(-1)?.atMs ?? 0) + pauseMs))
    }
    run()
  }

  stopReplay() {
    this.replayTimers.forEach(clearTimeout)
    this.replayTimers = []
  }

  // ---- 실험실 모드 (기본, ?lab=0 이면 재생) ----

  /** 실험실 모드인지 */
  get labActive(): boolean {
    return this.liveTagId !== null
  }

  /**
   * 실험실 도면으로 바꾸고 환자를 실험 태그를 단 박OO 한 명으로 줄인다(305호 1번 침상). 다른 환자의 시드 위치·방문·초안·구술·
   * 장치는 지운다. 재생과 같이 쓰지 않는다. 리셋해도 유지한다
   */
  useLab(layout: WardLayout, tagId: string) {
    this.stopReplay()
    this.layout = layout
    this.liveTagId = tagId
    this.keepLiveOnly()
  }

  private keepLiveOnly() {
    const tagId = this.liveTagId
    if (!tagId) return
    const d = this.data
    const patient: Patient = {
      emrPatientId: LAB_PATIENT_ID,
      name: '박OO',
      zoneId: 'room-101',
      roomLabel: '305호',
      bedLabel: '1번 침상',
      fallHighRisk: true,
      tagId,
    }
    d.patients = [patient]
    d.positions = [
      {
        targetId: tagId,
        targetKind: 'patient_tag',
        emrPatientId: patient.emrPatientId,
        x: null,
        y: null,
        zoneId: patient.zoneId,
        state: 'unknown',
        measuredAt: this.iso(),
        replay: false,
      },
    ]
    d.events = []
    d.visits = []
    d.drafts = []
    d.dictations = []
    d.monitoring = [
      { emrPatientId: patient.emrPatientId, status: 'monitoring', reason: null, since: this.iso() },
    ]
    const anchors = (this.layout.signalAnchors ?? []).map((a) => a.id)
    d.devices = [
      ...anchors.map((id) => ({
        deviceId: `anchor-${id}`,
        kind: 'anchor' as const,
        label: `앵커 ${id}`,
        online: true,
        battery: null,
        lastSeenAt: this.iso(),
      })),
      ...d.devices.filter((x) => x.kind === 'nurse_phone'),
      {
        deviceId: tagId,
        kind: 'patient_tag',
        label: '박OO 태그',
        online: true,
        battery: 80,
        lastSeenAt: this.iso(),
      },
    ]
  }

  /** 실제 측정 위치(지도 좌표). 구역은 좌표가 든 구역, 없거나 위치 미상이면 마지막 구역 */
  pushLivePosition(
    tagId: string,
    m: { x: number | null; y: number | null; state: PositionState; measuredAt: string },
    serverPatientId?: string | null,
  ) {
    if (serverPatientId !== undefined && serverPatientId !== null) {
      this.serverPatientId = serverPatientId
    }
    const patient = this.data.patients.find((p) => p.tagId === tagId)
    const last = this.data.positions.find((p) => p.targetId === tagId)
    const at = m.x !== null && m.y !== null ? { x: m.x, y: m.y } : null
    const zone = at ? this.layout.zones.find((z) => pointInPolygon(at, z.polygon)) : undefined
    const unknown = m.state === 'unknown' || !at
    this.setPosition({
      targetId: tagId,
      targetKind: 'patient_tag',
      emrPatientId: patient?.emrPatientId ?? null,
      x: unknown ? null : m.x,
      y: unknown ? null : m.y,
      zoneId: zone?.id ?? last?.zoneId ?? patient?.zoneId ?? null,
      state: unknown ? 'unknown' : m.state,
      measuredAt: m.measuredAt,
      replay: false,
    })
  }

  private applyFrame(frame: Frame, tagId: string, emrPatientId: string | null, startedAt: number) {
    this.setPosition({
      targetId: tagId,
      targetKind: 'patient_tag',
      emrPatientId,
      x: frame.x,
      y: frame.y,
      zoneId: frame.zoneId,
      state: frame.state,
      measuredAt: new Date(startedAt + frame.measuredAtMs).toISOString(),
      replay: true,
    })
  }

  private setPosition(position: Position) {
    const index = this.data.positions.findIndex((p) => p.targetId === position.targetId)
    if (index >= 0) this.data.positions[index] = position
    else this.data.positions.push(position)
    this.emit('position.updated', structuredClone(position))
    // 실제로는 서버가 판정한다(POS-07). 목은 위치 미상 구간을 감시 안 됨으로 본다
    if (position.emrPatientId) {
      this.updateMonitoring(
        position.emrPatientId,
        position.state === 'unknown' ? 'position_unknown' : null,
      )
    }
  }

  /** 실험실 모드: ng-relay 가 넘겨준 서버의 uwb.range 를 그대로 보낸다(앵커 신호 상태) */
  pushUwbRange(payload: UwbRangePayload) {
    this.emit('uwb.range', payload)
  }

  /**
   * 실험실 모드: 실제 서버의 낙상 경보를 목의 실험 태그 환자 경보로 옮긴다(지도 마커가 경보 모양이 된다).
   * 서버에서 그 태그에 연결된 환자의 경보, 또는 환자 미확인(null) 경보만 옮긴다. 아직 연결 환자를 모르면 낙상 경보를 모두 옮긴다.
   * 서버에서 닫히면(closedAt) 목 경보도 닫는다
   */
  mirrorServerEvent(tagId: string, event: ServerEvent) {
    if (event.kind !== 'fall' && event.kind !== 'fall_suspected') return
    if (event.emrPatientId && this.serverPatientId && event.emrPatientId !== this.serverPatientId) {
      return
    }
    const patient = this.data.patients.find((p) => p.tagId === tagId)
    if (!patient) return
    const mockId = this.mirrored.get(event.id)
    const current = mockId ? this.data.events.find((e) => e.id === mockId) : undefined
    if (!current) {
      if (event.closedAt) return
      const created = this.createEvent({ kind: event.kind, emrPatientId: patient.emrPatientId })
      if (!created) return
      this.mirrored.set(event.id, created.id)
      // 목 예시 근거(mmWave)가 아니라 실제 판정 근거. 서버 경보는 태그 가속도(낙상 AI)로 난다
      const mock = this.data.events.find((e) => e.id === created.id)
      if (mock) {
        mock.evidence = '태그 가속도 낙상 판정(서버)'
        this.emit('safety.event.updated', structuredClone(mock))
      }
      return
    }
    if (current.closedAt) return
    if (event.status === 'confirmed' || event.status === 'closed') current.status = event.status
    if (event.result !== undefined) current.result = event.result
    if (event.closedAt) {
      current.status = 'closed'
      current.closedAt = this.iso()
    }
    this.emit('safety.event.updated', structuredClone(current))
  }

  /** 테스트·시연 패널이 임의 봉투를 보낼 때 */
  emit<T extends MessageType>(type: T, payload: MessagePayloads[T]) {
    this.seq += 1
    const message = JSON.stringify({ type, seq: this.seq, ts: this.iso(), payload })
    for (const listener of this.listeners.keys()) listener(message)
  }

  /** 잠시 뒤 할 일. 그 사이 리셋했으면 버린다 */
  private later(task: () => void, ms: number) {
    const data = this.data
    setTimeout(() => {
      if (this.data === data) task()
    }, ms)
  }

  private findDraft(id: string) {
    return this.data.drafts.find((d) => d.id === id)
  }

  private visitStart(visitId: string) {
    return this.data.visits.find((v) => v.id === visitId)?.startedAt ?? this.iso()
  }

  private iso() {
    return new Date(this.now()).toISOString()
  }

  private id(prefix: string) {
    return `${prefix}-mock-${this.nextId++}`
  }
}

const EVIDENCE: Record<SafetyEvent['kind'], string> = {
  fall: 'mmWave 바닥 체류 감지',
  fall_suspected: 'mmWave 자세 급변 + 바닥 체류',
  exit_approach: '출입문 3m 안 접근',
  pattern_change: '야간 이동 3회 → 9회 (3일째)',
}
