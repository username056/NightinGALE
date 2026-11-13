// 목 환자 한 명(API-07, 백엔드 PatientDetailResponse). 환자 명단(seed.ts)에 없는 EMR 정보(생년월일·성별·진단·입원일)를
// 여기에 둔다. 실제로는 서버가 Mock EMR 명단에서 읽는다.
import type { PatientDetail } from '../api/emr.ts'
import type { MonitoringChange, Patient, Position } from '../api/types.ts'

/** 명단(Patient)에 없는 EMR 정보 */
export interface MockEmrInfo {
  birthDate: string
  sex: 'F' | 'M'
  diagnosis: string
  admittedAt: string
}

const INFO: Record<string, MockEmrInfo> = {
  'p-kim': {
    birthDate: '1940-05-14',
    sex: 'F',
    diagnosis: '요추 압박골절',
    admittedAt: '2026-10-20',
  },
  'p-park': {
    birthDate: '1944-11-02',
    sex: 'M',
    diagnosis: '뇌경색 후유증',
    admittedAt: '2026-08-20',
  },
  'p-lee': {
    birthDate: '1941-03-02',
    sex: 'F',
    diagnosis: '파킨슨병',
    admittedAt: '2026-10-01',
  },
}

export function seedEmrInfo(): Record<string, MockEmrInfo> {
  return structuredClone(INFO)
}

/** 서버 응답 모양으로 합친다. 병실·침상은 명단 값(roomLabel, "2번 침상")에서 가져온다 */
export function patientDetailOf(input: {
  patient: Patient
  info: MockEmrInfo | undefined
  position: Position | undefined
  zoneName: string | null
  monitoring: MonitoringChange | undefined
  emrStale: boolean
  fetchedAt: string
}): PatientDetail {
  const { patient: p, info, position, monitoring } = input
  return {
    emrPatientId: p.emrPatientId,
    name: p.name,
    birthDate: info?.birthDate ?? null,
    sex: info?.sex ?? null,
    roomName: p.roomLabel,
    bedNo: Number.parseInt(p.bedLabel, 10),
    fallHighRisk: p.fallHighRisk,
    diagnosis: info?.diagnosis ?? null,
    admittedAt: info?.admittedAt ?? null,
    status: 'ADMITTED',
    tagId: p.tagId,
    position: position
      ? {
          x: position.x,
          y: position.y,
          zoneId: position.zoneId,
          zoneName: input.zoneName,
          state: position.state,
          measuredAt: position.measuredAt,
          source: position.replay ? 'REPLAY' : 'AUTO',
        }
      : null,
    monitoring: monitoring
      ? { status: monitoring.status, reason: monitoring.reason, since: monitoring.since }
      : null,
    emrStale: input.emrStale,
    emrFetchedAt: input.fetchedAt,
  }
}
