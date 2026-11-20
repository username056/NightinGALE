// 메모리 안의 가짜 서버. MSW 핸들러(REST)와 가짜 WebSocket 이 같은 상태를 본다.
// 상태를 바꾸면 실제 서버처럼 해당 봉투를 seq 를 올려 내보낸다.
import type {
  AlertConfirmResult,
  AlertPage,
  AlertStatus,
  AlertSummary,
  AlertType,
  AuthNurse,
  ConfirmResult,
  DevDeviceRequest,
  DevEventRequest,
  DevMonitoringRequest,
  DevPatientRequest,
  DevPatternRequest,
  DevProximityRequest,
  Draft,
  DraftConfirm,
  DraftConfirmResult,
  DraftCopyResult,
  DraftFieldsUpdate,
  DraftUpdateResult,
  LoginRequest,
  LoginResponse,
  MonitoringChange,
  MonitoringReason,
  Patient,
  PatternFinding,
  PendingItem,
  PendingList,
  Position,
  SafetyEvent,
  WardLayout,
  WardSnapshot,
} from '../api/types.ts'
import { TOKEN_EXPIRED_CLOSE_CODE } from '../api/auth.ts'
import { seoulDate } from '../lib/time.ts'
import type { MessagePayloads, MessageType } from '../realtime/envelope.ts'
import { mockLayout } from './layout.ts'
import type { Frame } from './replay.ts'
import { patternSummary } from './patternSummary.ts'
import { copyTextOf, mockDraft, publicDraft, setFieldValues, type MockDraft } from './drafts.ts'
import { createSeed, type MockData } from './seed.ts'

/** 서버 ProblemDetail 로 돌려줄 오류. code 는 서버 ErrorCode 이름 */
export type MockError = {
  error: { status: number; code: string; detail: string; details?: Record<string, unknown> }
}

const draftError = (status: number, code: string, detail: string): MockError => ({
  error: { status, code, detail },
})
const DRAFT_NOT_FOUND = draftError(404, 'CHARTING_DRAFT_NOT_FOUND', '초안을 찾을 수 없습니다.')
const versionConflict = (expectedVersion: number, currentVersion: number): MockError => ({
  error: {
    status: 409,
    code: 'CHARTING_DRAFT_VERSION_CONFLICT',
    detail: '초안이 다른 요청에서 수정되었습니다. 최신 초안을 다시 조회하세요.',
    details: { expectedVersion, currentVersion },
  },
})

export const isMockError = (value: unknown): value is MockError =>
  typeof value === 'object' && value !== null && 'error' in value

/** 구술 → 초안 생성(LLM)에 걸리는 시간 흉내 */
const DRAFT_DELAY_MS = 800
/** 확정 → 전송 시작, 전송 시작 → 결과 각각에 걸리는 시간 흉내 */
const SEND_DELAY_MS = 400
/** 토큰 수명. 서버와 같은 13시간(근무조 12시간 + 교대 여유) */
const TOKEN_TTL_MS = 13 * 60 * 60 * 1000
/** 리셋은 서버 재시작처럼 끊는다(1012 Service Restart) */
const SERVICE_RESTART_CLOSE_CODE = 1012

export class MockWard {
  private data: MockData
  private seq = 0
  private nextId = 1
  /** findingId → 받은 날(서울). 시드 판정은 없으므로 회복이 아니면 상관없다 */
  private patternReceivedOn = new Map<string, string>()
  /** 연결 → 서버 쪽에서 끊을 때 부를 함수 */
  private readonly listeners = new Map<(message: string) => void, (code: number) => void>()
  /** 발급한 토큰 → 만료 시각(ms)·간호사 */
  private readonly tokens = new Map<string, { expiresAt: number; nurse: AuthNurse }>()
  private readonly now: () => number
  private replayTimers: ReturnType<typeof setTimeout>[] = []
  private readonly layout: WardLayout = mockLayout
  /** 확정한 초안의 EMR 자동 전송 결과. 시험에서 실패(SEND_FAILED)·불명(SEND_UNKNOWN)을 낼 때 바꾼다 */
  emrSend: 'ok' | 'fail' | 'unknown' = 'ok'
  /** 시험용. EMR 장애로 환자 명단이 오래됐다고 스냅샷에 싣는다 */
  emrStale = false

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
    this.patternReceivedOn.clear()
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

