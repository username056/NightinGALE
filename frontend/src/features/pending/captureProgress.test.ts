import { describe, expect, test } from 'vitest'
import { envelope, snapshotFixture } from '../../test/fixtures.ts'
import type { Visit } from '../../api/types.ts'
import { applyMessage, fromSnapshot, type WardState } from '../../realtime/reducer.ts'
import { LINGER_MS, PHONE_SILENT_MS, formatElapsed, visibleProgress } from './captureProgress.ts'

const visit = (over: Partial<Visit> = {}): Visit => ({
  id: 'v-9',
  emrPatientId: 'p-kim',
  nurseName: '간호사 A',
  startedAt: '2026-11-21T10:00:00Z',
  endedAt: null,
  method: 'uwb',
  ...over,
})

let seq = 0
const apply = (s: WardState, type: string, payload: unknown) =>
  applyMessage(s, envelope(++seq, type as never, payload as never))

const empty = () => fromSnapshot(snapshotFixture({ seq: 0, lastVisits: [] }))

describe('녹음 처리 진행', () => {
  test('방문 시작 → 녹음 중, 종료 → 화자 구분, 서버 단계, 초안이 오면 사라진다', () => {
    let s = apply(empty(), 'visit.changed', visit())
    expect(s.captureProgress['v-9'].stage).toBe('RECORDING')

    s = apply(s, 'visit.changed', visit({ endedAt: '2026-11-21T10:00:20Z' }))
    expect(s.captureProgress['v-9'].stage).toBe('RECORDED')
    expect(s.captureProgress['v-9'].startedAt).toBe('2026-11-21T10:00:00Z')

    s = apply(s, 'charting.capture.progress', {
      visitId: 'v-9',
      emrPatientId: 'p-kim',
      stage: 'TRANSCRIBING',
      captureId: null,
      message: null,
      at: '2026-11-21T10:00:23Z',
    })
    expect(s.captureProgress['v-9'].stage).toBe('TRANSCRIBING')
    expect(s.captureProgress['v-9'].nurseName).toBe('간호사 A')

    // 늦게 온 방문 종료가 서버 단계를 되돌리지 않는다
    s = apply(s, 'visit.changed', visit({ endedAt: '2026-11-21T10:00:20Z' }))
    expect(s.captureProgress['v-9'].stage).toBe('TRANSCRIBING')

    s = apply(s, 'charting.draft.ready', { draftId: 'd-1', emrPatientId: 'p-kim' })
    expect(s.captureProgress['v-9']).toBeUndefined()
  })

  test('다른 환자의 초안은 지우지 않고, 녹음 중인 줄도 지우지 않는다', () => {
    let s = apply(empty(), 'visit.changed', visit({ endedAt: '2026-11-21T10:00:20Z' }))
    s = apply(s, 'visit.changed', visit({ id: 'v-10', startedAt: '2026-11-21T10:01:00Z' }))
    s = apply(s, 'charting.draft.ready', { draftId: 'd-1', emrPatientId: 'p-lee' })
    expect(Object.keys(s.captureProgress).sort()).toEqual(['v-10', 'v-9'])
    s = apply(s, 'charting.draft.ready', { draftId: 'd-2', emrPatientId: 'p-kim' })
    expect(Object.keys(s.captureProgress)).toEqual(['v-10'])
  })

  test('환자 미정 초안은 접수 ID 로 닫는다', () => {
    let s = apply(empty(), 'charting.capture.progress', {
      visitId: 'v-9',
      emrPatientId: null,
      stage: 'DRAFTING',
      captureId: 'c-1',
      message: null,
      at: '2026-11-21T10:00:30Z',
    })
    s = apply(s, 'charting.binding.needed', { dictationId: 'c-1' })
    expect(s.captureProgress).toEqual({})
  })

  test('스냅샷의 열린 방문은 녹음 중으로 잡는다', () => {
    const s = fromSnapshot(snapshotFixture({ seq: 0, lastVisits: [visit()] }))
    expect(s.captureProgress['v-9'].stage).toBe('RECORDING')
  })

  test('폰 단계에서 소식이 없으면 멈춤으로, 더 지나면 숨긴다', () => {
    const s = apply(empty(), 'visit.changed', visit({ endedAt: '2026-11-21T10:00:20Z' }))
    const end = Date.parse('2026-11-21T10:00:20Z')
    expect(visibleProgress(s.captureProgress, end + 1000)[0].silent).toBe(false)
    expect(visibleProgress(s.captureProgress, end + PHONE_SILENT_MS + 1000)[0].silent).toBe(true)
    expect(visibleProgress(s.captureProgress, end + PHONE_SILENT_MS + LINGER_MS + 1000)).toEqual([])
  })

  test('경과 시간', () => {
    const t = Date.parse('2026-11-21T10:00:00Z')
    expect(formatElapsed('2026-11-21T10:00:00Z', t + 12_000)).toBe('12초')
    expect(formatElapsed('2026-11-21T10:00:00Z', t + 63_000)).toBe('1분 3초')
  })
})

describe('단계 표시', () => {
  test('화자 구분·받아 적기·화자 정리는 같은 음성 변환 단계로 보인다', async () => {
    const { STAGE, TOTAL_STEPS } = await import('./captureProgress.ts')
    const labels = (['RECORDED', 'UPLOADED', 'TRANSCRIBING', 'ASSIGNING'] as const).map(
      (s) => `${STAGE[s].step}/${TOTAL_STEPS} ${STAGE[s].detail}`,
    )
    expect(new Set(labels)).toEqual(new Set(['2/3 음성을 텍스트로 변환 중']))
    expect(STAGE.DRAFTING.step).toBe(3)
  })
})
