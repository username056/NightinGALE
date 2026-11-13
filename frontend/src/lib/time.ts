// 서버 시각(UTC ISO-8601)을 Asia/Seoul 로 보여 주는 순수 함수. 현재 시각은 인자로 받는다.

const TIME_ZONE = 'Asia/Seoul'

const partsFormat = new Intl.DateTimeFormat('en-US', {
  timeZone: TIME_ZONE,
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  hourCycle: 'h23',
})

function seoulParts(iso: string) {
  const parts: Record<string, string> = {}
  for (const p of partsFormat.formatToParts(new Date(iso))) parts[p.type] = p.value
  return parts
}

/** "21:40" */
export function formatTime(iso: string): string {
  const p = seoulParts(iso)
  return `${p.hour}:${p.minute}`
}

/** "21:40:05" */
export function formatTimeWithSeconds(iso: string): string {
  const p = seoulParts(iso)
  return `${p.hour}:${p.minute}:${p.second}`
}

/** "10-28 21:40" */
export function formatDateTime(iso: string): string {
  const p = seoulParts(iso)
  return `${p.month}-${p.day} ${p.hour}:${p.minute}`
}

/** "2026-11-10" (서울 날짜) */
export function seoulDate(iso: string): string {
  const p = seoulParts(iso)
  return `${p.year}-${p.month}-${p.day}`
}

/** 경과 초. 미래 시각(시계 차이)은 0 으로 본다 */
export function ageSeconds(iso: string, nowMs: number): number {
  return Math.max(0, Math.floor((nowMs - Date.parse(iso)) / 1000))
}

/** "방금", "12초 전", "3분 전", "2시간 전", "1일 전" */
export function formatAgo(iso: string, nowMs: number): string {
  const s = ageSeconds(iso, nowMs)
  if (s < 5) return '방금'
  if (s < 60) return `${s}초 전`
  const m = Math.floor(s / 60)
  if (m < 60) return `${m}분 전`
  const h = Math.floor(m / 60)
  if (h < 24) return `${h}시간 전`
  return `${Math.floor(h / 24)}일 전`
}

/** 야간 화면 시간대(서울 시각 22:00~07:00). 병동 조명을 낮추는 시간이다 */
export const NIGHT_HOURS = { from: 22, to: 7 } as const

export function isNightTime(nowMs: number): boolean {
  const hour = Number(seoulParts(new Date(nowMs).toISOString()).hour)
  return hour >= NIGHT_HOURS.from || hour < NIGHT_HOURS.to
}

/** 서울 시각의 시(소수, 예: 18.5 = 18:30). 하늘 색 같은 연속 변화에 쓴다 */
export function seoulHour(nowMs: number): number {
  const p = seoulParts(new Date(nowMs).toISOString())
  return Number(p.hour) + Number(p.minute) / 60
}
