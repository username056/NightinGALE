// 백엔드 REST·WebSocket 계약의 타입. 백엔드 DTO 와 같은 모양으로 두고, 목(mocks/)도 이 모양을 그대로 낸다.
// 시각은 모두 UTC ISO-8601 문자열이다.

export type IsoTime = string
export type Coord = [x: number, y: number]

// ---- 도면 ----

export type ZoneKind = 'room' | 'corridor' | 'exit' | 'toilet'

export interface Zone {
  id: string
  kind: ZoneKind
  /** 화면 표시 이름. 예) 305호 */
  label: string
  polygon: Coord[]
  /** 이름을 그릴 자리(웹 그림 전용, 서버는 보내지 않음). 없으면 구역 가운데 */
  labelAt?: Coord
}

export interface Wall {
  id: string
  a: Coord
  b: Coord
}

export interface Anchor {
  id: string
  x: number
  y: number
}

export interface Bed {
  id: string
  zoneId: string
  /** 예) 2번 침상 */
  label: string
  x: number
  y: number
  radiusM: number
}

export interface Door {
  id: string
  zoneId: string
  a: Coord
  b: Coord
  approachRadiusM: number
}

export interface MmwaveSensor {
  id: string
  x: number
  y: number
}

export interface WardLayout {
  configVersion: string
  unit: 'm'
  /** [minX, minY, maxX, maxY] */
  bounds: [number, number, number, number]
  zones: Zone[]
  walls: Wall[]
  anchors: Anchor[]
  beds: Bed[]
  doors: Door[]
  mmwaveSensors: MmwaveSensor[]
  /** 평면도 표현(선택). 있으면 지도가 벽 두께·문·창을 건축 평면도처럼 그린다 */
  plan?: FloorPlan
  /**
   * 신호 상태를 보일 UWB 앵커(선택). 있으면 지도 오른쪽 아래에 앵커별 수신 상태를 띄운다.
   * aliases 는 uwb.range 의 anchorId 가 다를 때(FD-01 로 온 거리는 게이트웨이 ID, 예: c33-02)
   */
  signalAnchors?: { id: string; aliases: string[] }[]
}

// ---- UWB 거리(uwb.range, 백엔드 UwbDebugRelay) ----

/** 앵커 한 번 측거. status 0 이고 distanceCm 이 0xFFFF 가 아니면 성공 */
export interface UwbRange {
  ms: number
  status: number
  distanceCm: number
}

export interface UwbRangePayload {
  /** 거리를 잰 앵커(예: A). FD-01 로 온 것은 게이트웨이 ID */
  anchorId: string
  tagId: string
  gatewayId: string
  receivedAt: IsoTime
  ranges: UwbRange[]
}

/** 두께 있는 벽·창. thickness 는 m */
export interface PlanWall extends Wall {
  thickness: number
}

/**
 * 문. a→b 가 벽의 트인 구간이다. side 는 문이 열리는(미닫이는 문짝이 놓이는) 쪽:
 * 1 이면 a→b 진행 방향의 왼쪽, -1 이면 오른쪽(지도 좌표, y 위로)
 */
export interface PlanOpening {
  id: string
  a: Coord
  b: Coord
  kind: 'sliding' | 'swing' | 'double'
  side: 1 | -1
}

export interface FloorPlan {
  walls: PlanWall[]
  openings: PlanOpening[]
  windows: PlanWall[]
  /** 막힌 벽체·샤프트. 빗금으로 칠한다 */
  solids: { id: string; polygon: Coord[] }[]
}

// ---- 사람·장치 ----

export interface Nurse {
  id: string
  name: string
}

export interface Patient {
  emrPatientId: string
  name: string
  zoneId: string
  roomLabel: string
  bedLabel: string
  fallHighRisk: boolean
  tagId: string | null
}

export type DeviceKind = 'patient_tag' | 'anchor' | 'nurse_phone' | 'mmwave'

export interface DeviceStatus {
  deviceId: string
  kind: DeviceKind
  label: string
  online: boolean
  /** 0~100. 모르면 null */
  battery: number | null
  lastSeenAt: IsoTime | null
}

// ---- 위치 (UWB 계획서 6.2) ----

export type PositionState = 'valid' | 'degraded' | 'stale' | 'unknown'

