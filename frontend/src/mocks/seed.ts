// 시연 시나리오(차팅 계획서)의 305호 김OO(2번 침상)·박OO(1번 침상), 307호 이OO.
// 시각은 목을 켠 시점 기준으로 만든다. 2단계(라운딩 후 초안 1건, 확인 필요 1건)까지 지난 상태이고,
// 307호 이OO 의 앞 기록 하나는 EMR 전송이 실패해 복사를 기다린다.
import type {
  BindingCandidate,
  DeviceStatus,
  MonitoringChange,
  Nurse,
  Patient,
  PatternFinding,
  Position,
  SafetyEvent,
  Visit,
} from '../api/types.ts'
import { seoulDate } from '../lib/time.ts'
import { copyTextOf, mockDraft, setFieldValues, type MockDraft } from './drafts.ts'
import { mockLayout } from './layout.ts'

const seoulDay = (ms: number) => seoulDate(new Date(ms).toISOString())

export interface MockAccount {
  loginId: string
  password: string
  nurseId: string
}

export interface MockDictation {
  id: string
  text: string
  /** 녹음한 간호사. 서버처럼 미처리 nurseName 에 이름 대신 이 사번을 싣는다 */
  staffId: string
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
  patterns: PatternFinding[]
  drafts: MockDraft[]
  dictations: MockDictation[]
}

/** AI 참고본을 그대로 작성본으로 확정했고 EMR 전송이 실패한 상태로 만든다 */
function sendFailed(draft: MockDraft, confirmedAt: string): MockDraft {
  setFieldValues(
    draft,
    draft.aiFields.map((f) => ({ fieldKey: f.fieldKey, value: f.value })),
  )
  draft.version = 1
  draft.status = 'SEND_FAILED'
  draft.confirmedAt = confirmedAt
  draft.confirmedBy = draft.staffId
  draft.copyText = copyTextOf(draft.status, draft.fields)
  return draft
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
    // 307호 이OO 의 보행 속도가 이틀째 평소보다 느리다(주의). 경보는 change 부터라 없다
    patterns: [
      {
        emrPatientId: 'p-lee',
        findingId: 'pf-lee-gait',
        item: 'gait_speed',
        level: 'watch',
        baseline: 0.92,
        current: 0.78,
        unit: 'm/s',
        startedOn: seoulDay(nowMs - 86_400_000),
        days: 2,
        quality: 'ok',
        judgedFor: seoulDay(nowMs - 86_400_000),
        summary: '보행 속도 0.92 → 0.78 m/s, 2일째',
        replay: false,
      },
    ],
    drafts: [
      // 라운딩 뒤 검토 대기 초안. 간호사 작성본은 비어 있고 AI 참고본만 있다
      mockDraft({
        draftId: 'dr-visit-kim-1',
        staffId: 'nurse-a',
        patientId: 'p-kim',
        templateType: 'ROUNDING',
        createdAt: ago(9),
        utterances: [
          ['NURSE', '김OO 님 우측위로 체위변경해 드릴게요.'],
          ['NURSE', '천골 부위 발적 있음.'],
        ],
        ai: {
          focus: '체위변경',
          data: '305호 2번 침상. 천골 부위 발적 있음.',
          action: '우측위로 체위변경함.',
          response: null,
        },
      }),
      // EMR 자동 전송이 실패해 직접 붙여 넣어야 하는 기록(SEND_FAILED)
      sendFailed(
        mockDraft({
          draftId: 'dr-visit-lee-1',
          staffId: 'nurse-b',
          patientId: 'p-lee',
          templateType: 'ROUNDING',
          createdAt: ago(42),
          utterances: [['NURSE', '이OO 님 활력징후 측정했고 특이사항 없습니다.']],
          ai: {
            focus: '활력징후',
            data: '307호 1번 침상. 활력징후 측정.',
            action: '활력징후 측정함.',
            response: '특이사항 없음.',
          },
        }),
        ago(40),
      ),
    ],
    dictations: [
      {
        id: 'dict-1',
        text: '체위변경함',
        staffId: 'nurse-a',
        candidates: [candidate(patients[0]), candidate(patients[1])],
        createdAt: ago(10),
      },
    ],
  }
}
