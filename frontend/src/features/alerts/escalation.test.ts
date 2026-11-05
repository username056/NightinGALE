import { expect, test } from 'vitest'
import { escalationOf, formatWaiting } from './escalation.ts'

const at = '2026-10-30T12:00:00Z'
const after = (s: number) => Date.parse(at) + s * 1000

test('낙상(높음)은 30초에 1단계, 90초에 2단계로 오른다', () => {
  const fall = { kind: 'fall_suspected' as const, occurredAt: at, arrivedBy: null }
  expect(escalationOf(fall, after(29))).toBe(0)
  expect(escalationOf(fall, after(30))).toBe(1)
  expect(escalationOf(fall, after(90))).toBe(2)
})

test('우선순위가 낮을수록 늦게 오른다', () => {
  const exit = { kind: 'exit_approach' as const, occurredAt: at, arrivedBy: null }
  const pattern = { kind: 'pattern_change' as const, occurredAt: at, arrivedBy: null }
  expect(escalationOf(exit, after(59))).toBe(0)
  expect(escalationOf(exit, after(180))).toBe(2)
  expect(escalationOf(pattern, after(179))).toBe(0)
  expect(escalationOf(pattern, after(600))).toBe(2)
})

test('누가 도착하면 오래돼도 올리지 않는다', () => {
  const fall = { kind: 'fall' as const, occurredAt: at, arrivedBy: '간호사 A' }
  expect(escalationOf(fall, after(600))).toBe(0)
})

test('기다린 시간은 초, 1분부터 분·초로 쓴다', () => {
  expect(formatWaiting(at, after(45))).toBe('45초')
  expect(formatWaiting(at, after(125))).toBe('2분 05초')
})
