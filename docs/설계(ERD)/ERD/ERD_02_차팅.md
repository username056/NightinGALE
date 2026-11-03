# 차팅 ERD

- 구현 기준: 차팅 V3, `V6__charting_v3_storage.sql`
- 대상: `audio_asset`, `capture`, `capture_candidate_tag`, `utterance`, `draft`, `draft_field`, `draft_field_evidence`
- 기존 `alert`와, 아직 마이그레이션이 없는 `visit`(설계안, 방문 기능 VIS-01 작업에서 추가) 중 이번 변경과 직접 연결되는 관계만 함께 표시한다.
- 템플릿의 이름·필드 정의는 DB 테이블이 아니라 애플리케이션의 `TemplateCatalog`에서 관리한다.
- 원본 음성은 RustFS에 저장하고 `audio_asset`에는 비공개 객체 키와 검증 메타데이터만 저장한다.
- 보존·삭제 정책은 아직 확정하지 않았다. V3 FK에는 `ON DELETE CASCADE`를 사용하지 않는다.

## ERD

```mermaid
erDiagram
    alert |o--o{ capture : "낙상 후처리 구술"
    audio_asset ||--|| capture : "원본 음성"
    capture ||--o{ capture_candidate_tag : "환자 태그 후보"
    capture ||--o{ utterance : "화자 분리 STT"
    capture ||--o| draft : "차팅 초안"
    draft ||--o{ draft_field : "템플릿 필드 값"
    draft_field ||--o{ draft_field_evidence : "필드 근거"
    utterance ||--o{ draft_field_evidence : "근거 발화"

    alert {
        uuid id PK
    }
    visit {
        uuid id PK
        text staff_id
        text emr_patient_id
        timestamptz started_at
        timestamptz ended_at
    }
    audio_asset {
        uuid id PK
        text owner_staff_id UK "UK1"
        uuid client_upload_id UK "UK1"
        text object_key UK
        text mime_type
        bigint size_bytes
        bigint duration_ms "NULL"
        varchar checksum "base64 SHA-256, NULL"
        text status
        timestamptz created_at
        timestamptz updated_at
    }
    capture {
        uuid id PK
        text staff_id UK "UK1"
        uuid client_capture_id UK "UK1"
        uuid audio_asset_id FK, UK
        text template_type
        timestamptz captured_at
        uuid alert_id FK "NULL"
        timestamptz created_at
    }
    capture_candidate_tag {
        uuid id PK
        uuid capture_id FK, UK "UK1, UK2"
        integer candidate_order UK "UK1"
        text tag_id UK "UK2"
    }
    utterance {
        uuid id PK
        uuid capture_id FK, UK "UK1"
        integer sequence UK "UK1"
        text speaker_label
        text speaker
        text text
        bigint start_ms
        bigint end_ms
        double confidence "NULL"
        timestamptz created_at
    }
    draft {
        uuid id PK
        uuid capture_id FK, UK
        text status
        text emr_patient_id "NULL"
        text patient_match_status
        text patient_match_method "NULL"
        text patient_match_reason "NULL"
        text initial_match_status
        text initial_match_method "NULL"
        text initial_emr_patient_id "NULL"
        timestamptz confirmed_at "NULL"
        text confirmed_by "NULL"
        timestamptz copied_at "NULL"
        text copied_by "NULL"
        timestamptz created_at
        timestamptz updated_at
        integer version
    }
    draft_field {
        uuid id PK
        uuid draft_id FK, UK "UK1"
        uuid capture_id FK
        text field_key UK "UK1"
        text value "NULL"
        text source "NULL"
        text initial_value "NULL"
        text initial_source "NULL"
        timestamptz created_at
        timestamptz updated_at
    }
    draft_field_evidence {
        uuid id PK
        uuid draft_field_id FK, UK "UK1"
        uuid capture_id FK
        uuid utterance_id FK, UK "UK1"
        bigint start_ms UK "UK1"
        bigint end_ms UK "UK1"
    }
```

## 관계와 소유권

| 부모 → 자식 | 카디널리티 | FK | 의미 |
|---|---:|---|---|
| `audio_asset` → `capture` | 1:1 | `capture.audio_asset_id` (UK) | 한 음성 객체를 한 접수에서만 사용 |
| `alert` → `capture` | 1:N, 선택 | `capture.alert_id` | 낙상 후처리 구술일 때만 연결 |
| `capture` → `capture_candidate_tag` | 1:N | `capture_candidate_tag.capture_id` | Android가 가까운 순서로 보낸 태그 후보 |
| `capture` → `utterance` | 1:N | `utterance.capture_id` | 원본 음성의 시간순 화자 분리 STT |
| `capture` → `draft` | 1:0..1 | `draft.capture_id` (UK) | GMS 처리 전에는 초안이 없을 수 있음 |
| `draft` → `draft_field` | 1:N | `draft_field (draft_id, capture_id)` | `focus/data/action/response` 등 템플릿 필드 값 |
| `draft_field` → `draft_field_evidence` | 1:N | `draft_field_evidence (draft_field_id, capture_id)` | 한 필드가 여러 발화를 근거로 가질 수 있음 |
| `utterance` → `draft_field_evidence` | 1:N | `draft_field_evidence (utterance_id, capture_id)` | 근거 문장과 원본 음성 구간 재생 연결 |

`draft_field`와 `draft_field_evidence`의 `capture_id`는 상위의 `draft.capture_id`를 그대로 내려받은 값이다. 복합 FK로 묶어 필드와 근거 발화가 같은 접수에 속하게 한다. 다른 접수의 발화를 근거로 걸면 다른 환자의 대화가 근거로 재생되기 때문이다.

