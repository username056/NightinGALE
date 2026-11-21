// backend realtime/Envelope 와 같은 모양. {type, seq, ts, payload}
import type {
  CaptureProgressPayload,
  DeviceStatus,
  IsoTime,
  MonitoringChange,
  PatientChange,
  PatternFinding,
  Position,
  SafetyEvent,
  UwbRangePayload,
  Visit,
} from '../api/types.ts'

export interface Envelope<T extends string = string, P = unknown> {
  type: T
  /** 병동별로 1씩 오른다. 서버가 재시작하면 0부터 다시 시작한다 */
  seq: number
  ts: IsoTime
  payload: P
}

/** 계획서 6절 WebSocket type 표 */
export interface MessagePayloads {
  'position.updated': Position
  'safety.event.created': SafetyEvent
  'safety.event.updated': SafetyEvent
  'visit.changed': Visit
  'charting.binding.needed': { dictationId: string }
  'charting.draft.ready': { draftId: string; emrPatientId: string }
  /** 녹음 처리 단계. 저장하지 않는 알림이라 놓치면 다시 오지 않는다 */
  'charting.capture.progress': CaptureProgressPayload
  'pending.changed': Record<string, never>
  'device.status': DeviceStatus
  'monitoring.changed': MonitoringChange
  'patient.changed': PatientChange
  /** 이상행동 판정(watch·change·recovered). 환자 카드 표시용이고 경보는 따로 safety.event.created */
  'pattern.detected': PatternFinding
  /** 앵커가 잰 거리(백엔드 nightingale.fall.uwb-debug 가 켜져 있을 때만). 앵커 신호 상태에 쓴다 */
  'uwb.range': UwbRangePayload
}

export type MessageType = keyof MessagePayloads

export type WardMessage = {
  [K in MessageType]: Envelope<K, MessagePayloads[K]>
}[MessageType]

/** 형식이 맞지 않으면 null. payload 내용은 서버를 믿고 검사하지 않는다 */
export function parseEnvelope(text: string): Envelope | null {
  let value: unknown
  try {
    value = JSON.parse(text)
  } catch {
    return null
  }
  if (typeof value !== 'object' || value === null) return null
  const v = value as Record<string, unknown>
  if (typeof v.type !== 'string' || !Number.isSafeInteger(v.seq) || typeof v.ts !== 'string') {
    return null
  }
  return { type: v.type, seq: v.seq as number, ts: v.ts, payload: v.payload }
}
