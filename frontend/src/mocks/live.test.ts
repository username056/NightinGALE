import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'
import { pointInPolygon } from '../lib/geometry.ts'
import { LAB_ANCHORS, labLayout, toMap } from './labLayout.ts'
import { applyLiveText, parseLiveMessage, parseRangeMessage } from './live.ts'
import { MockWard } from './ward.ts'

beforeEach(() => {
  vi.useFakeTimers()
  vi.setSystemTime(new Date('2026-11-09T01:00:00Z'))
})

afterEach(() => {
  vi.useRealTimers()
})

describe('실험실 도면', () => {
  test('앵커는 실측 좌표를 180° 돌린 자리에 있다(그리지는 않는다)', () => {
    expect(labLayout.anchors).toEqual([])
    const want: Record<string, [number, number]> = {
      A: [14.3, 7.75],
      B: [10.2, 8.09],
      C: [11.5, 0],
    }
    for (const a of LAB_ANCHORS) {
      expect(a.x).toBeCloseTo(want[a.id][0], 2)
      expect(a.y).toBeCloseTo(want[a.id][1], 2)
    }
  })

  test('실측 지점들은 병실 구역 안에 든다', () => {
    const room = labLayout.zones.find((z) => z.id === 'room-101')!
    for (const [x, y] of [
      [0.3, 0],
      [0.3, 1.72],
      [2.32, 3.63],
      [4.1, 1.96],
      [2.8, 4.65],
    ]) {
      expect(pointInPolygon(toMap(x, y), room.polygon)).toBe(true)
    }
  })
})

describe('parseLiveMessage', () => {
  test('ng-relay 형식을 읽는다', () => {
    expect(
      parseLiveMessage('{"x":3.1,"y":4.2,"state":"valid","measuredAt":"2026-11-09T01:00:00Z"}'),
    ).toEqual({ x: 3.1, y: 4.2, state: 'valid', measuredAt: '2026-11-09T01:00:00Z' })
    expect(parseLiveMessage('{"x":null,"y":null,"state":"unknown","measuredAt":"t"}')?.state).toBe(
      'unknown',
    )
  })

  test('형식이 틀리면 버린다', () => {
    expect(parseLiveMessage('nope')).toBeNull()
    expect(parseLiveMessage('{"x":1,"y":2,"state":"weird","measuredAt":"t"}')).toBeNull()
    expect(parseLiveMessage('{"x":null,"y":2,"state":"valid","measuredAt":"t"}')).toBeNull()
  })
})

describe('parseRangeMessage', () => {
  test('ng-relay 가 넘겨준 uwb.range 를 읽고, 위치 메시지는 null', () => {
    const payload = {
      anchorId: 'c33-02',
      tagId: 'patient-tag-01',
      gatewayId: 'c33-02',
      receivedAt: '2026-11-09T01:00:00Z',
      ranges: [{ ms: 1, status: 0, distanceCm: 120 }],
    }
    expect(parseRangeMessage(JSON.stringify({ type: 'uwb.range', payload }))).toEqual(payload)
    expect(parseRangeMessage('{"x":1,"y":2,"state":"valid","measuredAt":"t"}')).toBeNull()
  })
})

describe('MockWard 실험실 모드', () => {
  function setup() {
    const ward = new MockWard()
    ward.useLab(labLayout, 'patient-tag-01')
    const messages: { type: string; payload: Record<string, unknown> }[] = []
    ward.connect((text) => messages.push(JSON.parse(text)))
    return { ward, messages }
  }

  test('환자는 실험 태그를 단 박OO 한 명뿐이고 시드 방문·초안·미처리가 없다', () => {
    const { ward } = setup()
    const snap = ward.snapshot()
    expect(snap.patients.map((p) => [p.name, p.roomLabel, p.bedLabel, p.tagId])).toEqual([
      ['박OO', '305호', '1번 침상', 'patient-tag-01'],
    ])
    expect(snap.lastVisits).toEqual([])
    expect(snap.openEvents).toEqual([])
    expect(ward.pending().items).toEqual([])
    expect(snap.devices.filter((d) => d.kind === 'patient_tag').map((d) => d.label)).toEqual([
      '박OO 태그',
    ])
  })

  test('실험실 도면을 쓰고 다른 환자의 시드 위치는 없앤다', () => {
    const { ward } = setup()
    const snap = ward.snapshot()
    expect(snap.layout.configVersion).toBe(labLayout.configVersion)
    expect(snap.positions.map((p) => p.targetId)).toEqual(['patient-tag-01'])
    ward.reset()
    expect(ward.snapshot().positions.map((p) => p.targetId)).toEqual(['patient-tag-01'])
  })

  test('받은 위치를 구역과 함께 position.updated 로 보낸다(재생 아님)', () => {
    const { ward, messages } = setup()
    ward.pushLivePosition('patient-tag-01', {
      x: 10,
      y: 9.0,
      state: 'valid',
      measuredAt: '2026-11-09T01:00:00Z',
    })
    const sent = messages.find((m) => m.type === 'position.updated')!.payload
    expect(sent).toMatchObject({
      emrPatientId: 'p-park',
      x: 10,
      y: 9,
      zoneId: 'corridor',
      replay: false,
    })
  })

  test('위치 미상이면 좌표를 비우고 마지막 구역을 두며 감시 안 됨으로 바꾼다', () => {
    const { ward, messages } = setup()
    ward.pushLivePosition('patient-tag-01', { x: 10, y: 3, state: 'valid', measuredAt: 't1' })
    ward.pushLivePosition('patient-tag-01', {
      x: null,
      y: null,
      state: 'unknown',
      measuredAt: 't2',
    })
    const last = messages.filter((m) => m.type === 'position.updated').at(-1)!.payload
    expect(last).toMatchObject({ x: null, y: null, state: 'unknown', zoneId: 'room-101' })
    expect(messages.filter((m) => m.type === 'monitoring.changed').at(-1)!.payload).toMatchObject({
      status: 'not_monitoring',
      reason: 'position_unknown',
    })
  })
})

