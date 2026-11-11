import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'
import { mockLayout } from './layout.ts'
import { MockWard } from './ward.ts'

beforeEach(() => {
  vi.useFakeTimers()
  vi.setSystemTime(new Date('2026-10-28T12:40:00Z'))
})

afterEach(() => {
  vi.useRealTimers()
})

function setup() {
  const ward = new MockWard()
  const messages: { type: string; seq: number; payload: Record<string, unknown> }[] = []
  ward.connect((text) => messages.push(JSON.parse(text)))
  return { ward, messages }
}

describe('도면', () => {
  test('sim-layout 구역·앵커를 유지하고 병실 이름을 붙인다', () => {
    expect(mockLayout.bounds).toEqual([0, 0, 12, 7.4])
    expect(mockLayout.anchors.map((a) => a.id)).toEqual(['A', 'B', 'C'])
    expect(mockLayout.zones.find((z) => z.id === 'room-101')?.label).toBe('305호')
    expect(mockLayout.zones.find((z) => z.id === 'exit-door')?.kind).toBe('exit')
  })

  test('부족 항목(침상, 출입문)을 임시로 더한다', () => {
    expect(mockLayout.beds.every((b) => b.radiusM === 1.5)).toBe(true)
    expect(mockLayout.doors[0].approachRadiusM).toBe(3)
  })
})

