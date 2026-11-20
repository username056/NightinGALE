// 시연용 목 마커(웹 표시 전용): 태그가 없어 위치가 오지 않는 환자를 정해 둔 자리에 세워 둔다.
// 실제 위치가 온 환자(예: 태그를 찬 박정숙)는 건드리지 않는다. 서버·위치 계산과는 상관없다.
// 자리: 222호 환자 2명은 지도의 휴게실 칸(서버 구역 staff-only, 위쪽 왼쪽 방), 나머지 한 명은 스테이션(서버 구역 room-101)
import type { Patient, Position, WardLayout } from '../../api/types.ts'

/** 병실(EMR 병실 이름)별로 세울 구역과 자리(m). 앞 사람부터 차례로 쓴다 */
const ROOM_SLOTS: Record<string, { zone: string; slots: [number, number][] }> = {
  // 2병동 지도에서 '휴게실'로 그리는 칸(서버 구역 staff-only)
  '222호': {
    zone: 'staff-only',
    slots: [
      [2.0, 14.0],
      [5.3, 14.0],
    ],
  },
}
/** 병실 자리가 없는 환자를 둘 곳: 2병동 지도의 스테이션(서버 구역 room-101) 왼쪽 아래 */
const LOUNGE_ZONE = 'room-101'
const LOUNGE_SLOTS: [number, number][] = [
  [9.0, 2.5],
  [9.0, 4.5],
]

export function withDemoPositions(
  positions: Position[],
  patients: Patient[],
  layout: WardLayout,
  nowMs: number,
): Position[] {
  const placed = new Set(positions.map((p) => p.emrPatientId).filter(Boolean))
  const lounge = layout.zones.find((z) => z.id === LOUNGE_ZONE)
  const used: Record<string, number> = {}
  let loungeUsed = 0
  const at = new Date(nowMs).toISOString()
  const extra: Position[] = []
  for (const p of patients) {
    if (placed.has(p.emrPatientId)) continue
    const plan = ROOM_SLOTS[p.roomLabel]
    const room = plan && layout.zones.find((z) => z.id === plan.zone)
    const slots = plan?.slots ?? []
    const i = used[p.roomLabel] ?? 0
    let x: number, y: number, zoneId: string
    if (room && i < slots.length) {
      ;[x, y] = slots[i]
      zoneId = room.id
      used[p.roomLabel] = i + 1
    } else if (lounge && loungeUsed < LOUNGE_SLOTS.length) {
      ;[x, y] = LOUNGE_SLOTS[loungeUsed++]
      zoneId = lounge.id
    } else {
      continue
    }
    extra.push({
      targetId: `demo-${p.emrPatientId}`,
      targetKind: 'patient_tag',
      emrPatientId: p.emrPatientId,
      x,
      y,
      zoneId,
      state: 'valid',
      measuredAt: at,
      replay: false,
    })
  }
  return [...positions, ...extra]
}
