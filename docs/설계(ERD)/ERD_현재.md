# ERD (현재 DB)

- 기준: `dev` 8e228d2 (2026-11-13). 백엔드 Flyway `V1`~`V17`, Mock EMR `V1`~`V2`
- 원본: [backend/src/main/resources/db/migration/](../../backend/src/main/resources/db/migration/), [backend/mock-emr/src/main/resources/db/migration/](../../backend/mock-emr/src/main/resources/db/migration/)
- 그림: [ERD_현재.png](ERD_현재.png) (전체), 그림 원본과 다시 뽑는 명령은 [ERD_현재.html](ERD_현재.html)
- 같은 폴더의 `정리본/`·`ERD/`·`Schema/` 는 10-29 초안이다. 지금 DB 와 다르면 이 문서가 맞다 (아래 「초안과 달라진 점」)

![ERD](ERD_현재.png)

## 읽는 법

- 실선: DB 외래키(FK). 점선: FK 없이 값으로만 잇는 참조
- 환자·직원 원본은 우리 DB 에 없다. EMR 의 `emr_patient_id`(예: `P-0001`)·`staffId`(예: `N-001`)를 text 로 들고 있다
- 태그는 `tag_id`(= `device.code`, 예: `patient-tag-01`)로 들고 다닌다. 미등록 태그도 남기려고 FK 를 걸지 않았다
- `visit.ward_id`·`capture.ward_id` 는 JWT 의 병동 코드(= `ward.code`, 예: `ward-3`)다. `alert.ward_id`·`device.ward_id` 는 `ward.id`(uuid) FK 다
- Mock EMR 은 별도 앱·별도 DB(H2)다. 우리 서버와는 HTTP 로만 주고받는다

## 테이블 목록

| 영역 | 테이블 | 내용 | 추가 |
|---|---|---|---|
| 공통 | `ward` | 병동 | V2 |
| 공통 | `device` | 장치(환자 태그·간호사 폰·앵커) | V4 |
| 공통 | `patient_link` | EMR 환자 ↔ 환자 태그 연결 이력 | V4 |
| 공통 | `layout_version` | 병동 배치 설정 한 벌(도면·앵커·침상·출입문·설정값) | V13 |
| 공통 | `zone` | 구역 다각형(입원실·복도·화장실·출입문) | V13 |
| 경보 | `alert` | 낙상·이상 경보. 발생·첫 방문·현장 확인·종료를 한 행에 | V3 |
| 방문 | `visit` | 간호사 환자 방문(UWB 근접으로 시작·종료) | V15 |
| 낙상 | `accel_batch` | 태그 3축 가속도 원시값. 묶음당 1행 | V5 |
| 차팅 | `audio_asset` | RustFS 원본 음성 객체 메타데이터 | V6 |
| 차팅 | `capture` | 라운딩 대화 접수 1건 | V6 |
| 차팅 | `capture_candidate_tag` | 앱이 가까운 순서로 보낸 태그 후보 | V6 |
| 차팅 | `utterance` | 화자 분리 STT 발화 | V6 |
| 차팅 | `draft` | AI 초안과 확정·EMR 전송 상태 | V6 |
| 차팅 | `draft_field` | 초안 템플릿 필드 값 | V6 |
| 차팅 | `draft_field_evidence` | 필드 근거 발화와 재생 구간 | V6 |
| 이상행동 | `position_log` | 환자 태그 위치 이력(30일) | V16 |
| 이상행동 | `daily_mobility` | 하루 이동 지표(보행 속도·활동 반경) | V16 |
| 이상행동 | `behavior_finding` | 하루 판정 결과 | V16 |
| Mock EMR | `patient` | 환자(시드 `patients.json`) | EMR V1 |
| Mock EMR | `nursing_record` | 받은 간호기록 | EMR V1 |

`flyway_schema_history` 는 Flyway 가 만드는 표라 뺐다.

## 관계도 (Mermaid)

GitLab 에서 그대로 그려진다.

