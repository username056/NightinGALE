// 목 EMR 간호기록. 서버 GET /api/patients/{id}/nursing-records(백엔드 EmrNursingRecordResponse)와 같은 모양이다.
// 병동에서 EMR 에 직접 쓴 지난 기록(출처 EMR)을 시드로 두고, 목에서 확정한 초안이 EMR 전송에 성공하면
// 우리가 보낸 기록(출처 NIGHTINGALE)으로 더한다. 실제로는 서버가 Mock EMR 에서 읽어 온다.
import type { EmrNursingRecord } from '../api/emr.ts'
import type { Draft, TemplateType } from '../api/types.ts'

/** 목이 들고 있는 기록. 어느 환자 기록인지만 더 있다(응답에서는 뺀다) */
export type MockNursingRecord = EmrNursingRecord & { emrPatientId: string }

/** 백엔드 TemplateCatalog 의 표시 이름 */
const TEMPLATE_NAME: Record<TemplateType, string> = {
  ROUNDING: '라운딩',
  FALL_FOLLOWUP: '낙상 후속 기록',
}

/** 백엔드 TemplateCatalog 의 칸 이름(FOCUS_DAR) */
const LABEL: Record<string, string> = {
  focus: 'Focus',
  data: 'D (Data)',
  action: 'A (Action)',
  response: 'R (Response)',
}

/** 기록 번호는 Mock EMR 처럼 1001 부터 */
const FIRST_RECORD_NO = 1001

type Dar = [focus: string, data: string, action: string, response: string]

interface SeedEntry {
  emrPatientId: string
  authorStaffId: string
  authorName: string
  /** 목을 켠 시각에서 몇 시간 전 */
  hoursAgo: number
  templateType: TemplateType
  dar: Dar
}

// 목 환자(seed.ts)에 맞춘 지난 기록. 김영자 천골 발적, 박정숙 낙상 고위험·배회, 이순자 보행 속도 저하
const SEED: SeedEntry[] = [
  {
    emrPatientId: 'p-kim',
    authorStaffId: 'nurse-b',
    authorName: '간호사 B',
    hoursAgo: 50,
    templateType: 'ROUNDING',
    dar: [
      '피부 발적',
      '천골 부위 2×2cm 발적. 누르면 하얘졌다가 돌아옴. 욕창 위험 평가(Braden) 15점.',
      '2시간마다 체위를 바꿈. 에어매트 깔고 피부 보호 크림 바름.',
      '다음 라운딩 때 발적 크기 변화 없음.',
    ],
  },
  {
    emrPatientId: 'p-kim',
    authorStaffId: 'nurse-a',
    authorName: '간호사 A',
    hoursAgo: 27,
    templateType: 'ROUNDING',
    dar: [
      '통증',
      '허리 통증 호소. 통증 점수(NRS) 5점.',
      '처방된 진통제 투여하고 베개로 자세를 받쳐 드림.',
      '1시간 뒤 NRS 2점으로 줄어듦.',
    ],
  },
  {
    emrPatientId: 'p-park',
    authorStaffId: 'nurse-a',
    authorName: '간호사 A',
    hoursAgo: 46,
    templateType: 'FALL_FOLLOWUP',
    dar: [
      '낙상',
      '새벽 화장실 다녀오다 침상 옆에서 미끄러져 앉은 채로 발견. 머리 부딪힘 없음. 의식 명료.',
      '활력징후 측정하고 담당의에게 알림. 침상 난간 올리고 야간 조명 켜 둠.',
      '2시간 뒤 다시 볼 때 통증·새 증상 없음.',
    ],
  },
  {
    emrPatientId: 'p-park',
    authorStaffId: 'nurse-b',
    authorName: '간호사 B',
    hoursAgo: 22,
    templateType: 'ROUNDING',
    dar: [
      '야간 배회',
      '밤 11시쯤 병실을 나와 복도 끝 출입문 쪽으로 걸어감. 집에 가야 한다고 말함.',
      '병실로 모시고 가 화장실 다녀오게 한 뒤 침상에 눕게 함.',
      '30분 뒤 볼 때 잠들어 있음.',
    ],
  },
  {
    emrPatientId: 'p-lee',
    authorStaffId: 'nurse-b',
    authorName: '간호사 B',
    hoursAgo: 30,
    templateType: 'ROUNDING',
    dar: [
      '보행 장애',
      '복도 걷기 때 보폭이 줄고 걸음이 느려짐. 어지러움은 없다고 함.',
      '보행기 쓰도록 안내하고 걷기 때 곁에서 함께 걸음.',
      '보행기로 복도 한 바퀴 안전하게 걸음.',
    ],
  },
]

/** 시드 기록을 만든다. 번호는 간호 일시 순으로 붙인다(Mock EMR 시드와 같음) */
export function seedNursingRecords(nowMs: number): MockNursingRecord[] {
  return [...SEED]
    .sort((a, b) => b.hoursAgo - a.hoursAgo)
    .map((entry, i) => ({
      emrPatientId: entry.emrPatientId,
      recordId: `EMR-REC-${FIRST_RECORD_NO + i}`,
      templateType: entry.templateType,
      templateName: TEMPLATE_NAME[entry.templateType],
      recordedAt: new Date(nowMs - entry.hoursAgo * 3_600_000).toISOString(),
      authorStaffId: entry.authorStaffId,
      authorName: entry.authorName,
      source: 'EMR',
      fields: (['focus', 'data', 'action', 'response'] as const).map((key, j) => ({
        fieldKey: key,
        label: LABEL[key],
        value: entry.dar[j],
      })),
    }))
}

/**
 * EMR 전송에 성공한 초안을 우리가 보낸 기록으로 만든다. 서버(DraftSendPayloadReader)처럼 작성자는 확정한 간호사,
 * 칸은 간호사 작성본 그대로다. 서버는 간호 일시로 구술 시각을 보내지만, 목은 초안 응답에 구술 시각이 없어 확정 시각을 쓴다
 */
export function sentNursingRecord(
  draft: Draft,
  recordNo: number,
  authorName: string | null,
): MockNursingRecord {
  return {
    emrPatientId: draft.patientMatch.patientId ?? '',
    recordId: `EMR-REC-${recordNo}`,
    templateType: draft.templateType,
    templateName: TEMPLATE_NAME[draft.templateType],
    recordedAt: draft.confirmedAt ?? new Date(0).toISOString(),
    authorStaffId: draft.confirmedBy ?? draft.staffId,
    authorName,
    source: 'NIGHTINGALE',
    fields: draft.fields.map((f) => ({
      fieldKey: f.fieldKey,
      label: LABEL[f.fieldKey] ?? f.fieldKey,
      value: f.value,
    })),
  }
}

/** 다음 기록 번호. 기록 번호는 다시 쓰지 않는다(Mock EMR 742) */
export function nextRecordNo(records: MockNursingRecord[]): number {
  const numbers = records.map((r) => Number(r.recordId.replace('EMR-REC-', '')))
  return Math.max(FIRST_RECORD_NO - 1, ...numbers) + 1
}

/** 환자 기록을 간호 일시 최신순으로. 응답에서는 목 전용 값을 뺀다 */
export function nursingRecordsOf(
  records: MockNursingRecord[],
  emrPatientId: string,
): EmrNursingRecord[] {
  return records
    .filter((r) => r.emrPatientId === emrPatientId)
    .sort((a, b) => Date.parse(b.recordedAt) - Date.parse(a.recordedAt))
    .map((record) => {
      const copy: Partial<MockNursingRecord> = structuredClone(record)
      delete copy.emrPatientId
      return copy as EmrNursingRecord
    })
}