describe('MockWard', () => {
  test('스냅샷은 현재 seq 를 담는다', () => {
    const { ward } = setup()
    expect(ward.snapshot().seq).toBe(0)
    ward.emit('pending.changed', {})
    expect(ward.snapshot().seq).toBe(1)
  })

  test('시드 미처리는 확인 필요 구술, 검토 대기 초안, 전송 실패 기록이다(서버 순서)', () => {
    const kinds = new MockWard().pending().items.map((i) => i.kind)
    expect(kinds).toEqual(['binding_needed', 'draft_review', 'uncopied_record'])
  })

  test('경보를 만들면 서버 payload 처럼 created 를 보낸다(구역 없음, 낙상 근거 없음)', () => {
    const { ward, messages } = setup()
    ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' })
    expect(messages.map((m) => [m.seq, m.type])).toEqual([[1, 'safety.event.created']])
    expect(messages[0].payload).toMatchObject({
      roomLabel: '305호',
      bedNo: 2,
      zoneId: null,
      evidence: null,
      confirmedOnSite: null,
    })
    expect(messages[0].payload).not.toHaveProperty('receivedCount')
  })

  test('근접 주입은 방문을 남기고 열린 경보에 도착을 기록한다', () => {
    const { ward, messages } = setup()
    ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' })
    ward.proximity({ nurseId: 'nurse-b', emrPatientId: 'p-kim' })

    expect(messages.map((m) => m.type)).toEqual([
      'safety.event.created',
      'visit.changed',
      'safety.event.updated',
    ])
    // 서버처럼 사번을 싣는다
    expect(messages[2].payload.arrivedBy).toBe('nurse-b')
  })

  test('낙상 경보에 도착하면 경보는 OPEN(도착)으로 남고 후속 기록 초안이 붙으며, 확정하면 낙상 맞음으로 닫힌다', () => {
    const { ward, messages } = setup()
    const event = ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' })!
    ward.proximity({ nurseId: 'nurse-b', emrPatientId: 'p-kim' })
    vi.advanceTimersByTime(800)

    expect(messages.slice(-3).map((m) => m.type)).toEqual([
      'safety.event.updated',
      'charting.draft.ready',
      'pending.changed',
    ])
    // 앱에는 낙상 맞음이 없다. 도착만 남고 경보는 OPEN
    expect(ward.snapshot().openEvents.find((e) => e.id === event.id)).toMatchObject({
      status: 'open',
      result: null,
      arrivedBy: 'nurse-b',
    })
    const draftId = String(messages.at(-2)!.payload.draftId)
    const draft = ward.draft(draftId)!
    expect(draft).toMatchObject({
      templateType: 'FALL_FOLLOWUP',
      staffId: 'nurse-b',
      alertId: event.id,
    })
    // 확인 전 경보에서 빠지고 검토 대기 초안으로 온다(서버 PendingService 와 같음)
    expect(ward.pending().items.map((i) => i.kind)).not.toContain('unconfirmed_event')
    expect(ward.pending().items).toContainEqual(
      expect.objectContaining({ kind: 'draft_review', draftId }),
    )

    ward.updateDraftFields(draftId, {
      version: 0,
      fields: draft.aiFields.map((f) => ({ fieldKey: f.fieldKey, value: f.value })),
    })
    ward.confirmDraft(draftId, { version: 1 }, 'nurse-b')
    expect(ward.snapshot().openEvents.map((e) => e.id)).not.toContain(event.id)
    expect(messages.filter((m) => m.type === 'safety.event.updated').at(-1)!.payload).toMatchObject(
      { id: event.id, status: 'closed', result: 'FALL' },
    )
  })

  test('낙상 아님으로 확인하면 경보가 닫히고 그 경보의 후속 초안이 함께 폐기된다', () => {
    const { ward } = setup()
    const event = ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' })!
    ward.proximity({ nurseId: 'nurse-b', emrPatientId: 'p-kim' })
    vi.advanceTimersByTime(800)
    const followup = ward
      .pending()
      .items.find((i) => i.kind === 'draft_review' && ward.draft(i.draftId)?.alertId === event.id)
    expect(followup).toBeDefined()

    expect(ward.confirmAlert(event.id, 'NOT_FALL', 'nurse-b')).toMatchObject({
      status: 'CLOSED',
      result: 'NOT_FALL',
    })
    expect(ward.snapshot().openEvents.map((e) => e.id)).not.toContain(event.id)
    expect(ward.pending().items).not.toContainEqual(expect.objectContaining({ id: followup!.id }))
    // 같은 결과 재요청은 그대로, 다른 결과는 409
    expect(ward.confirmAlert(event.id, 'NOT_FALL', 'nurse-b')).toMatchObject({ result: 'NOT_FALL' })
    expect(ward.confirmAlert(event.id, 'FALL', 'nurse-b')).toMatchObject({
      error: { status: 409, code: 'ALERT_NOT_OPEN' },
    })
  })

  test('초안 폐기는 초안만 지우고 경보는 그대로 둔다', () => {
    const { ward } = setup()
    const event = ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' })!
    ward.proximity({ nurseId: 'nurse-b', emrPatientId: 'p-kim' })
    vi.advanceTimersByTime(800)
    const draft = ward
      .pending()
      .items.map((i) => (i.kind === 'draft_review' ? ward.draft(i.draftId) : undefined))
      .find((d) => d?.alertId === event.id)!

    expect(ward.discardDraft(draft.draftId, 0)).toMatchObject({ draftId: draft.draftId })
    expect(ward.draft(draft.draftId)).toBeUndefined()
    expect(ward.snapshot().openEvents.map((e) => e.id)).toContain(event.id)
    expect(ward.discardDraft(draft.draftId, 0)).toMatchObject({
      error: { status: 404, code: 'CHARTING_DRAFT_NOT_FOUND' },
    })
  })

  test('version 이 다르면 409 CHARTING_DRAFT_VERSION_CONFLICT', () => {
    const { ward } = setup()
    const result = ward.updateDraftFields('dr-visit-kim-1', {
      version: 99,
      fields: [{ fieldKey: 'focus', value: '체위변경' }],
    })
    expect(result).toMatchObject({
      error: {
        status: 409,
        code: 'CHARTING_DRAFT_VERSION_CONFLICT',
        details: { currentVersion: 0 },
      },
    })
  })

  test('필수 칸(Focus)이 비면 확정하지 못한다', () => {
    const { ward } = setup()
    expect(ward.confirmDraft('dr-visit-kim-1', { version: 0 }, 'nurse-a')).toMatchObject({
      error: { status: 400, code: 'CHARTING_DRAFT_REQUIRED_FIELD_MISSING' },
    })
  })

  test('확정하면 EMR 로 보내고, 실패하면 복사 대기가 되며, 복사하면 미처리에서 빠진다', () => {
    const { ward, messages } = setup()
    ward.emrSend = 'fail'
    ward.updateDraftFields('dr-visit-kim-1', {
      version: 0,
      fields: [
        { fieldKey: 'focus', value: '체위변경' },
        { fieldKey: 'response', value: '통증 호소 없음.' },
      ],
    })
    expect(ward.confirmDraft('dr-visit-kim-1', { version: 1 }, 'nurse-a')).toMatchObject({
      status: 'CONFIRMED',
      confirmedBy: 'nurse-a',
    })
    vi.advanceTimersByTime(800)
    const draft = ward.draft('dr-visit-kim-1')!
    expect(draft.status).toBe('SEND_FAILED')
    expect(draft.copyText).toBe('Focus: 체위변경\nR: 통증 호소 없음.')
    expect(ward.pending().items.filter((i) => i.kind === 'uncopied_record')).toHaveLength(2)

    ward.markCopied('dr-visit-kim-1', 'nurse-a')
    expect(ward.draft('dr-visit-kim-1')?.status).toBe('COPIED')
    expect(ward.pending().items.filter((i) => i.kind === 'uncopied_record')).toHaveLength(1)
    expect(messages.map((m) => m.type)).toEqual([
      'pending.changed',
      'pending.changed',
      'pending.changed',
    ])
  })

  test('EMR 저장 여부를 모르면 다시 보낼 수 있다', () => {
    const { ward } = setup()
    ward.emrSend = 'unknown'
    ward.updateDraftFields('dr-visit-kim-1', {
      version: 0,
      fields: [{ fieldKey: 'focus', value: '체위변경' }],
    })
    ward.confirmDraft('dr-visit-kim-1', { version: 1 }, 'nurse-a')
    vi.advanceTimersByTime(800)
    expect(ward.draft('dr-visit-kim-1')?.status).toBe('SEND_UNKNOWN')

    ward.emrSend = 'ok'
    expect(ward.resendDraft('dr-visit-kim-1')).toBeNull()
    vi.advanceTimersByTime(400)
    expect(ward.draft('dr-visit-kim-1')?.status).toBe('SENT')
  })

  test('확인 필요 구술에서 후보를 고르면 바로 빠지고, 초안은 잠시 뒤 도착한다', () => {
    const { ward, messages } = setup()
    expect(ward.resolveDictation('dict-1', 'p-park')).toBe(true)

    expect(messages.map((m) => m.type)).toEqual(['pending.changed'])
    expect(ward.pending().items.some((i) => i.kind === 'binding_needed')).toBe(false)

    vi.advanceTimersByTime(800)
    expect(messages.slice(1).map((m) => m.type)).toEqual([
      'charting.draft.ready',
      'pending.changed',
    ])
    expect(messages[1].payload.emrPatientId).toBe('p-park')
    const review = ward.pending().items.filter((i) => i.kind === 'draft_review')
    expect(review.map((i) => i.kind === 'draft_review' && i.emrPatientId)).toEqual([
      'p-kim',
      'p-park',
    ])
  })

  test('후보에 없는 환자는 고를 수 없다', () => {
    expect(new MockWard().resolveDictation('dict-1', 'p-lee')).toBe(false)
  })

  test('위치 재생은 프레임 시각대로 position.updated 를 보내고 스냅샷에도 남긴다', () => {
    const { ward, messages } = setup()
    const positions = () => messages.filter((m) => m.type === 'position.updated')
    const monitoring = () => messages.filter((m) => m.type === 'monitoring.changed')
    ward.startReplay(
      [
        { atMs: 0, state: 'valid', x: 2, y: 5, zoneId: 'room-101', measuredAtMs: 0 },
        { atMs: 200, state: 'stale', x: 2, y: 5, zoneId: 'room-101', measuredAtMs: 0 },
        { atMs: 400, state: 'unknown', x: null, y: null, zoneId: 'corridor', measuredAtMs: 0 },
      ],
      'patient-tag-01',
      { loop: true, pauseMs: 1000 },
    )

    vi.advanceTimersByTime(200)
    expect(positions().map((m) => m.payload.state)).toEqual(['valid', 'stale'])
    expect(positions()[1].payload).toMatchObject({
      emrPatientId: 'p-park',
      replay: true,
      measuredAt: '2026-10-28T12:40:00.000Z',
    })

    vi.advanceTimersByTime(200)
    const park = ward.snapshot().positions.find((p) => p.targetId === 'patient-tag-01')
    expect(park).toMatchObject({ state: 'unknown', x: null })
    // 위치 미상이 되면 감시 안 됨. 상태가 바뀔 때만 보낸다
    expect(monitoring().map((m) => m.payload)).toEqual([
      expect.objectContaining({
        emrPatientId: 'p-park',
        status: 'not_monitoring',
        reason: 'position_unknown',
      }),
    ])

    // 끝나고 1초 뒤 처음부터(다음 회차 첫 프레임은 그다음 틱)
    vi.advanceTimersByTime(1001)
    expect(positions().at(-1)?.payload.state).toBe('valid')
    expect(monitoring().at(-1)?.payload).toMatchObject({ status: 'monitoring', reason: null })

    ward.stopReplay()
    const count = messages.length
    vi.advanceTimersByTime(5000)
    expect(messages).toHaveLength(count)
  })

  test('리셋은 서버 재시작처럼 시드·seq 0 으로 돌리고 연결을 끊으며, 앞 시나리오의 예약 작업을 버린다', () => {
    const ward = new MockWard()
    const messages: string[] = []
    const onClose = vi.fn()
    ward.connect((text) => messages.push(text), onClose)

    ward.createEvent({ kind: 'fall_suspected', emrPatientId: 'p-kim' })
    expect(ward.snapshot().openEvents).toHaveLength(1)

    ward.reset()
    expect(onClose).toHaveBeenCalledOnce()
    expect(ward.snapshot()).toMatchObject({ seq: 0, openEvents: [] })

    // 리셋 전에 예약한 수신 알림은 오지 않는다. 끊긴 연결로도 보내지 않는다
    const count = messages.length
    vi.advanceTimersByTime(5000)
    expect(messages).toHaveLength(count)
    expect(ward.snapshot().seq).toBe(0)
  })

  test('잘못된 비밀번호는 로그인되지 않는다', () => {
    const ward = new MockWard()
    expect(ward.login({ loginId: 'nurse01', password: 'x' })).toBeNull()
    expect(ward.login({ loginId: 'nurse01', password: 'demo1234' })?.nurse.name).toBe('간호사 A')
  })

  test('로그인은 13시간짜리 토큰과 간호사·병동·근무조를 준다', () => {
    const ward = new MockWard()
    // 21:40 KST 는 야간
    const res = ward.login({ loginId: 'nurse02', password: 'demo1234' })!
    expect(res).toMatchObject({
      tokenType: 'Bearer',
      expiresAt: '2026-10-29T01:40:00.000Z',
      nurse: {
        staffId: 'nurse-b',
        name: '간호사 B',
        wardId: '1',
        shift: 'NIGHT',
        phoneDeviceId: 'phone-b',
      },
    })
    expect(
      ward.login({ loginId: 'nurse01', password: 'demo1234', shift: 'DAY' })?.nurse.shift,
    ).toBe('DAY')
  })

  test('토큰은 없으면 통과, 발급한 것이면 유효, 모르거나 만료됐으면 무효다', () => {
    const ward = new MockWard()
    const onClose = vi.fn()
    ward.connect(() => {}, onClose)
    const { accessToken } = ward.login({ loginId: 'nurse01', password: 'demo1234' })!

    expect(ward.checkToken(null)).toBe('none')
    expect(ward.checkToken(accessToken)).toBe('valid')
    expect(ward.checkToken('forged')).toBe('invalid')

    ward.reset()
    expect(ward.checkToken(accessToken)).toBe('valid')
    expect(onClose).toHaveBeenCalledWith(1012)

    ward.connect(() => {}, onClose)
    ward.expireTokens()
    expect(ward.checkToken(accessToken)).toBe('invalid')
    expect(onClose).toHaveBeenLastCalledWith(4401)
  })
})