  /** GET /api/alerts: 만든 경보 전부를 서버 이력 모양으로, 최신순 */
  alertPage(size: number, emrPatientId?: string | null): AlertPage {
    const type: Record<SafetyEvent['kind'], AlertType> = {
      fall: 'FALL',
      fall_suspected: 'FALL_SUSPECT',
      exit_approach: 'EXIT_APPROACH',
      pattern_change: 'BEHAVIOR',
    }
    const all = this.data.events
      .filter((e) => !emrPatientId || e.emrPatientId === emrPatientId)
      .sort((a, b) => b.occurredAt.localeCompare(a.occurredAt))
    const items: AlertSummary[] = all.slice(0, size).map((e) => ({
      alertId: e.id,
      type: type[e.kind],
      status: e.status.toUpperCase() as AlertStatus,
      result: e.result,
      emrPatientId: e.emrPatientId,
      tagId: e.tagId ?? null,
      roomName: e.roomLabel,
      bedNo: e.bedNo,
      fallHighRisk: null,
      source: 'AUTO',
      occurredAt: e.occurredAt,
      arrivedAt: e.arrivedAt,
      arrivedBy: e.arrivedBy,
      confirmedAt: e.closedAt,
      confirmedBy: null,
      closedAt: e.closedAt,
      confirmedOnSite: e.confirmedOnSite ?? null,
    }))
    return {
      items,
      page: 0,
      size,
      totalElements: all.length,
      totalPages: Math.max(1, Math.ceil(all.length / size)),
    }
  }

