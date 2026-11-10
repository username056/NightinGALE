// 테스트용 최소 스냅샷과 봉투 생성기
import type { PatternFinding, Position, SafetyEvent, WardSnapshot } from '../api/types.ts'
import type { Envelope, MessagePayloads, MessageType } from '../realtime/envelope.ts'

export function snapshotFixture(overrides: Partial<WardSnapshot> = {}): WardSnapshot {
  return {
    wardId: '1',
    wardName: '3병동',
    seq: 10,
    layout: {
      configVersion: 'test',
      unit: 'm',
      bounds: [0, 0, 12, 7.4],
      zones: [],
      walls: [],
      anchors: [],
      beds: [],
      doors: [],
      mmwaveSensors: [],
    },
    nurses: [{ id: 'nurse-a', name: '간호사 A' }],
    patients: [
      {
        emrPatientId: 'p-kim',
        name: '김OO',
        zoneId: 'room-101',
        roomLabel: '305호',
        bedLabel: '2번 침상',
        fallHighRisk: true,
        tagId: 'tag-01',
      },
    ],
    positions: [],
    openEvents: [],
    lastVisits: [],
    devices: [],
    monitoring: [],
    patterns: [],
    emrStale: false,
    emrFetchedAt: '2026-10-28T12:40:00Z',
    ...overrides,
  }
}

export function envelope<T extends MessageType>(
  seq: number,
  type: T,
  payload: MessagePayloads[T],
): Envelope<T, MessagePayloads[T]> {
  return { type, seq, ts: '2026-10-28T12:40:00Z', payload }
}

export function positionFixture(overrides: Partial<Position> = {}): Position {
  return {
    targetId: 'tag-01',
    targetKind: 'patient_tag',
    emrPatientId: 'p-kim',
    x: 3,
    y: 5.4,
    zoneId: 'room-101',
    state: 'valid',
    measuredAt: '2026-10-28T12:40:00Z',
    replay: false,
    ...overrides,
  }
}

export function eventFixture(overrides: Partial<SafetyEvent> = {}): SafetyEvent {
  return {
    id: 'ev-1',
    kind: 'fall_suspected',
    status: 'open',
    result: null,
    emrPatientId: 'p-kim',
    occurredAt: '2026-10-28T12:40:00Z',
    zoneId: 'room-101',
    roomLabel: '305호',
    bedNo: 2,
    evidence: null,
    arrivedBy: null,
    arrivedAt: null,
    closedAt: null,
    draftId: null,
    ...overrides,
  }
}

export function patternFixture(overrides: Partial<PatternFinding> = {}): PatternFinding {
  return {
    emrPatientId: 'p-kim',
    findingId: 'pf-1',
    item: 'gait_speed',
    level: 'watch',
    baseline: 0.92,
    current: 0.71,
    unit: 'm/s',
    startedOn: '2026-10-26',
    days: 3,
    quality: 'ok',
    judgedFor: '2026-10-28',
    summary: '보행 속도 0.92 → 0.71 m/s, 3일째',
    replay: false,
    ...overrides,
  }
}
