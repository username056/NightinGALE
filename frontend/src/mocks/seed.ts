// 시연 시나리오(차팅 계획서)의 305호 김OO(2번 침상)·박OO(1번 침상), 307호 이OO.
// 시각은 목을 켠 시점 기준으로 만든다. 2단계(라운딩 후 초안 1건, 확인 필요 1건)까지 지난 상태다.
import type {
  BindingCandidate,
  DeviceStatus,
  Draft,
  MonitoringChange,
  Nurse,
  Patient,
  Position,
  SafetyEvent,
  Visit,
} from '../api/types.ts'
import { mockLayout } from './layout.ts'

export interface MockAccount {
  loginId: string
  password: string
  nurseId: string
}

export interface MockDictation {
  id: string
  text: string
  nurseName: string
  candidates: BindingCandidate[]
  createdAt: string
}

export interface MockData {
  wardId: string
  wardName: string
  nurses: Nurse[]
  accounts: MockAccount[]
  patients: Patient[]
  positions: Position[]
  events: SafetyEvent[]
  visits: Visit[]
  devices: DeviceStatus[]
  monitoring: MonitoringChange[]
  drafts: Draft[]
  dictations: MockDictation[]
}

export function createSeed(nowMs: number): MockData {
  const ago = (minutes: number) => new Date(nowMs - minutes * 60_000).toISOString()

  const patients: Patient[] = [
    {
      emrPatientId: 'p-kim',
      name: '김OO',
      zoneId: 'room-101',
      roomLabel: '305호',
      bedLabel: '2번 침상',
      fallHighRisk: true,
      tagId: 'tag-kim',
    },
    {
      emrPatientId: 'p-park',
      name: '박OO',
      zoneId: 'room-101',
      roomLabel: '305호',
      bedLabel: '1번 침상',
      fallHighRisk: true,
      // uwb_sim 태그(sim-layout targets). room-to-exit 재생이 305호(room-101)에서 출입문까지 간다
      tagId: 'patient-tag-01',
    },
    {
      emrPatientId: 'p-lee',
      name: '이OO',
      zoneId: 'room-307',
      roomLabel: '307호',
      bedLabel: '1번 침상',
      fallHighRisk: false,
      tagId: 'tag-lee',
    },
  ]

  const position = (
    p: Patient,
    x: number,
    y: number,
    zoneId: string,
    replay: boolean,
  ): Position => ({
    targetId: p.tagId!,
    targetKind: 'patient_tag',
    emrPatientId: p.emrPatientId,
    x,
    y,
    zoneId,
    state: 'valid',
    measuredAt: ago(0),
    replay,
  })

  const candidate = (p: Patient): BindingCandidate => ({
    emrPatientId: p.emrPatientId,
    name: p.name,
    roomLabel: p.roomLabel,
    bedLabel: p.bedLabel,
  })

  const device = (
    deviceId: string,
    kind: DeviceStatus['kind'],
    label: string,
    battery: number | null,
  ): DeviceStatus => ({ deviceId, kind, label, online: true, battery, lastSeenAt: ago(0) })

  return {
    wardId: '1',
    wardName: '3병동',
    nurses: [
      { id: 'nurse-a', name: '간호사 A' },
      { id: 'nurse-b', name: '간호사 B' },
    ],
    // 목 전용 시험 계정. 아이디·비밀번호는 Mock EMR 시드(backend/mock-emr staff.json)와 같다
    accounts: [
      { loginId: 'nurse01', password: 'demo1234', nurseId: 'nurse-a' },
      { loginId: 'nurse02', password: 'demo1234', nurseId: 'nurse-b' },
    ],
    patients,
    positions: [
      position(patients[0], 3, 5.3, 'room-101', false),
      // 재생 첫 위치(truth.csv sequence 0)
      position(patients[1], 2, 5, 'room-101', true),
      position(patients[2], 6, 5.3, 'room-307', false),
    ],
    events: [],
    visits: [
      {
        id: 'v-kim-1',
        emrPatientId: 'p-kim',
        nurseName: '간호사 A',
        startedAt: ago(12),
        endedAt: ago(9),
        method: 'replay',
      },
      {
        id: 'v-park-1',
        emrPatientId: 'p-park',
        nurseName: '간호사 A',
        startedAt: ago(12),
        endedAt: ago(9),
        method: 'replay',
      },
      {
        id: 'v-lee-1',
        emrPatientId: 'p-lee',
        nurseName: '간호사 B',
        startedAt: ago(45),
        endedAt: ago(42),
        method: 'uwb',
      },
    ],
    devices: [
      ...mockLayout.anchors.map((a) => device(`anchor-${a.id}`, 'anchor', `앵커 ${a.id}`, null)),
      ...mockLayout.mmwaveSensors.map((m) => device(m.id, 'mmwave', `mmWave ${m.id}`, null)),
      ...patients.map((p) => device(p.tagId!, 'patient_tag', `${p.name} 태그`, 80)),
      device('phone-a', 'nurse_phone', '간호사 A 폰', 64),
      device('phone-b', 'nurse_phone', '간호사 B 폰', 91),
    ],
    // 모두 감시 중으로 시작한다. 재생이 위치 미상 구간에 들어가면 박OO 이 감시 안 됨이 된다
    monitoring: patients.map((p) => ({
      emrPatientId: p.emrPatientId,
      status: 'monitoring' as const,
      reason: null,
      since: ago(60),
    })),
    drafts: [
      {
        id: 'dr-visit-kim-1',
        version: 1,
        status: 'draft',
        source: { kind: 'visit', id: 'v-kim-1' },
        emrPatientId: 'p-kim',
        focus: '체위변경',
        data: '305호 2번 침상. 천골 부위 발적 있음.',
        action: '우측위로 체위변경함.',
        response: '(확인 필요)',
        dictation: '2번 침상 김OO 님 우측위로 체위변경함, 천골 부위 발적 있음',
        generatedBy: 'llm',
        fallCheckResult: null,
        confirmedBy: null,
        confirmedAt: null,
        copiedAt: null,
      },
    ],
    dictations: [
      {
        id: 'dict-1',
        text: '체위변경함',
        nurseName: '간호사 A',
        candidates: [candidate(patients[0]), candidate(patients[1])],
        createdAt: ago(10),
      },
    ],
  }
}
