import { describe, expect, test } from 'vitest'
import {
  envelope,
  eventFixture,
  patternFixture,
  positionFixture,
  snapshotFixture,
} from '../test/fixtures.ts'
import { applyMessage, fromSnapshot, ingest } from './reducer.ts'

const base = () =>
  fromSnapshot(
    snapshotFixture({
      seq: 10,
      positions: [positionFixture()],
      openEvents: [eventFixture()],
      lastVisits: [
        {
          id: 'v-1',
          emrPatientId: 'p-kim',
          nurseName: '간호사 A',
          startedAt: '2026-10-28T11:30:00Z',
          endedAt: '2026-10-28T11:35:00Z',
          method: 'uwb',
        },
      ],
    }),
  )

describe('fromSnapshot', () => {
  test('목록을 id 로 찾는 맵으로 바꾸고 seq 를 가져온다', () => {
    const state = base()
    expect(state.seq).toBe(10)
    expect(state.positions['tag-01'].x).toBe(3)
    expect(state.openEvents['ev-1'].kind).toBe('fall_suspected')
    expect(state.lastVisits['p-kim'].nurseName).toBe('간호사 A')
    expect(state.pendingRevision).toBe(0)
    expect(state.patientsRevision).toBe(0)
  })

  test('판정은 환자·항목 키로 두고 스냅샷을 받은 날을 받은 날로 본다', () => {
    const state = fromSnapshot(
      snapshotFixture({ patterns: [patternFixture()] }),
      // 서울 11-11 00:30
      '2026-11-10T15:30:00Z',
    )
    expect(state.patterns['p-kim:gait_speed']).toEqual({
      finding: patternFixture(),
      receivedOn: '2026-11-11',
    })
  })
})

describe('ingest: seq 순서', () => {
  test('마지막+1 이면 적용하고 seq 를 올린다', () => {
    const result = ingest(base(), envelope(11, 'position.updated', positionFixture({ x: 4 })))
    expect(result.kind).toBe('applied')
    if (result.kind !== 'applied') return
    expect(result.state.seq).toBe(11)
    expect(result.state.positions['tag-01'].x).toBe(4)
  })

  test('마지막 이하면 중복으로 무시한다', () => {
    const state = base()
    expect(ingest(state, envelope(10, 'pending.changed', {})).kind).toBe('duplicate')
    expect(ingest(state, envelope(3, 'pending.changed', {})).kind).toBe('duplicate')
  })

  test('건너뛰면 gap 과 기대 순번을 알린다', () => {
    expect(ingest(base(), envelope(13, 'pending.changed', {}))).toEqual({
      kind: 'gap',
      expected: 11,
      got: 13,
    })
  })

  test('원래 상태는 바꾸지 않는다', () => {
    const state = base()
    ingest(state, envelope(11, 'position.updated', positionFixture({ x: 9 })))
    expect(state.positions['tag-01'].x).toBe(3)
    expect(state.seq).toBe(10)
  })
})