export interface Position {
  targetId: string
  targetKind: 'patient_tag' | 'nurse_phone'
  emrPatientId: string | null
  /** 위치 미상이면 null */
  x: number | null
  y: number | null
  zoneId: string | null
  state: PositionState
  measuredAt: IsoTime
  /** 시뮬레이터·개발용 주입 데이터면 true. 화면에 '재생' 배지를 붙인다 */
  replay: boolean
}

// ---- 경보·방문 ----

export type SafetyEventKind = 'fall' | 'fall_suspected' | 'exit_approach' | 'pattern_change'

export type SafetyEventStatus = 'open' | 'confirmed' | 'closed'

/** 현장 확인 결과. 현장 확인 API(ALM-04)와 같은 대문자 값 */
export type ConfirmResult = 'FALL' | 'NOT_FALL'

/** safety.event.* payload(백엔드 SafetyEventPayload) */
export interface SafetyEvent {
  id: string
  kind: SafetyEventKind
  status: SafetyEventStatus
  /** 현장 확인 전(open)이면 null. 종료(closed) 때도 확인 결과를 그대로 싣는다 */
  result: ConfirmResult | null
  /** 환자 미확인 경보(태그에 연결된 환자 없음)면 null */
  emrPatientId: string | null
  occurredAt: IsoTime
  /** 서버는 아직 채우지 않는다(null) */
  zoneId: string | null
  /** EMR 병실 이름(예: 305호) */
  roomLabel: string | null
  /** 침상 번호. 화면은 "n번 침상"으로 보인다 */
  bedNo: number | null
  /** 근거 문구. 패턴 변화는 판정 summary, 낙상은 아직 null */
  evidence: string | null
  /** 첫 방문 간호사 사번(EMR staffId). 화면은 스냅샷 nurses 에서 이름을 찾는다 */
  arrivedBy: string | null
  arrivedAt: IsoTime | null
  closedAt: IsoTime | null
  /** 서버는 아직 늘 null. 경보 후속 초안은 미처리의 draft_review 로 온다 */
  draftId: string | null
  /** 확인 간호사가 경보 뒤 그 환자를 방문한 기록이 있었는지. false 면 도착 기록 없이 확인, 확인 전이면 null */
  confirmedOnSite?: boolean | null
  /** 경보를 낸 환자 태그 코드. 태그 없이 나는 경보는 null */
  tagId?: string | null
}

/** 경보 이력(GET /api/alerts, 백엔드 AlertSummaryResponse). 열림·확인·종료를 모두 담는다. 최신순 */
export type AlertType = 'FALL' | 'FALL_SUSPECT' | 'BEHAVIOR' | 'EXIT_APPROACH'
export type AlertStatus = 'OPEN' | 'CONFIRMED' | 'CLOSED'

export interface AlertSummary {
  alertId: string
  type: AlertType
  status: AlertStatus
  /** 현장 확인 결과. 위험 구역 접근은 CHECKED */
  result: ConfirmResult | 'CHECKED' | null
  emrPatientId: string | null
  tagId: string | null
  roomName: string | null
  bedNo: number | null
  fallHighRisk: boolean | null
  source: string | null
  occurredAt: IsoTime
  arrivedAt: IsoTime | null
  arrivedBy: string | null
  confirmedAt: IsoTime | null
  confirmedBy: string | null
  closedAt: IsoTime | null
  confirmedOnSite: boolean | null
}

