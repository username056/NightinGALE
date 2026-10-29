# 차팅 ERD

- 명세: [02_차팅.md](../정리본/02_차팅.md)
- 대상: `alert`, `visit`, `capture`, `utterance`, `draft`, `draft_field`
- `template`은 DB 테이블로 둘지 미정이라 ERD에 없음(02_차팅.md CH-20)
- 공통 엔티티 `ward`는 참조되는 키 컬럼만 표시. 전체 속성은 [ERD_00_공통.md](ERD_00_공통.md)
- 표기는 [ERD_00_공통.md](ERD_00_공통.md#표기)와 같음. 왼쪽이 부모, 오른쪽이 자식, 모든 관계선은 실선

## ERD

```mermaid
erDiagram
    alert |o--o{ capture : "낙상 후처리 구술"
    alert |o--o{ draft : "낙상 후처리 초안"
    capture ||--o{ utterance : "구술을 이루는 발화"
    capture ||--o| draft : "구술로 만든 초안"
    draft ||--o{ draft_field : "초안의 칸별 값"
    ward |o--o{ alert : "경보가 난 병동"

    ward {
        uuid id PK
        text code UK
    }
    alert {
        uuid id PK
        text event_id UK "보낸 쪽 이벤트 ID"
        text type
        text status
        text tag_id "태그 코드, FK 미확정"
        text emr_patient_id "EMR 환자 ID"
        text device_serial
        uuid ward_id FK "→ ward.id, NULL"
        text room_name "발생 당시 병실"
        smallint bed_no "발생 당시 침상"
        boolean fall_high_risk "발생 당시 낙상 고위험"
        jsonb payload
        text source
        timestamptz occurred_at
        timestamptz arrived_at
        text arrived_by "EMR staffId"
        timestamptz confirmed_at
        text confirmed_by "EMR staffId"
        text result
        timestamptz closed_at
        timestamptz created_at
        timestamptz updated_at
        integer version
    }
    visit {
        uuid id PK
        text staff_id "EMR staffId"
        text tag_id "태그 코드, FK 미확정"
        text emr_patient_id "EMR 환자 ID"
        timestamptz started_at
        timestamptz ended_at
        text end_type
        text source
    }
    capture {
        uuid id PK
        text staff_id "EMR staffId"
        timestamptz captured_at
        text template_type
        uuid alert_id FK "→ alert.id, NULL"
        text process_status
        timestamptz created_at
    }
    utterance {
        uuid id PK
        uuid capture_id FK, UK "→ capture.id, NOT NULL, UK1"
        integer seq UK "UK1"
        text speaker
        text text
        integer start_sec
        integer revision UK "UK1, 0 = 원문"
    }
    draft {
        uuid id PK
        uuid capture_id FK, UK "→ capture.id, NOT NULL"
        text staff_id "EMR staffId"
        text emr_patient_id "EMR 환자 ID"
        boolean needs_patient
        text template_type
        text status
        uuid alert_id FK "→ alert.id, NULL"
        text location
        text external_id UK
        text emr_record_id
        timestamptz confirmed_at
        timestamptz sent_at
        timestamptz created_at
        timestamptz updated_at
        integer version
    }
    draft_field {
        uuid id PK
        uuid draft_id FK, UK "→ draft.id, NOT NULL, UK1"
        text key UK "UK1"
        text value
    }
```

## 관계

| 관계선 | 의미 | 유형 | 부모 쪽 | 자식 쪽 | FK 컬럼 |
|---|---|---|---|---|---|
| alert → capture | 낙상 후처리 구술 | 1:N | 선택 | 0..N | capture.alert_id (NULL 허용) |
| alert → draft | 낙상 후처리 초안 | 1:N (아래 설명) | 선택 | 0..N | draft.alert_id (NULL 허용, UK 없음) |
| capture → utterance | 구술을 이루는 발화 | 1:N | 필수 | 0..N | utterance.capture_id |
| capture → draft | 구술로 만든 초안 | 1:1 | 필수 | 0..1 (처리 전에는 초안 없음) | draft.capture_id (NOT NULL, UK) |
| draft → draft_field | 초안의 칸별 값 | 1:N | 필수 | 0..N | draft_field.draft_id |
| ward → alert | 경보가 난 병동. 환자 미확인 경보도 병동별 조회 | 1:N | 선택 | 0..N | alert.ward_id (NULL 허용) |

- **alert → draft**: 정리본은 "Alert 1 — 0..1 Draft"로 적었다. 그러나 같은 정리본의 "Alert 1 — 0..N Capture"와 "Capture 1 — 1 Draft"를 함께 따르면 경보 하나에 초안이 여럿 생길 수 있어 모순이다(02_차팅.md CH-10). 명세는 `draft.alert_id`에 UK를 걸지 않았으므로 FK와 맞게 1:N으로 그렸다. 0..1로 정하면 `draft.alert_id`에 UK를 추가하고 선을 `|o--o|`로 바꾼다.
- **draft → draft_field**: 관계는 정리본에 있지만, `draft_field`를 테이블로 둘지 `draft`의 JSON 컬럼으로 둘지는 미정이다(CH-19). JSON으로 정하면 이 엔티티와 선이 함께 빠진다.
- **capture → utterance**: 정리본은 1 : N이다. 발화 0개를 허용할지는 정하지 않았다(설계 제안 0..N).

## 키

| 테이블 | 키 | 컬럼 | 비고 |
|---|---|---|---|
| alert | UK | event_id | 중복 방지 |
| utterance | UK1 | (capture_id, seq, revision) | 설계 제안. 원문 보존, 정정은 revision을 올린 새 행(수정 요청, CH-27) |
| draft | UK | capture_id | 구술 1건당 초안 1건 |
| draft | UK | external_id | EMR 중복 방지 키. 설계 제안 |
| draft_field | UK1 | (draft_id, key) | 설계 제안 |
| visit | 부분 유일 인덱스 | (staff_id) WHERE ended_at IS NULL | 간호사당 열린 방문 하나(정리본 제약) |

## 그리지 않은 관계

| 관계 | 컬럼 | 그리지 않은 이유 | 근거 |
|---|---|---|---|
| device → alert | alert.tag_id | 정리본은 태그 코드 문자열. `device.code`(UK)를 참조할지, `device.id`(uuid) FK로 바꿀지, FK 없이 둘지 미정 | 02_차팅.md CH-3, 00_공통.md CM-14 |
| device → visit | visit.tag_id | 위와 같음 | CH-3 |
| visit ↔ alert | 없음 | 열린 경보 환자의 방문이 시작되면 `alert.arrived_at`·`arrived_by`를 채우는 업무 규칙만 있고 FK는 없음 | 02_차팅.md 2.2 |
| zone → alert | alert.room_name, bed_no | 발생 당시 병실·침상 값을 복사해 두므로 FK 없음(환자가 옮겨도 그대로) | 02_차팅.md CH-8 |
| visit ↔ capture | 없음 | 정리본에 연결이 없음. 차팅 계획서의 RecordMeta 출처(visitId)는 정리본에 없음 | CH-22 |
| capture → 근접 후보 태그 | capture.candidate_tag_ids | 별도 테이블로 둘지 JSON 컬럼으로 둘지 미정이라 컬럼도 표시하지 않음 | CH-14 |
| template → capture, draft | template_type | template을 DB 테이블로 둘지 미정 | CH-20 |
| utterance → draft, draft_field | 없음 | "초안 근거 연결에 사용"이라고만 적혀 있고 연결 구조가 없음 | CH-17 |
| EMR 환자·직원 → 모든 테이블 | emr_patient_id, staff_id, arrived_by, confirmed_by | EMR은 DB 밖. 문자열 참조만 함 | 02_차팅.md 3절 |
