// 시연용 목 마커(웹 표시 전용): 태그가 없어 위치가 오지 않는 환자를 정해 둔 자리에 세워 둔다.
// 실제 위치가 온 환자(예: 태그를 찬 박OO)는 건드리지 않는다. 서버·위치 계산과는 상관없다.
// 자리: 222호 침상 쪽에 그 병실 환자 2명, 나머지 한 명은 휴게실
import type { Patient, Position, WardLayout } from '../../api/types.ts'

/** 병실별 자리(m). 앞 사람부터 차례로 쓴다 */
const ROOM_SLOTS: Record<string, [number, number][]> = {
  '222호': [
    [2.1, 3.0],
    [5.2, 3.0],
  ],
}
/** 병실 자리가 없는 환자를 둘 곳 */
const LOUNGE_ZONE = 'lounge'
const LOUNGE_SLOTS: [number, number][] = [
  [-2.4, 9.6],
  [-2.4, 11.6],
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
    const room = layout.zones.find((z) => z.label === p.roomLabel)
    const slots = ROOM_SLOTS[p.roomLabel] ?? []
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