export interface AlertPage {
  items: AlertSummary[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

/** POST /api/alerts/{id}/confirm 응답. NOT_FALL 은 바로 CLOSED 이고 서버가 그 경보의 후속 초안을 함께 폐기한다 */
export interface AlertConfirmResult {
  alertId: string
  status: 'OPEN' | 'CONFIRMED' | 'CLOSED'
  result: ConfirmResult | null
  confirmedAt: IsoTime | null
  confirmedBy: string | null
  closedAt: IsoTime | null
  confirmedOnSite: boolean | null
}

export interface Visit {
  id: string
  emrPatientId: string
  nurseName: string
  startedAt: IsoTime
  endedAt: IsoTime | null
  method: 'uwb' | 'manual' | 'replay'
}

// ---- 감시·EMR 변경 (10/29 추가, 노션 API 명세서 'WebSocket 메시지') ----

export type MonitoringStatus = 'monitoring' | 'not_monitoring'

/** 감시 안 됨 이유: 위치 알 수 없음·태그 미연결·데이터 부족 */
export type MonitoringReason = 'position_unknown' | 'tag_unlinked' | 'insufficient_data'

export interface MonitoringChange {
  emrPatientId: string
  status: MonitoringStatus
  /** 감시 중이면 null */
  reason: MonitoringReason | null
  /** 이 상태가 시작된 시각 */
  since: IsoTime
}

/**
 * 녹음 처리 단계(charting.capture.progress, 서버 CaptureProgressNotifier). RECORDING·RECORDED 는 웹이
 * visit.changed 로 정한다(서버는 보내지 않음)
 */
export type CaptureStage =
  | 'RECORDING'
  | 'RECORDED'
  | 'UPLOADED'
  | 'TRANSCRIBING'
  | 'ASSIGNING'
  | 'DRAFTING'
  | 'NO_SPEECH'
  | 'FAILED'

export interface CaptureProgressPayload {
  visitId: string
  emrPatientId: string | null
  stage: CaptureStage
  captureId: string | null
  message: string | null
  at: IsoTime
}

/** EMR 에서 침상·낙상 고위험·입퇴원이 바뀜. 내용은 오지 않으므로 환자 목록을 다시 부른다 */
export interface PatientChange {
  emrPatientIds: string[]
  reason: string
}

// ---- 이상행동 판정 (BHV-03, 백엔드 S15P31C101-375) ----

/** 판정 항목: 보행 속도(m/s)·활동 반경(총 이동 거리·회전 반경·연속 보행 거리를 한 항목으로) */
export type PatternItem = 'gait_speed' | 'activity_range'

/** 주의·변화·회복. change 만 경보(pattern_change)가 따로 생긴다(판정 모듈 쪽) */
export type PatternLevel = 'watch' | 'change' | 'recovered'

/** insufficient 면 측정 공백이 많아 판정 근거가 약하다 */
export type PatternQuality = 'ok' | 'insufficient'

/** pattern.detected payload 이자 스냅샷 patterns 의 항목 */
export interface PatternFinding {
  emrPatientId: string
  findingId: string
  item: PatternItem
  level: PatternLevel
  /** 평소 값(직전 14일 평균). 기준선 없이 나온 판정이면 null */
  baseline: number | null
  current: number
  unit: string
  /** 변화가 시작된 날짜 YYYY-MM-DD (Asia/Seoul) */
  startedOn: string
  /** 지속 일수 */
  days: number
  quality: PatternQuality
  /** 판정 대상 날짜 YYYY-MM-DD. 새벽 판정이면 전날 */
  judgedFor: string
  /** 카드에 그대로 보이는 문구. 웹은 숫자로 문장을 만들지 않는다 */
  summary: string
  /** 개발용 입구로 넣은 판정이면 true */
  replay: boolean
}

// ---- 스냅샷 ----

export interface WardSnapshot {
  wardId: string
  wardName: string
  /** 이 스냅샷에 반영된 마지막 봉투 순번 */
  seq: number
  /** 등록된 배치가 없으면 null */
  layout: WardLayout | null
  nurses: Nurse[]
  patients: Patient[]
  positions: Position[]
  openEvents: SafetyEvent[]
  lastVisits: Visit[]
  devices: DeviceStatus[]
  monitoring: MonitoringChange[]
  /** 환자·항목별 마지막 판정. 회복(recovered)은 서버가 오늘 받은 것만 */
  patterns: PatternFinding[]
  /** 환자 명단이 오래된 것(EMR 다시 읽기 실패)이거나 비어 있는 이유가 EMR 장애면 true */
  emrStale: boolean
  /** 환자 명단을 EMR 에서 마지막으로 읽은 시각. 읽은 적 없으면 null */
  emrFetchedAt: IsoTime | null
}

// ---- 미처리·초안 ----

/** 환자 후보. EMR 장애·연결 없는 태그면 이름·병실·침상이 null */
export interface BindingCandidate {
  emrPatientId: string
  name: string | null
  roomLabel: string | null
  bedLabel: string | null
}

/** 미처리 항목(백엔드 PendingItemResponse). 순서: 확인 전 경보 → 환자 미정 → 검토 대기 → 복사 필요 */
export type PendingItem =
  | {
      /** 현장 확인 전(open) 경보 */
      kind: 'unconfirmed_event'
      id: string
      eventId: string
      eventKind: SafetyEventKind
      emrPatientId: string | null
      /** 서버는 늘 null. 경보 후속 초안은 draft_review 로 따로 온다 */
      draftId: string | null
      occurredAt: IsoTime
    }
  | {
      /** 환자를 정하지 못한 구술. 환자를 고르면 초안이 만들어진다 */
      kind: 'binding_needed'
      id: string
      dictationId: string
      /** 구술 앞부분 */
      text: string
      /** 서버는 이름 대신 사번을 싣는다 */
      nurseName: string
      candidates: BindingCandidate[]
      createdAt: IsoTime
    }
  | {
      /** 확정 전 검토 대기 초안(라운딩·낙상 후속 모두) */
      kind: 'draft_review'
      id: string
      draftId: string
      emrPatientId: string
      /** 녹음한 간호사 */
      staffId: string
      createdAt: IsoTime
    }
  | {
      /** EMR 자동 전송이 확실히 실패해 수동 복사가 필요한 초안(SEND_FAILED) */
      kind: 'uncopied_record'
      id: string
      draftId: string
      emrPatientId: string
      staffId: string
      confirmedAt: IsoTime
    }

export interface PendingList {
  items: PendingItem[]
}

/** 확정 뒤 EMR 자동 전송을 먼저 하고, 확실한 실패(SEND_FAILED)만 수동 복사를 연다 */
export type DraftStatus =
  'DRAFT' | 'CONFIRMED' | 'SENDING' | 'SENT' | 'SEND_FAILED' | 'SEND_UNKNOWN' | 'COPIED'

/** 라운딩 기록·낙상 후속 기록. 둘 다 Focus·D·A·R */
export type TemplateType = 'ROUNDING' | 'FALL_FOLLOWUP'

export type FieldSource = 'LLM' | 'FALLBACK' | 'PATIENT_INFO' | 'NURSE_EDIT'

/** 화면용 생성 상태. WAITING_PATIENT 면 환자를 골라야 AI 참고본이 만들어진다 */
export type GenerationState = 'READY' | 'WAITING_PATIENT' | 'GENERATING' | 'FAILED'

export interface DraftField {
  /** focus, data, action, response */
  fieldKey: string
  label: string
  value: string | null
  required: boolean
  /** 값이 없으면 null */
  source: FieldSource | null
  evidence: { utteranceId: string; startMs: number; endMs: number }[]
}

export interface Utterance {
  utteranceId: string
  sequence: number
  speakerLabel: string
  /** NURSE, PATIENT, GUARDIAN, UNKNOWN 등 */
  speaker: string
  startMs: number
  endMs: number
  text: string
  confidence: number | null
}

export interface DraftWarning {
  /** OTHER_PATIENT_NAME(다른 환자 이름이 들어감), NAME_CHECK_UNAVAILABLE(EMR 장애로 검사 못 함) */
  code: string
  fieldKey: string | null
  name: string | null
}

export interface PatientMatch {
  /** REVIEW_REQUIRED 면 환자를 고르기 전까지 확정할 수 없다 */
  status: 'MATCHED' | 'REVIEW_REQUIRED'
  method: string | null
  patientId: string | null
  reason: string | null
  candidates: {
    tagId: string
    patientId: string | null
    displayName: string | null
    roomName: string | null
    bedNo: number | null
  }[]
}

/** GET /api/drafts/{id}(백엔드 DraftReviewResponse). 검토 화면 한 번에 필요한 값을 모은 것 */
export interface Draft {
  draftId: string
  captureId: string
  /** 녹음한 간호사 */
  staffId: string
  /** 동시 수정 감지용. 필드 저장·확정에 그대로 보낸다 */
  version: number
  status: DraftStatus
  templateType: TemplateType
  /** 낙상 후속 기록(FALL_FOLLOWUP)이면 연결된 낙상 경보. 라운딩은 null */
  alertId: string | null
  confirmedAt: IsoTime | null
  confirmedBy: string | null
  copiedAt: IsoTime | null
  copiedBy: string | null
  patientMatch: PatientMatch
  audio: { audioAssetId: string; available: boolean; durationMs: number | null } | null
  utterances: Utterance[]
  /** 간호사 작성본. 처음에는 값이 모두 null 이고, 화면은 비어 있으면 aiFields 로 채워 보인다 */
  fields: DraftField[]
  warnings: DraftWarning[]
  /** EMR 입력용 복사 글. SEND_FAILED·COPIED 일 때만 있다 */
  copyText: string | null
  generationState: GenerationState
  /** 읽기 전용 AI 참고본 */
  aiFields: DraftField[]
  generationRevision: number
}

/** PATCH /api/drafts/{id}/fields. 보낸 필드만 바꾼다 */
export interface DraftFieldsUpdate {
  version: number
  fields: { fieldKey: string; value: string | null }[]
}

/** 필드 저장 결과. 다음 요청은 늘어난 version 을 쓴다 */
export interface DraftUpdateResult {
  draftId: string
  version: number
  status: DraftStatus
  updatedAt: IsoTime
}

/** POST /api/drafts/{id}/confirm. 확정자는 토큰에서 정한다 */
export interface DraftConfirm {
  version: number
}

export interface DraftConfirmResult {
  draftId: string
  status: DraftStatus
  confirmedAt: IsoTime
  /** 확정한 간호사 사번 */
  confirmedBy: string
}

export interface DraftCopyResult {
  draftId: string
  status: DraftStatus
  copiedAt: IsoTime
  copiedBy: string
}

// ---- 로그인·개발용 ----

/** 2교대 근무조. 로그인 때 정해 토큰에 들어간다 */
export type Shift = 'DAY' | 'NIGHT'

export interface LoginRequest {
  loginId: string
  password: string
  /** 빼면 서버가 현재 시각(Asia/Seoul 07~19시 DAY)으로 정한다 */
  shift?: Shift
}

/** 로그인한 간호사(API-01·02). 계정은 EMR 이 확인한다 */
export interface AuthNurse {
  /** EMR 직원 ID. 스냅샷 nurses 의 id 와 같은 값 */
  staffId: string
  name: string
  /** NURSE, HEAD_NURSE */
  role: string
  wardId: string
  shift: Shift
  /** 앱이 근접 측정에 쓰는 폰 장비 ID. 등록이 없으면 null */
  phoneDeviceId: string | null
}

/** POST /api/auth/login. 토큰은 13시간(근무조 12시간 + 교대 여유) */
export interface LoginResponse {
  accessToken: string
  tokenType: 'Bearer'
  expiresAt: IsoTime
  nurse: AuthNurse
}

export interface DevEventRequest {
  kind: SafetyEventKind
  emrPatientId: string
  /** 넘어진 곳 구역(목 전용). 서버 낙상 경보는 경보를 만들 때 태그가 있던 구역을 싣는다 */
  zoneId?: string
}

// 아래 Dev* 는 목 전용 시연 API(/api/dev/*) 본문이다. 백엔드 개발용 입구는 /api/internal/dev/* 이고 서비스 키가
// 있어야 해서 브라우저에서 부를 수 없다.

/** 판정 넣기. 필드는 백엔드 POST /api/internal/dev/patterns 와 같다. 빠진 값은 서버가 채운다 */
export interface DevPatternRequest {
  emrPatientId: string
  item: PatternItem
  level: PatternLevel
  baseline?: number | null
  current: number
  unit: string
  startedOn: string
  days: number
  /** 기본 ok */
  quality?: PatternQuality
  /** 기본 오늘 */
  judgedFor?: string
  /** 없으면 서버가 만든다 */
  summary?: string
  findingId?: string
}

export interface DevProximityRequest {
  nurseId: string
  emrPatientId: string
}

export interface DevMonitoringRequest {
  emrPatientId: string
  /** null 이면 감시 중으로 되돌린다 */
  reason: MonitoringReason | null
}

/** 장치 연결·배터리 바꾸기. device.status 를 보낸다 */
export interface DevDeviceRequest {
  deviceId: string
  online: boolean
  battery?: number | null
}

/** EMR 변경 흉내. 준 필드만 바꾸고 patient.changed 를 보낸다 */
export interface DevPatientRequest {
  emrPatientId: string
  bedLabel?: string
  fallHighRisk?: boolean
}