describe('서버 병동 WebSocket 봉투(?lab=1)', () => {
  function setup() {
    const ward = new MockWard()
    ward.useLab(labLayout, 'patient-tag-01')
    const messages: { type: string; payload: Record<string, unknown> }[] = []
    ward.connect((text) => messages.push(JSON.parse(text)))
    const send = (type: string, payload: Record<string, unknown>) =>
      applyLiveText(ward, 'patient-tag-01', JSON.stringify({ type, seq: 1, ts: 't', payload }))
    return { ward, messages, send }
  }
  const serverPosition = (x: number, y: number, emrPatientId = 'P-REAL-1') => ({
    targetId: 'patient-tag-01',
    targetKind: 'patient_tag',
    emrPatientId,
    x,
    y,
    zoneId: 'room-101',
    state: 'valid',
    measuredAt: '2026-11-09T05:00:00Z',
    replay: false,
  })

  test('위치 서버가 계산한 position.updated 를 박OO 위치로 넣는다(다른 태그는 무시)', () => {
    const { messages, send } = setup()
    send('position.updated', serverPosition(10.5, 3.1))
    send('position.updated', { ...serverPosition(1, 1), targetId: 'tag-other' })
    const sent = messages.filter((m) => m.type === 'position.updated')
    expect(sent).toHaveLength(1)
    expect(sent[0].payload).toMatchObject({
      emrPatientId: 'p-park',
      x: 10.5,
      y: 3.1,
      replay: false,
    })
  })

  test('서버 낙상 경보를 박OO 경보로 옮기고, 서버에서 닫히면 닫는다', () => {
    const { ward, messages, send } = setup()
    send('position.updated', serverPosition(10.5, 3.1)) // 서버에서 태그에 연결된 환자를 알게 된다
    send('safety.event.created', {
      id: 'srv-1',
      kind: 'fall_suspected',
      status: 'open',
      emrPatientId: 'P-REAL-1',
    })
    send('safety.event.created', {
      id: 'srv-2',
      kind: 'fall',
      status: 'open',
      emrPatientId: 'P-OTHER',
    })
    const open = ward.snapshot().openEvents
    expect(open.filter((e) => e.emrPatientId === 'p-park').map((e) => e.kind)).toEqual([
      'fall_suspected',
    ])
    expect(open.find((e) => e.emrPatientId === 'p-park')?.evidence).toBe(
      '태그 가속도 낙상 판정(서버)',
    )
    send('safety.event.updated', {
      id: 'srv-1',
      kind: 'fall_suspected',
      status: 'closed',
      result: 'FALL',
      emrPatientId: 'P-REAL-1',
      closedAt: '2026-11-09T05:01:00Z',
    })
    expect(ward.snapshot().openEvents.some((e) => e.emrPatientId === 'p-park')).toBe(false)
    expect(messages.filter((m) => m.type === 'safety.event.updated').at(-1)?.payload).toMatchObject(
      {
        status: 'closed',
        result: 'FALL',
      },
    )
  })

  test('uwb.range 봉투는 앵커 신호로 보낸다', () => {
    const { messages, send } = setup()
    send('uwb.range', {
      anchorId: 'B',
      tagId: 'patient-tag-01',
      gatewayId: 'c33-03',
      receivedAt: '2026-11-09T05:00:00Z',
      ranges: [{ ms: 1, status: 0, distanceCm: 410 }],
    })
    expect(messages.some((m) => m.type === 'uwb.range')).toBe(true)
  })
})
