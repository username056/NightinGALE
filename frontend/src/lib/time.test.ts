import { describe, expect, test } from 'vitest'
import {
  ageSeconds,
  formatAgo,
  formatDateTime,
  formatTime,
  formatTimeWithSeconds,
  isNightTime,
} from './time.ts'

describe('Asia/Seoul 표시', () => {
  // 12:40:05Z = 21:40:05 KST
  const iso = '2026-10-28T12:40:05Z'

  test('시:분', () => {
    expect(formatTime(iso)).toBe('21:40')
  })

  test('시:분:초', () => {
    expect(formatTimeWithSeconds(iso)).toBe('21:40:05')
  })

  test('UTC 로 전날이어도 서울 날짜로 넘어간다', () => {
    // 2026-10-28T15:30Z = 10-29 00:30 KST
    expect(formatDateTime('2026-10-28T15:30:00Z')).toBe('10-29 00:30')
  })

  test('자정은 24 가 아니라 00 이다', () => {
    expect(formatTime('2026-10-28T15:00:00Z')).toBe('00:00')
  })
})

describe('경과 시간', () => {
  const now = Date.parse('2026-10-28T12:00:00Z')
  const before = (sec: number) => new Date(now - sec * 1000).toISOString()

  test.each([
    [0, '방금'],
    [4, '방금'],
    [5, '5초 전'],
    [59, '59초 전'],
    [60, '1분 전'],
    [3599, '59분 전'],
    [3600, '1시간 전'],
    [86400 * 2, '2일 전'],
  ])('%i초 → %s', (sec, text) => {
    expect(formatAgo(before(sec), now)).toBe(text)
  })

  test('미래 시각은 0초로 본다', () => {
    expect(ageSeconds(before(-10), now)).toBe(0)
  })
})

describe('야간 시간대', () => {
  test('서울 22시부터 다음 날 7시 전까지가 야간이다', () => {
    // 13:00Z = 22:00 KST, 21:59Z = 06:59 KST, 22:00Z = 07:00 KST
    expect(isNightTime(Date.parse('2026-10-28T12:59:00Z'))).toBe(false)
    expect(isNightTime(Date.parse('2026-10-28T13:00:00Z'))).toBe(true)
    expect(isNightTime(Date.parse('2026-10-28T21:59:00Z'))).toBe(true)
    expect(isNightTime(Date.parse('2026-10-28T22:00:00Z'))).toBe(false)
  })
})