```mermaid
erDiagram
    ward ||--o{ device : "ward_id"
    ward ||--o{ layout_version : "ward_id"
    ward |o--o{ alert : "ward_id"
    layout_version ||--o{ zone : "layout_version_id"
    device ||--o{ patient_link : "device_id"
    device ||--o{ accel_batch : "device_id"
    device ||--o{ position_log : "device_id"
    device ||--o{ daily_mobility : "device_id"
    device ||--o{ behavior_finding : "device_id"
    visit |o--o{ alert : "confirm_visit_id"
    alert |o--o{ capture : "alert_id"
    audio_asset ||--o| capture : "audio_asset_id, staff_id"
    capture ||--o{ capture_candidate_tag : "capture_id"
    capture ||--o{ utterance : "capture_id"
    capture ||--o| draft : "capture_id"
    draft ||--o{ draft_field : "draft_id, capture_id"
    draft_field ||--o{ draft_field_evidence : "draft_field_id, capture_id"
    utterance ||--o{ draft_field_evidence : "utterance_id, capture_id"

    device ||..o{ alert : "tag_id = code"
    device ||..o{ visit : "tag_id = code"
    device ||..o{ capture_candidate_tag : "tag_id = code"
    EMR_patient ||--o{ EMR_nursing_record : "emr_patient_id"
    EMR_patient ||..o{ patient_link : "emr_patient_id"
    EMR_patient ||..o{ draft : "emr_patient_id"
    draft ||..o| EMR_nursing_record : "external_id = DRAFT-id"

    ward {
        uuid id PK
        text code UK "EMR 병동 ID (ward-3)"
        text name
        timestamptz created_at
    }
    device {
        uuid id PK
        text code UK "patient-tag-01, anchor-A, nurse1"
        text kind "patient_tag / nurse_phone / anchor"
        text board "c33_shield / stella / phone"
        text uwb_addr
        uuid ward_id FK
        text staff_id "nurse_phone 의 EMR staffId"
        numeric ref_height_m
        smallint battery_pct
        timestamptz last_seen_at
        timestamptz created_at
    }
    patient_link {
        uuid id PK
        text emr_patient_id "EMR 환자 ID"
        uuid device_id FK
        timestamptz linked_at
        timestamptz unlinked_at "NULL 이면 활성"
    }
    layout_version {
        uuid id PK
        uuid ward_id FK
        text version UK "config_version"
        float8 bounds_min_x_m
        float8 bounds_min_y_m
        float8 bounds_max_x_m
        float8 bounds_max_y_m
        jsonb extras "도면·앵커·침상·출입문·설정"
        boolean active "병동당 하나"
        timestamptz created_at
    }
    zone {
        uuid id PK
        uuid layout_version_id FK
        integer seq "앞에서부터 처음 맞는 구역"
        text code "room-101, corridor"
        text kind "room / corridor / toilet / exit"
        text name
        text room_name "EMR roomName"
        jsonb polygon "[[x,y],...] m"
    }
    alert {
        uuid id PK
        text event_id UK
        text type "FALL / FALL_SUSPECT / BEHAVIOR"
        text status "OPEN / CONFIRMED / CLOSED"
        text tag_id
        text emr_patient_id
        text device_serial
        uuid ward_id FK
        text room_name
        smallint bed_no
        boolean fall_high_risk
        jsonb payload
        text source "AUTO / MANUAL / REPLAY"
        timestamptz occurred_at
        timestamptz arrived_at
        text arrived_by
        timestamptz confirmed_at
        text confirmed_by
        uuid confirm_visit_id FK
        text result "FALL / NOT_FALL ..."
        timestamptz closed_at
        timestamptz created_at
        timestamptz updated_at
        integer version
    }
    visit {
        uuid id PK
        text staff_id
        text nurse_name
        text ward_id "ward.code"
        text tag_id
        text emr_patient_id
        timestamptz started_at
        timestamptz ended_at
        text end_type "REQUESTED / TIMEOUT"
        text source "AUTO / MANUAL / REPLAY"
        timestamptz created_at
    }
    accel_batch {
        uuid id PK
        uuid device_id FK
        text boot_id
        bigint seq_from
        bigint seq_to
        smallint sample_count
        bigint_arr seq
        bigint_arr t_ms
        real_arr ax_g
        real_arr ay_g
        real_arr az_g
        smallint range_g
        text placement
        timestamptz measured_at
        timestamptz received_at
        text gateway_id
        text source "AUTO / REPLAY"
    }
    audio_asset {
        uuid id PK
        text owner_staff_id
        uuid client_upload_id
        text object_key UK "RustFS 객체 키"
        text mime_type
        bigint size_bytes
        bigint duration_ms
        varchar checksum "SHA-256 base64"
        text status "UPLOAD_PENDING / READY / FAILED / DELETED"
        timestamptz deleted_at
        text deleted_by
        timestamptz object_deleted_at
        timestamptz created_at
        timestamptz updated_at
    }
    capture {
        uuid id PK
        text staff_id FK
        uuid client_capture_id
        uuid audio_asset_id FK
        text template_type "ROUNDING / FALL_FOLLOWUP"
        timestamptz captured_at
        uuid alert_id FK
        text ward_id "ward.code"
        integer generation_attempt
        timestamptz next_generation_at
        timestamptz created_at
    }
    capture_candidate_tag {
        uuid id PK
        uuid capture_id FK
        integer candidate_order
        text tag_id
    }
    utterance {
        uuid id PK
        uuid capture_id FK
        integer sequence
        text speaker_label
        text speaker "NURSE / PATIENT / OTHER / UNKNOWN"
        text text
        bigint start_ms
        bigint end_ms
        float8 confidence
        timestamptz created_at
    }
    draft {
        uuid id PK
        uuid capture_id FK
        text status "DRAFT ... SENT / COPIED"
        text emr_patient_id
        text patient_match_status "MATCHED / REVIEW_REQUIRED"
        text patient_match_method
        text patient_match_reason
        text initial_match_status
        text initial_match_method
        text initial_emr_patient_id
        timestamptz confirmed_at
        text confirmed_by
        timestamptz copied_at
        text copied_by
        integer send_attempt
        integer prepare_attempt
        boolean send_uncertain
        timestamptz sending_started_at
        timestamptz next_send_at
        timestamptz next_prepare_at
        timestamptz sent_at
        text emr_record_id UK "EMR-REC-n"
        text send_error
        timestamptz resend_requested_at
        text resend_requested_by
        text generation_outcome
        integer generation_attempt
        timestamptz next_generation_at
        integer generation_revision
        timestamptz created_at
        timestamptz updated_at
        integer version
    }
    draft_field {
        uuid id PK
        uuid draft_id FK
        uuid capture_id FK
        text field_key
        text value
        text source "LLM / FALLBACK / PATIENT_INFO / NURSE_EDIT"
        text initial_value
        text initial_source
        timestamptz created_at
        timestamptz updated_at
    }
    draft_field_evidence {
        uuid id PK
        uuid draft_field_id FK
        uuid capture_id FK
        uuid utterance_id FK
        bigint start_ms
        bigint end_ms
    }
    position_log {
        bigint id PK
        uuid device_id FK
        timestamptz measured_at
        real x_m
        real y_m
        text zone_id "zone.code"
        text state "valid / degraded"
        text source "AUTO / REPLAY"
    }
    daily_mobility {
        uuid id PK
        uuid device_id FK
        text emr_patient_id
        date day
        numeric gait_speed_mps
        numeric gait_speed_cv
        integer n_gait_segments
        numeric sustained_walk_m
        numeric total_distance_m
        numeric radius_m
        integer zones_visited
        integer valid_min
        text quality "ok / insufficient"
        timestamptz created_at
        timestamptz updated_at
    }
    behavior_finding {
        uuid id PK
        text emr_patient_id
        uuid device_id FK
        date day
        text item "gait_speed / activity_range"
        text level "watch / change / recovered"
        numeric baseline_mean
        numeric baseline_sd
        smallint baseline_days
        numeric current_value
        text unit
        numeric cum7
        date started_on
        smallint days
        text quality
        text_arr rules "R1~R4"
        jsonb evidence
        timestamptz created_at
        timestamptz updated_at
    }
    EMR_patient {
        varchar emr_patient_id PK
        varchar ward_id
        varchar name
        date birth_date
        varchar sex
        varchar room_name
        integer bed_no
        boolean fall_high_risk
        varchar diagnosis
        date admitted_at
        varchar status
        timestamptz updated_at
    }
    EMR_nursing_record {
        bigint record_no PK "시퀀스 1001부터"
        varchar external_id UK "DRAFT-draftId"
        varchar emr_patient_id FK
        varchar author_staff_id
        timestamptz recorded_at
        varchar template_type
        clob fields_json
        varchar source
        timestamptz created_at
    }
```

