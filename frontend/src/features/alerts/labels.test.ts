// 경보 장소: 낙상은 넘어진 곳(구역)이 먼저, 그 밖은 병실·침상이 먼저
import { expect, test } from 'vitest'
import { alertPlace } from './labels.ts'

const zones = [
  { id: 'room-101', label: '305호' },
  { id: 'room-303', label: '303호' },
  { id: 'toilet', label: '화장실' },
]
const patient = { roomLabel: '305호', bedLabel: '1번 침상' }
// 서버 낙상 경보는 병실·침상을 비워 보낸다
const fall = { kind: 'fall_suspected' as const, roomLabel: null, bedNo: null }

test('낙상이 배정 병실 밖이면 넘어진 곳을 먼저, 배정 침상은 괄호로', () => {
  expect(alertPlace({ ...fall, zoneId: 'toilet' }, patient, zones)).toBe(
    '화장실 (305호 1번 침상 환자)',
  )
  expect(alertPlace({ ...fall, zoneId: 'room-303' }, patient, zones)).toBe(
    '303호 (305호 1번 침상 환자)',
  )
})

test('낙상이 배정 병실 안이면 병실·침상만', () => {
  expect(alertPlace({ ...fall, zoneId: 'room-101' }, patient, zones)).toBe('305호 1번 침상')
})

test('넘어진 곳을 모르면 지금처럼 배정 병실·침상', () => {
  expect(alertPlace({ ...fall, zoneId: null }, patient, zones)).toBe('305호 1번 침상')
})

test('환자 미확인 낙상은 넘어진 곳만', () => {
  expect(alertPlace({ ...fall, zoneId: 'toilet' }, undefined, zones)).toBe('화장실')
  expect(alertPlace({ ...fall, zoneId: null }, undefined, zones)).toBe('')
})

test('위험 구역 접근은 구역이 있어도 병실·침상이 먼저(근거 문구에 구역이 있다)', () => {
  expect(
    alertPlace(
      { kind: 'exit_approach', roomLabel: '305호', bedNo: 1, zoneId: 'toilet' },
      patient,
      zones,
    ),
  ).toBe('305호 1번 침상')
})