describe('applyMessage: 종류별', () => {
  test('position.updated 는 대상별로 바꾼다', () => {
    const next = applyMessage(
      base(),
      envelope(
        11,
        'position.updated',
        positionFixture({ targetId: 'tag-02', state: 'stale', x: null, y: null }),
      ),
    )
    expect(next.positions['tag-02'].state).toBe('stale')
    expect(next.positions['tag-01'].x).toBe(3)
  })

  test('safety.event.created 는 열린 경보에 넣고 미처리를 다시 부르게 한다', () => {
    const next = applyMessage(
      base(),
      envelope(11, 'safety.event.created', eventFixture({ id: 'ev-2', kind: 'exit_approach' })),
    )
    expect(Object.keys(next.openEvents)).toEqual(['ev-1', 'ev-2'])
    expect(next.pendingRevision).toBe(1)
  })

  test('safety.event.updated 는 도착·현장 확인을 반영한다', () => {
    const next = applyMessage(
      base(),
      envelope(
        11,
        'safety.event.updated',
        eventFixture({
          status: 'confirmed',
          result: 'FALL',
          arrivedBy: 'nurse-b',
          arrivedAt: '2026-10-28T12:42:00Z',
        }),
      ),
    )
    expect(next.openEvents['ev-1']).toMatchObject({ status: 'confirmed', arrivedBy: 'nurse-b' })
  })

  test('safety.event.updated 에 closedAt 이 있으면 열린 경보에서 뺀다', () => {
    const next = applyMessage(
      base(),
      envelope(11, 'safety.event.updated', eventFixture({ closedAt: '2026-10-28T12:50:00Z' })),
    )
    expect(next.openEvents['ev-1']).toBeUndefined()
  })

  test('visit.changed 는 더 최근 방문만 마지막 방문으로 둔다', () => {
    const newer = applyMessage(
      base(),
      envelope(11, 'visit.changed', {
        id: 'v-2',
        emrPatientId: 'p-kim',
        nurseName: '간호사 B',
        startedAt: '2026-10-28T12:42:00Z',
        endedAt: null,
        method: 'uwb',
      }),
    )
    expect(newer.lastVisits['p-kim'].nurseName).toBe('간호사 B')

    const older = applyMessage(
      base(),
      envelope(11, 'visit.changed', {
        id: 'v-0',
        emrPatientId: 'p-kim',
        nurseName: '간호사 C',
        startedAt: '2026-10-28T10:00:00Z',
        endedAt: '2026-10-28T10:05:00Z',
        method: 'manual',
      }),
    )
    expect(older.lastVisits['p-kim'].nurseName).toBe('간호사 A')
  })

  test.each([
    ['charting.binding.needed', { dictationId: 'd-1' }],
    ['charting.draft.ready', { draftId: 'dr-1', emrPatientId: 'p-kim' }],
    ['pending.changed', {}],
  ] as const)('%s 는 미처리 목록을 다시 부르게 한다', (type, payload) => {
    const next = applyMessage(base(), envelope(11, type, payload as never))
    expect(next.pendingRevision).toBe(1)
  })

  test('monitoring.changed 는 환자별 감시 상태를 바꾼다', () => {
    const next = applyMessage(
      base(),
      envelope(11, 'monitoring.changed', {
        emrPatientId: 'p-kim',
        status: 'not_monitoring',
        reason: 'tag_unlinked',
        since: '2026-10-28T12:40:00Z',
      }),
    )
    expect(next.monitoring['p-kim']).toMatchObject({
      status: 'not_monitoring',
      reason: 'tag_unlinked',
    })
  })

  test('pattern.detected 는 환자·항목별로 덮어쓰고 받은 날을 둔다', () => {
    const gait = applyMessage(base(), envelope(11, 'pattern.detected', patternFixture()))
    const range = applyMessage(
      gait,
      envelope(
        12,
        'pattern.detected',
        patternFixture({ item: 'activity_range', summary: '활동 반경 420 → 260 m, 3일째' }),
      ),
    )
    const recovered = applyMessage(
      range,
      envelope(
        13,
        'pattern.detected',
        patternFixture({ level: 'recovered', summary: '보행 속도 회복' }),
      ),
    )

    expect(Object.keys(recovered.patterns).sort()).toEqual([
      'p-kim:activity_range',
      'p-kim:gait_speed',
    ])
    expect(recovered.patterns['p-kim:gait_speed']).toEqual({
      finding: expect.objectContaining({ level: 'recovered', summary: '보행 속도 회복' }),
      // 봉투 ts 2026-10-28T12:40Z 는 서울 21:40
      receivedOn: '2026-10-28',
    })
    expect(recovered.patterns['p-kim:activity_range'].finding.level).toBe('watch')
  })

  test('patient.changed 는 환자 목록을 다시 부르게 한다', () => {
    const next = applyMessage(
      base(),
      envelope(11, 'patient.changed', { emrPatientIds: ['p-kim'], reason: 'bed' }),
    )
    expect(next.patientsRevision).toBe(1)
    expect(next.pendingRevision).toBe(0)
  })

  test('device.status 는 장치별로 바꾼다', () => {
    const next = applyMessage(
      base(),
      envelope(11, 'device.status', {
        deviceId: 'anchor-A',
        kind: 'anchor',
        label: '앵커 A',
        online: false,
        battery: null,
        lastSeenAt: '2026-10-28T12:39:00Z',
      }),
    )
    expect(next.devices['anchor-A'].online).toBe(false)
  })

  test('모르는 type 은 seq 만 올린다', () => {
    const state = base()
    const next = applyMessage(state, { type: 'task.changed', seq: 11, ts: '', payload: {} })
    expect(next.seq).toBe(11)
    expect(next.positions).toBe(state.positions)
  })
})

describe('applyMessage: uwb.range(앵커 신호)', () => {
  const range = (seq: number, receivedAt: string, ranges: [number, number][]) =>
    envelope(seq, 'uwb.range', {
      anchorId: 'B',
      tagId: 'patient-tag-01',
      gatewayId: 'c33-03',
      receivedAt,
      ranges: ranges.map(([status, distanceCm], i) => ({ ms: i * 108, status, distanceCm })),
    })

  test('앵커별로 묶음 수·성공 수·마지막 거리를 쌓는다', () => {
    let s = applyMessage(
      base(),
      range(11, '2026-10-28T12:40:00.000Z', [
        [0, 410],
        [0, 412],
      ]),
    )
    s = applyMessage(
      s,
      range(12, '2026-10-28T12:40:00.500Z', [
        [0, 415],
        [2, 0xffff],
      ]),
    )
    const b = s.anchorSignals.B
    expect(b.batches).toEqual([
      [Date.parse('2026-10-28T12:40:00.000Z'), 2, 2],
      [Date.parse('2026-10-28T12:40:00.500Z'), 1, 2],
    ])
    expect(b.lastDistanceCm).toBe(415)
    expect(b.lastAt).toBe(Date.parse('2026-10-28T12:40:00.500Z'))
  })

  test('10초 지난 묶음은 버리고, 실패만 온 묶음은 마지막 거리를 바꾸지 않는다', () => {
    let s = applyMessage(base(), range(11, '2026-10-28T12:40:00Z', [[0, 410]]))
    s = applyMessage(s, range(12, '2026-10-28T12:40:11Z', [[2, 0xffff]]))
    expect(s.anchorSignals.B.batches).toHaveLength(1)
    expect(s.anchorSignals.B.lastDistanceCm).toBe(410)
  })

  test('스냅샷에서 시작하면 비어 있다', () => {
    expect(base().anchorSignals).toEqual({})
  })
})
