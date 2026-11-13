import { expect, test } from 'vitest'
import { parseSkyPhase, skyPhase } from './sky.ts'

// 서울 = UTC+9
const at = (hhmm: string) => Date.parse(`2026-11-13T${hhmm}:00+09:00`)

test('서울 시각으로 새벽·낮·노을·밤을 고른다', () => {
  expect(skyPhase(at('04:59'))).toBe('night')
  expect(skyPhase(at('05:00'))).toBe('dawn')
  expect(skyPhase(at('06:59'))).toBe('dawn')
  expect(skyPhase(at('07:00'))).toBe('day')
  expect(skyPhase(at('12:00'))).toBe('day')
  expect(skyPhase(at('17:00'))).toBe('dusk')
  expect(skyPhase(at('18:59'))).toBe('dusk')
  expect(skyPhase(at('19:00'))).toBe('night')
  expect(skyPhase(at('23:30'))).toBe('night')
})

test('?sky= 값은 아는 것만 받는다', () => {
  expect(parseSkyPhase('dusk')).toBe('dusk')
  expect(parseSkyPhase('noon')).toBeNull()
  expect(parseSkyPhase(null)).toBeNull()
})
