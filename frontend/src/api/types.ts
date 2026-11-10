// 계획서 6절 API 초안의 타입. Swagger 가 나오면 openapi-typescript 생성 타입으로 바꾸고,
// 차이는 이 폴더(api/) 안에서만 흡수한다. 시각은 모두 UTC ISO-8601 문자열이다.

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
  /** 평면도 표현(선택). 있으면 지도가 벽 두께·문·창을 건축 평면도처럼 그린다. 지금은 목 실험실 도면만 쓴다 */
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

export interface SafetyEvent {
  id: string
  kind: SafetyEventKind
  status: SafetyEventStatus
  /** 현장 확인 전(open)이면 null. 종료(closed) 때도 확인 결과를 그대로 싣는다 */
  result: ConfirmResult | null
  emrPatientId: string
  occurredAt: IsoTime
  zoneId: string | null
  roomLabel: string | null
  bedLabel: string | null
  /** 근거 요약. 예) mmWave 자세 급변 + 바닥 체류 */
  evidence: string
  /** 알림을 받은 폰 수 */
  receivedCount: number
  /** 서버가 정한 시간 안에 받은 폰이 0대면 true */
  deliveryFailed: boolean
  arrivedBy: string | null
  arrivedAt: IsoTime | null
  closedAt: IsoTime | null
  draftId: string | null
  /** 확인 간호사가 경보 뒤 그 환자를 방문한 기록이 있었는지. false 면 도착 기록 없이 확인, 확인 전이면 null */
  confirmedOnSite?: boolean | null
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

/** EMR 에서 침상·낙상 고위험·입퇴원이 바뀜. 내용은 오지 않으므로 환자 목록을 다시 부른다 */
export interface PatientChange {
  emrPatientIds: string[]
  reason: string
}

// ---- 스냅샷 ----

export interface WardSnapshot {
  wardId: string
  wardName: string
  /** 이 스냅샷에 반영된 마지막 봉투 순번 */
  seq: number
  layout: WardLayout
  nurses: Nurse[]
  patients: Patient[]
  positions: Position[]
  openEvents: SafetyEvent[]
  lastVisits: Visit[]
  devices: DeviceStatus[]
  monitoring: MonitoringChange[]
}

// ---- 미처리·초안 ----

export interface BindingCandidate {
  emrPatientId: string
  name: string
  roomLabel: string
  bedLabel: string
}

export type PendingItem =
  | {
      kind: 'unconfirmed_event'
      id: string
      eventId: string
      eventKind: SafetyEventKind
      emrPatientId: string
      draftId: string | null
      occurredAt: IsoTime
    }
  | {
      kind: 'binding_needed'
      id: string
      dictationId: string
      text: string
      nurseName: string
      candidates: BindingCandidate[]
      createdAt: IsoTime
    }
  | {
      /** 방문 중 구술로 만든 초안. 확정 전 검토 대기 */
      kind: 'draft_review'
      id: string
      draftId: string
      emrPatientId: string
      createdAt: IsoTime
    }
  | {
      kind: 'uncopied_record'
      id: string
      draftId: string
      emrPatientId: string
      confirmedAt: IsoTime
    }

export interface PendingList {
  items: PendingItem[]
}

export type FallCheckResult = 'actual_fall' | 'sat_down' | 'false_alarm'

export type DraftStatus = 'draft' | 'confirmed' | 'copied'

export interface Draft {
  id: string
  /** 동시 수정 감지용. PUT 에 그대로 돌려보낸다 */
  version: number
  status: DraftStatus
  source: { kind: 'event' | 'visit'; id: string }
  emrPatientId: string
  focus: string
  data: string
  action: string
  response: string
  dictation: string
  generatedBy: 'llm' | 'fallback'
  /** 낙상 의심 경보 기록일 때 구술에서 뽑은 확인 결과. 확정할 때 고칠 수 있다 */
  fallCheckResult: FallCheckResult | null
  confirmedBy: string | null
  confirmedAt: IsoTime | null
  copiedAt: IsoTime | null
}

export interface DraftUpdate {
  version: number
  focus: string
  data: string
  action: string
  response: string
}

export interface DraftConfirm {
  version: number
  confirmedBy: string
  fallCheckResult?: FallCheckResult
  falseAlarmReason?: string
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
  /** false 면 아무 폰도 받지 못한 경우("전달 안 됨")를 재현한다. 기본 true */
  deliver?: boolean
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