타입 표기: `float8` = double precision, `bigint_arr`·`real_arr`·`text_arr` = 배열(`bigint[]` 등). Mermaid 가 `[]` 를 못 써서 바꿔 적었다.

## 테이블 명세

컬럼 설명은 각 마이그레이션의 `COMMENT ON` 과 같다. 여기에는 키·제약과 상태 흐름만 적는다.

### 공통

| 테이블 | 키·제약 | 비고 |
|---|---|---|
| `ward` | PK `id`, UK `code` | 시드: `ward-3`(3병동), `ward-2`(2병동) |
| `device` | PK `id`, UK `code`, FK `ward_id → ward` | 시드: `patient-tag-01`~`03`(stella, ward-3). `last_seen_at` 은 몇 초 간격으로만 갱신 |
| `patient_link` | PK `id`, FK `device_id → device`, 부분 UK `device_id WHERE unlinked_at IS NULL` | 태그 하나에 활성 환자 한 명. 끊을 때 `unlinked_at` 만 채운다(이력 보존) |
| `layout_version` | PK `id`, UK `version`, FK `ward_id → ward`, 부분 UK `ward_id WHERE active` | 바꾸면 새 행(불변). 병동당 활성 하나. 시드 `lab-2026-11-09-v4` |
| `zone` | PK `id`, FK `layout_version_id`, UK `(layout_version_id, code)` | `seq` 순서로 처음 맞는 구역을 쓴다. V17 에서 `room-101` 221호, `room-303` 222호로 이름 변경 |