`visit`은 아직 마이그레이션이 없다(VIS-01에서 추가). 환자 매칭의 입력으로 사용할 수 있지만 V3 저장 모델에서는 `capture`와 직접 FK로 연결하지 않는다. 매칭 결과와 방식만 `draft`에 저장한다.

## 핵심 유일성·검증 규칙

| 테이블 | 규칙 | 목적 |
|---|---|---|
| `audio_asset` | `UNIQUE (owner_staff_id, client_upload_id)` | 음성 업로드 재시도 멱등성 |
| `capture` | `UNIQUE (staff_id, client_capture_id)` | 접수 재시도 멱등성 |
| `capture` | `UNIQUE (audio_asset_id)` | 음성 객체의 중복 접수 방지 |
| `capture` | `FOREIGN KEY (audio_asset_id, staff_id) → audio_asset (id, owner_staff_id)` | 다른 직원이 올린 음성 연결 방지 |
| `capture_candidate_tag` | `UNIQUE (capture_id, candidate_order)` | 후보 순서 중복 방지 |
| `capture_candidate_tag` | `UNIQUE (capture_id, tag_id)` | 동일 태그 중복 방지 |
| `utterance` | `UNIQUE (capture_id, sequence)` | 발화 순서 중복 방지 |
| `draft` | `UNIQUE (capture_id)` | 접수당 초안 최대 1개 |
| `draft_field` | `UNIQUE (draft_id, field_key)` | 필드 키 중복 방지 |
| `draft_field_evidence` | `UNIQUE (draft_field_id, utterance_id, start_ms, end_ms)` | 동일 근거 구간 중복 방지 |
| `draft_field` | `FOREIGN KEY (draft_id, capture_id) → draft (id, capture_id)` | 필드의 접수를 초안의 접수와 일치 |
| `draft_field_evidence` | `FOREIGN KEY (draft_field_id, capture_id) → draft_field (id, capture_id)`, `FOREIGN KEY (utterance_id, capture_id) → utterance (id, capture_id)` | 다른 접수의 발화를 근거로 연결 방지 |

- 발화·근거 구간은 `start_ms >= 0`, `end_ms >= start_ms`를 만족해야 한다.
- 근거 구간이 해당 발화 구간 안에 있는지는 테이블을 넘는 비교라 DB 제약이 아니라 `DraftFieldEvidence.link`에서 확인한다.
- STT 신뢰도는 NULL 또는 `0.0..1.0`이다. 서버는 이를 근거 표시·후처리 판단에 사용할 수 있고 의료 사실로 취급하지 않는다.
- `MATCHED`는 환자 ID와 매칭 방식이 모두 필요하다. `REVIEW_REQUIRED`에는 둘 다 없어야 한다.
- `DRAFT`가 아닌 초안은 `MATCHED`여야 한다. 환자가 배정되지 않은 초안은 확정할 수 없다(`PATIENT_NOT_ASSIGNED`).
- `DRAFT`가 아닌 초안은 `confirmed_at`·`confirmed_by`가, `COPIED` 초안은 `copied_at`·`copied_by`가 있어야 한다.
- `draft_field.value`와 `source`는 함께 있거나 함께 없어야 한다.
- `draft.initial_*`는 초안 생성 시 서버의 자동 매칭 결과다. 간호사가 환자를 교정해도 바꾸지 않으며 `MANUAL`은 들어가지 않는다. 형태 규칙은 `patient_match_*`와 같다.
- `draft_field.initial_value`·`initial_source`는 초안 생성 시 값이다. 간호사가 고쳐도 바꾸지 않으며 `NURSE_EDIT`는 들어가지 않는다. 둘은 함께 있거나 함께 없어야 한다.

## 지표용 불변 컬럼

계획서의 평가 지표를 확정 결과만으로는 계산할 수 없어 생성 시 값을 따로 남긴다. 두 컬럼 묶음은 insert 후 수정하지 않는다(엔티티 `updatable = false`).

| 지표 | 계산 |
|---|---|
| AI 초안 수정률 | 확정된 초안의 필드 중 `value IS DISTINCT FROM initial_value`인 비율 |
| 자동 매칭 교정률 | `initial_match_status = 'MATCHED'`인 초안 중 `emr_patient_id <> initial_emr_patient_id`인 비율 |
| 확인 필요 비율 | 전체 초안 중 `initial_match_status = 'REVIEW_REQUIRED'`인 비율 |
- `audio_asset.checksum`은 표준 Base64 SHA-256 44자 형식이다.

## 상태

- `audio_asset.status`: `UPLOAD_PENDING` / `READY` / `FAILED`
- `draft.status`: `DRAFT` / `CONFIRMED` / `COPIED` / `SENT` / `SEND_FAILED`
- `draft.patient_match_status`: `MATCHED` / `REVIEW_REQUIRED`
- `draft.patient_match_method`: `ACTIVE_VISIT` / `TAG_PROXIMITY` / `ALERT_PATIENT` / `MANUAL`

`CONFIRMED` 이후에도 `draft`와 `draft_field`는 상태 및 확정 결과를 남기기 위해 유지한다. 원문 텍스트와 원본 음성의 보존 기간·삭제 시점은 별도 정책이 확정되기 전까지 이 ERD에서 cascade 또는 자동 삭제로 표현하지 않는다.

## DB 밖의 참조

- `staff_id`, `owner_staff_id`, `confirmed_by`, `copied_by`, `emr_patient_id`는 외부 EMR 식별자라 FK를 두지 않는다.
- `capture_candidate_tag.tag_id`는 미등록 태그도 수신 원형 그대로 남기기 위해 장치 FK를 두지 않는다.
- 템플릿 정의(`name`, `label`, `required`, 표시 순서)는 코드의 `TemplateCatalog`가 제공하고 DB에는 `template_type`, `field_key`와 생성된 값만 저장한다.