  snapshot(): WardSnapshot {
    const d = this.data
    const today = seoulDate(this.iso())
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
      // 서버 PatternStates 처럼 환자 ID·항목 순, 회복은 오늘 받은 것만
      patterns: d.patterns
        .filter((f) => f.level !== 'recovered' || this.patternReceivedOn.get(f.findingId) === today)
        .sort(
          (a, b) => a.emrPatientId.localeCompare(b.emrPatientId) || a.item.localeCompare(b.item),
        ),
      emrStale: this.emrStale,
      emrFetchedAt: this.iso(),
    })
  }

  patients(): Patient[] {
    return structuredClone(this.data.patients)
  }

  pending(): PendingList {
    const d = this.data
    const items: PendingItem[] = []
    // 서버 PendingService 순서: 확인 전 경보 → 환자 미정 → 검토 대기 → 복사 필요
    for (const e of d.events) {
      // 서버처럼 간호사가 도착한 낙상 경보는 대응 중이라 뺀다(후속 기록 초안이 검토 대기로 온다)
      const fallArrived = (e.kind === 'fall' || e.kind === 'fall_suspected') && e.arrivedAt !== null
      if (e.status !== 'open' || fallArrived) continue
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
        nurseName: dict.staffId,
        candidates: dict.candidates,
        createdAt: dict.createdAt,
      })
    }
    const matched = d.drafts.filter((r) => r.patientMatch.status === 'MATCHED')
    for (const draft of matched) {
      if (draft.status !== 'DRAFT') continue
      items.push({
        kind: 'draft_review',
        id: `draft:${draft.draftId}`,
        draftId: draft.draftId,
        emrPatientId: draft.patientMatch.patientId!,
        staffId: draft.staffId,
        createdAt: draft.createdAt,
      })
    }
    for (const draft of matched) {
      if (draft.status !== 'SEND_FAILED') continue
      items.push({
        kind: 'uncopied_record',
        id: `uncopied:${draft.draftId}`,
        draftId: draft.draftId,
        emrPatientId: draft.patientMatch.patientId!,
        staffId: draft.staffId,
        confirmedAt: draft.confirmedAt!,
      })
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

  /** 요청한 간호사 사번. 토큰이 없으면(permit-all) 시드 첫 간호사 */
  staffIdOf(token: string | null): string {
    return this.me(token)?.staffId ?? this.data.nurses[0].id
  }

  draft(id: string): Draft | undefined {
    const draft = this.findDraft(id)
    return draft && publicDraft(draft)
  }

  // ---- 변경 ----

  /** 간호사 작성본 임시 저장(PATCH /api/drafts/{id}/fields). 백엔드 DraftService.updateFields 와 같은 검사 */
  updateDraftFields(id: string, update: DraftFieldsUpdate): DraftUpdateResult | MockError {
    const draft = this.findDraft(id)
    if (!draft) return DRAFT_NOT_FOUND
    if (draft.status !== 'DRAFT')
      return draftError(409, 'CHARTING_DRAFT_NOT_EDITABLE', '확정 전 초안만 고칠 수 있습니다.')
    if (draft.version !== update.version) return versionConflict(update.version, draft.version)
    const unknown = update.fields.find((f) => !draft.fields.some((d) => d.fieldKey === f.fieldKey))
    if (unknown)
      return draftError(400, 'CHARTING_DRAFT_FIELD_UNKNOWN', '차팅 양식에 없는 필드입니다.')
    setFieldValues(draft, update.fields)
    draft.version += 1
    return {
      draftId: draft.draftId,
      version: draft.version,
      status: draft.status,
      updatedAt: this.iso(),
    }
  }

  /**
   * 확정(POST /api/drafts/{id}/confirm). 확정자는 토큰의 간호사다. 낙상 후속 기록이면 연결 경보(alertId)를 낙상 맞음(FALL)으로
   * 닫는다(OPEN 이어도 됨, 낙상 아님이면 409). 확정 뒤 잠시 있다 EMR 자동 전송 결과(emrSend)로 바뀐다
   */
  confirmDraft(id: string, body: DraftConfirm, staffId: string): DraftConfirmResult | MockError {
    const draft = this.findDraft(id)
    if (!draft) return DRAFT_NOT_FOUND
    if (draft.status !== 'DRAFT')
      return draftError(409, 'CHARTING_DRAFT_NOT_CONFIRMABLE', '이미 확정한 초안입니다.')
    if (draft.version !== body.version) return versionConflict(body.version, draft.version)
    if (draft.patientMatch.status !== 'MATCHED') {
      return draftError(
        409,
        'CHARTING_DRAFT_PATIENT_REQUIRED',
        '환자를 먼저 정해야 확정할 수 있습니다.',
      )
    }
    const missing = draft.fields.find((f) => f.required && !f.value?.trim())
    if (missing)
      return draftError(
        400,
        'CHARTING_DRAFT_REQUIRED_FIELD_MISSING',
        `${missing.label}을(를) 채워야 확정할 수 있습니다.`,
      )

    const alert =
      draft.templateType === 'FALL_FOLLOWUP'
        ? this.data.events.find((e) => e.id === draft.alertId)
        : undefined
    if (draft.templateType === 'FALL_FOLLOWUP') {
      if (!alert) return draftError(404, 'ALERT_NOT_FOUND', '경보를 찾을 수 없습니다.')
      if (alert.result === 'NOT_FALL')
        return draftError(
          409,
          'CHARTING_ALERT_NOT_FALL',
          '낙상 아님으로 확인된 경보에는 낙상 후처리 기록을 남길 수 없습니다.',
        )
    }

    draft.status = 'CONFIRMED'
    draft.version += 1
    draft.confirmedBy = staffId
    draft.confirmedAt = this.iso()
    if (alert && alert.status !== 'closed') {
      alert.status = 'closed'
      alert.result = 'FALL'
      alert.closedAt = this.iso()
      this.emit('safety.event.updated', structuredClone(alert))
    }
    this.emit('pending.changed', {})

    // EMR 자동 전송. 서버처럼 CONFIRMED → SENDING → SENT(또는 실패)
    this.later(() => {
      if (draft.status !== 'CONFIRMED') return
      draft.status = 'SENDING'
      this.later(() => this.finishSend(draft), SEND_DELAY_MS)
    }, SEND_DELAY_MS)
    return {
      draftId: draft.draftId,
      status: draft.status,
      confirmedAt: draft.confirmedAt,
      confirmedBy: staffId,
    }
  }

  /** 확정 전 초안 폐기(POST /api/drafts/{id}/discard). 초안만 지우고 경보는 그대로 둔다 */
  discardDraft(id: string, version: number): { draftId: string; discardedAt: string } | MockError {
    const draft = this.findDraft(id)
    if (!draft) return DRAFT_NOT_FOUND
    if (draft.status !== 'DRAFT')
      return draftError(409, 'CHARTING_DRAFT_NOT_EDITABLE', '확정 전 초안만 바꿀 수 있습니다.')
    if (draft.version !== version) return versionConflict(version, draft.version)
    this.data.drafts = this.data.drafts.filter((d) => d.draftId !== id)
    this.emit('pending.changed', {})
    return { draftId: id, discardedAt: this.iso() }
  }

  /**
   * 경보 현장 확인(POST /api/alerts/{id}/confirm). FALL 은 확인됨, NOT_FALL 은 바로 종료하고 서버처럼 그 경보의 후속 초안을
   * 함께 폐기한다. 같은 결과 재요청은 그대로, 다른 결과면 409 ALERT_NOT_OPEN
   */
  confirmAlert(id: string, result: ConfirmResult, staffId: string): AlertConfirmResult | MockError {
    const event = this.data.events.find((e) => e.id === id)
    if (!event) return draftError(404, 'ALERT_NOT_FOUND', '경보를 찾을 수 없습니다.')
    if (event.status === 'open' && !event.result) {
      const now = this.iso()
      event.result = result
      event.status = result === 'NOT_FALL' ? 'closed' : 'confirmed'
      if (result === 'NOT_FALL') {
        event.closedAt = now
        const before = this.data.drafts.length
        this.data.drafts = this.data.drafts.filter(
          (d) => !(d.alertId === id && d.templateType === 'FALL_FOLLOWUP' && d.status === 'DRAFT'),
        )
        if (this.data.drafts.length !== before) this.emit('pending.changed', {})
      }
      this.emit('safety.event.updated', structuredClone(event))
    } else if (event.result !== result) {
      return draftError(409, 'ALERT_NOT_OPEN', '열린 경보가 아니라 바꿀 수 없습니다.')
    }
    return {
      alertId: event.id,
      status:
        event.status === 'open' ? 'OPEN' : event.status === 'confirmed' ? 'CONFIRMED' : 'CLOSED',
      result: event.result,
      confirmedAt: event.closedAt,
      confirmedBy: staffId,
      closedAt: event.closedAt,
      confirmedOnSite: null,
    }
  }

  /** SEND_FAILED 초안을 직접 붙여 넣었다(POST /api/drafts/{id}/copied). 다시 불러도 같다 */
  markCopied(id: string, staffId: string): DraftCopyResult | MockError {
    const draft = this.findDraft(id)
    if (!draft) return DRAFT_NOT_FOUND
    if (draft.status === 'SENT')
      return draftError(409, 'CHARTING_DRAFT_ALREADY_SENT', '이미 EMR 에 저장된 기록입니다.')
    if (draft.status !== 'SEND_FAILED' && draft.status !== 'COPIED') {
      return draftError(
        409,
        'CHARTING_DRAFT_NOT_COPYABLE',
        '전송 실패한 기록만 복사로 처리할 수 있습니다.',
      )
    }
    if (draft.status === 'SEND_FAILED') {
      draft.status = 'COPIED'
      draft.copiedAt = this.iso()
      draft.copiedBy = staffId
      draft.copyText = copyTextOf(draft.status, draft.fields)
      this.emit('pending.changed', {})
    }
    return {
      draftId: draft.draftId,
      status: draft.status,
      copiedAt: draft.copiedAt!,
      copiedBy: draft.copiedBy!,
    }
  }

  /** 저장 여부를 모르는 초안을 다시 보낸다(POST /api/drafts/{id}/resend, 202) */
  resendDraft(id: string): MockError | null {
    const draft = this.findDraft(id)
    if (!draft) return DRAFT_NOT_FOUND
    if (draft.status === 'SENT')
      return draftError(409, 'CHARTING_DRAFT_ALREADY_SENT', '이미 EMR 에 저장된 기록입니다.')
    if (draft.status === 'SENDING')
      return draftError(409, 'CHARTING_DRAFT_SENDING', 'EMR 로 보내는 중입니다.')
    if (draft.status !== 'SEND_UNKNOWN')
      return draftError(409, 'CHARTING_DRAFT_NOT_RESENDABLE', '다시 보낼 수 없는 상태입니다.')
    draft.status = 'SENDING'
    this.later(() => this.finishSend(draft), SEND_DELAY_MS)
    return null
  }

  private finishSend(draft: MockDraft) {
    if (draft.status !== 'SENDING') return
    draft.status =
      this.emrSend === 'ok' ? 'SENT' : this.emrSend === 'fail' ? 'SEND_FAILED' : 'SEND_UNKNOWN'
    draft.copyText = copyTextOf(draft.status, draft.fields)
    this.emit('pending.changed', {})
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
      const draft = mockDraft({
        draftId: this.id('dr'),
        staffId: dictation.staffId,
        patientId: emrPatientId,
        templateType: 'ROUNDING',
        createdAt: this.iso(),
        utterances: [['NURSE', dictation.text]],
        ai: {
          focus: null,
          data: `${patient.roomLabel} ${patient.bedLabel}.`,
          action: dictation.text,
          response: null,
        },
      })
      this.data.drafts.push(draft)
      this.emit('charting.draft.ready', { draftId: draft.draftId, emrPatientId })
      this.emit('pending.changed', {})
    }, DRAFT_DELAY_MS)
    return true
  }

  /**
   * 개발용 경보 생성. 구역은 요청에 넣은 넘어진 곳(없으면 null), 근거는 패턴 변화(판정 summary)만 싣는다
   */
  createEvent(request: DevEventRequest): SafetyEvent | undefined {
    const patient = this.data.patients.find((p) => p.emrPatientId === request.emrPatientId)
    if (!patient) return undefined
    const event: SafetyEvent = {
      id: this.id('ev'),
      kind: request.kind,
      status: 'open',
      result: null,
      emrPatientId: patient.emrPatientId,
      occurredAt: this.iso(),
      zoneId: request.zoneId ?? null,
      roomLabel: patient.roomLabel,
      bedNo: bedNoOf(patient.bedLabel),
      evidence: request.kind === 'pattern_change' ? PATTERN_EVIDENCE : null,
      arrivedBy: null,
      arrivedAt: null,
      closedAt: null,
      draftId: null,
      confirmedOnSite: null,
    }
    this.data.events.push(event)
    this.emit('safety.event.created', structuredClone(event))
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
      // 서버처럼 이름 대신 사번을 싣는다
      event.arrivedBy = nurse.id
      event.arrivedAt = visit.startedAt
      this.emit('safety.event.updated', structuredClone(event))
      this.later(
        () => this.fieldCheck(event, nurse.id, patient.roomLabel, patient.bedLabel),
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

  /**
   * 개발용 판정 넣기(백엔드 DevPatternController 와 같은 규칙). 같은 환자·항목은 덮어쓰고 pattern.detected 를 보낸다.
   * 경보는 만들지 않는다. 없는 환자면 false
   */
  addPattern(request: DevPatternRequest): boolean {
    if (!this.data.patients.some((p) => p.emrPatientId === request.emrPatientId)) return false
    const today = seoulDate(this.iso())
    const baseline = request.baseline ?? null
    const finding: PatternFinding = {
      emrPatientId: request.emrPatientId,
      findingId: request.findingId || this.id('pf'),
      item: request.item,
      level: request.level,
      baseline,
      current: request.current,
      unit: request.unit,
      startedOn: request.startedOn,
      days: request.days,
      quality: request.quality ?? 'ok',
      judgedFor: request.judgedFor ?? today,
      summary: request.summary || patternSummary({ ...request, baseline }),
      replay: true,
    }
    this.data.patterns = [
      ...this.data.patterns.filter(
        (f) => f.emrPatientId !== finding.emrPatientId || f.item !== finding.item,
      ),
      finding,
    ]
    this.patternReceivedOn.set(finding.findingId, today)
    this.emit('pattern.detected', structuredClone(finding))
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

  /**
   * 도착한 간호사가 곁에서 구술했다고 친다(차팅 시나리오 4~5단계). 앱에는 낙상 맞음 버튼이 없어 낙상 경보는 OPEN(도착함)으로
   * 남고, 구술이 그 경보의 낙상 후속 기록 초안(alertId)으로 붙는다. 그 초안을 확정하면 경보가 낙상 맞음으로 닫힌다.
   * 이탈 접근은 목에서는 도착하면 닫고 라운딩 기록 초안을 만든다(서버의 이탈 접근 후속 흐름은 아직 보지 않음)
   */
  private fieldCheck(event: SafetyEvent, staffId: string, roomLabel: string, bedLabel: string) {
    const patientId = event.emrPatientId
    if (event.status !== 'open' || !patientId) return
    const isFall = event.kind === 'fall' || event.kind === 'fall_suspected'
    if (!isFall) {
      event.confirmedOnSite = true
      event.status = 'closed'
      event.closedAt = this.iso()
      this.emit('safety.event.updated', structuredClone(event))
    }

    const draft = mockDraft({
      draftId: this.id('dr'),
      staffId,
      patientId,
      templateType: isFall ? 'FALL_FOLLOWUP' : 'ROUNDING',
      alertId: isFall ? event.id : null,
      createdAt: this.iso(),
      utterances: [
        [
          'NURSE',
          isFall
            ? '침대 옆에 앉아 계셨음, 외상 없음, 침상으로 옮겨 드림'
            : '출입문 앞에서 만나 병실로 모셔 옴',
        ],
      ],
      ai: {
        // 서버처럼 낙상 후속 기록의 AI Focus 는 항상 "낙상"
        focus: isFall ? '낙상' : '이탈 위험',
        data: `${roomLabel} ${bedLabel}. ${isFall ? '낙상 의심' : '이탈 접근'} 경보 발생.`,
        action: isFall ? '침상 옆 바닥에 앉아 있는 환자 확인, 침상으로 이동 도움.' : null,
        response: null,
      },
    })
    this.data.drafts.push(draft)
    this.emit('charting.draft.ready', { draftId: draft.draftId, emrPatientId: patientId })
    this.emit('pending.changed', {})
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

  private findDraft(id: string): MockDraft | undefined {
    return this.data.drafts.find((d) => d.draftId === id)
  }

  private iso() {
    return new Date(this.now()).toISOString()
  }

  private id(prefix: string) {
    return `${prefix}-mock-${this.nextId++}`
  }
}

/** "2번 침상" → 2. 서버 경보는 침상 번호만 싣는다 */
function bedNoOf(bedLabel: string): number | null {
  const n = Number.parseInt(bedLabel, 10)
  return Number.isNaN(n) ? null : n
}

/** 패턴 변화 경보의 근거. 서버는 판정 summary 를 그대로 싣는다 */
const PATTERN_EVIDENCE = '보행 속도 0.92 → 0.71 m/s, 3일째'