### 경보·방문

| 테이블 | 키·제약 | 비고 |
|---|---|---|
| `alert` | PK `id`, UK `event_id`, FK `ward_id → ward`, FK `confirm_visit_id → visit`, CHECK `CLOSED → closed_at 필수` | 낙관적 잠금 `version`. 병실·침상·고위험 여부는 발생 당시 값을 복사해 둔다 |
| `visit` | PK `id`, CHECK `source`·`end_type`, `ended_at` 과 `end_type` 은 같이 채움 | 부분 UK: 같은 간호사·환자의 열린 방문 하나, 환자 미정이면 같은 간호사·태그로 하나. 30분 지나면 `TIMEOUT` |

경보 상태 흐름

```
FALL     : OPEN ─(현장 확인 result=FALL)→ CONFIRMED ─(낙상 후처리 초안 확정)→ CLOSED
NOT_FALL : OPEN ─(현장 확인 result=NOT_FALL)→ CLOSED
```

방문이 시작되면 그 환자의 열린 경보에 첫 도착(`arrived_at`·`arrived_by`)을 남긴다.

### 낙상

| 테이블 | 키·제약 | 비고 |
|---|---|---|
| `accel_batch` | PK `id`, FK `device_id → device`, UK `(device_id, boot_id, seq_from)` | 50 Hz 라 샘플당 1행이 아니라 묶음당 1행(축별 배열). 중복 샘플은 `seq` 로 걸러 넣는다. `measured_at` 은 게이트웨이 시계 동기 전이면 NULL |

### 차팅

| 테이블 | 키·제약 | 비고 |
|---|---|---|
| `audio_asset` | PK `id`, UK `object_key`, UK `(owner_staff_id, client_upload_id)`, CHECK MIME·크기(≤100 MB)·체크섬 | 원본 음성은 RustFS, DB 는 키·검증값만. 폐기하면 행은 `DELETED` 로 남기고 객체 삭제를 `object_deleted_at` 으로 확인 |
| `capture` | PK `id`, UK `(staff_id, client_capture_id)`, UK `audio_asset_id`, 복합 FK `(audio_asset_id, staff_id) → audio_asset(id, owner_staff_id)`, FK `alert_id → alert` | 같은 직원이 올린 음성만 연결된다. `FALL_FOLLOWUP` 은 낙상 경보와 연결 |
| `capture_candidate_tag` | PK `id`, FK `capture_id`, UK `(capture_id, candidate_order)`·`(capture_id, tag_id)` | 앱이 가까운 순서로 보낸 태그 |
| `utterance` | PK `id`, FK `capture_id`, UK `(capture_id, sequence)` | 화자 `NURSE / PATIENT / OTHER / UNKNOWN` |
| `draft` | PK `id`, UK `capture_id`(접수당 초안 하나), UK `emr_record_id`, CHECK 다수 | 환자 미정(`REVIEW_REQUIRED`)이면 확정 불가. `initial_*` 은 자동 매칭 결과로 고치지 않는다(정확도 지표) |
| `draft_field` | PK `id`, 복합 FK `(draft_id, capture_id) → draft`, UK `(draft_id, field_key)` | 라벨·필수·순서는 코드 `TemplateCatalog`. `initial_value` 와 `value` 를 비교해 AI 초안 수정률을 본다 |
| `draft_field_evidence` | PK `id`, 복합 FK `(draft_field_id, capture_id)`·`(utterance_id, capture_id)` | 필드와 근거 발화가 같은 접수에 속함을 DB 가 보장 |

초안 상태 흐름

```
DRAFT ─(간호사 확정)→ CONFIRMED ─(전송 선점)→ SENDING ─┬→ SENT          (EMR 저장 확인)
                                                     ├→ SEND_FAILED ─(수동 복사)→ COPIED
                                                     └→ SEND_UNKNOWN ─(다시 보내기)→ SENDING
DRAFT ─(확정 전 폐기)→ 초안·발화·접수 물리 삭제, audio_asset 만 DELETED 로 남김
```

- 전송은 같은 `externalId`(`DRAFT-{draft.id}`)로 보내 EMR 에 중복 저장되지 않는다
- 한 번이라도 저장 여부를 몰랐으면(`send_uncertain = true`) 수동 복사를 열지 않는다(DB CHECK)
- 회수 스케줄러용 부분 인덱스 4개: `CONFIRMED`, 재시도 대기, lease 만료, 다시 보내기 요청

### 이상행동

| 테이블 | 키·제약 | 비고 |
|---|---|---|
| `position_log` | PK `id`(bigserial), FK `device_id → device`, CHECK `state`·`source` | 위치 서버가 MQTT 로 보낸 환자 태그 위치. 이동 1 Hz, 정지 0.1 Hz. 30일 뒤 삭제. 간호사 폰 위치는 저장하지 않는다 |
| `daily_mobility` | PK `id`, FK `device_id`, UK `(device_id, day)` | 02:00 에 전날 집계. 위치가 있는 분이 240분 미만이면 `insufficient` |
| `behavior_finding` | PK `id`, FK `device_id`, UK `(emr_patient_id, item, day)` | 직전 14일 기준선과 비교. 경보(`alert`)는 만들지 않고 웹 카드로만 보인다 |

### Mock EMR (H2, 별도 앱)

| 테이블 | 키·제약 | 비고 |
|---|---|---|
| `patient` | PK `emr_patient_id` | DB 가 비었을 때 `patients.json` 시드로 채운다 |
| `nursing_record` | PK `record_no`, UK `external_id`, FK `emr_patient_id → patient` | 기록 ID 는 `EMR-REC-{record_no}`. 시퀀스가 1001 부터라 초기화해도 번호를 다시 쓰지 않는다 |

## 공통 규칙

- 이름 snake_case, PK `id uuid DEFAULT gen_random_uuid()` (`position_log` 만 bigserial)
- 시각은 `timestamptz`(UTC). 측정 시각과 서버 수신 시각은 컬럼을 나눈다
- 값 목록은 text + CHECK(차팅·방문·이상행동) 또는 COMMENT(경보·장치)
- 이미 병합된 마이그레이션은 고치지 않고 새 버전을 추가한다
- 보존 정책이 정해지지 않아 FK 는 모두 기본 NO ACTION(연쇄 삭제 없음)

## 초안과 달라진 점

10-29 초안(`정리본/`·`ERD/`·`Schema/`) 대비

| 초안 | 지금 |
|---|---|
| `range_measurement`·`position`·`position_anchor`·`anchor` 테이블 | 만들지 않았다. 거리 측정·위치 계산은 파이썬 위치 서버가 MQTT 로 처리하고, DB 에는 환자 위치 이력 `position_log` 만 쌓는다. 앵커 좌표는 `layout_version.extras` |
| `accel_sample` (샘플당 1행) | `accel_batch` (묶음당 1행, 축별 배열) |
| `radar_observation` | 만들지 않았다. mmWave 는 받아서 낙상 경보 보류·확인에만 쓰고 저장하지 않는다 |
| 차팅 `visit`·`capture`·`utterance`·`draft`·`draft_field` | `audio_asset`·`capture_candidate_tag`·`draft_field_evidence` 를 더하고, 초안에 EMR 자동 전송 상태·재생성 컬럼을 더했다. `visit` 은 차팅이 아니라 방문 기록(V15)으로 따로 만들었다 |
| (없음) | 이상행동 `daily_mobility`·`behavior_finding` |
