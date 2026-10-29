# 낙상 ERD

- 명세: [03_낙상.md](../정리본/03_낙상.md)
- 대상: `accel_sample`, `radar_observation`. 낙상 의심 사건은 차팅의 `alert`(`type = FALL_SUSPECT`)에 저장
- 공통 엔티티(`device`, `patient_link`, `ward`)와 `alert`는 이 영역과 관련된 컬럼만 표시. 전체 속성은 [ERD_00_공통.md](ERD_00_공통.md), [ERD_02_차팅.md](ERD_02_차팅.md)
- 표기는 [ERD_00_공통.md](ERD_00_공통.md#표기)와 같음. 왼쪽이 부모, 오른쪽이 자식, 모든 관계선은 실선

## ERD

```mermaid
erDiagram
    device ||--o{ accel_sample : "환자 태그의 가속도 샘플"
    device ||--o{ patient_link : "환자 태그의 연결 이력"
    ward |o--o{ alert : "경보가 난 병동"

    ward {
        uuid id PK
        text code UK
    }
    device {
        uuid id PK
        text code UK
        text kind
    }
    patient_link {
        uuid id PK
        text emr_patient_id "EMR 환자 ID"
        uuid device_id FK "→ device.id, NOT NULL"
        timestamptz linked_at
        timestamptz unlinked_at
    }
    accel_sample {
        uuid id PK
        uuid device_id FK, UK "→ device.id, NOT NULL, UK1"
        text boot_id UK "UK1"
        bigint seq UK "UK1"
        bigint measured_monotonic_ms
        timestamptz measured_at
        timestamptz received_at
        real ax_g
        real ay_g
        real az_g
        smallint range_g
        text placement
        text quality
        text session_id
    }
    radar_observation {
        uuid id PK
        uuid sensor_device_id "C4001, FK 미확정"
        uuid zone_id "FK 미확정"
        timestamptz measured_at
        timestamptz received_at
        text mode
        boolean valid
        boolean presence
        numeric distance_m
        numeric speed_mps
        integer energy
        text raw
    }
    alert {
        uuid id PK
        text event_id UK
        text type "FALL_SUSPECT"
        text status
        text tag_id "태그 코드, FK 미확정"
        text emr_patient_id "EMR 환자 ID"
        uuid ward_id FK "→ ward.id, NULL"
        text room_name "발생 당시 병실"
        smallint bed_no "발생 당시 침상"
        boolean fall_high_risk "발생 당시 낙상 고위험"
        jsonb payload "score, model_version"
        timestamptz occurred_at
        text result "FALL, NOT_FALL"
        timestamptz created_at
    }
```

## 관계

| 관계선 | 의미 | 유형 | 부모 쪽 | 자식 쪽 | FK 컬럼 |
|---|---|---|---|---|---|
| device → accel_sample | 환자 태그(`kind = patient_tag`)의 가속도 샘플 | 1:N | 필수 | 0..N | accel_sample.device_id |
| device → patient_link | 환자 태그의 연결 이력. 샘플의 착용자를 찾을 때 씀 | 1:N | 필수 | 0..N | patient_link.device_id |
| ward → alert | 낙상 의심 경보가 난 병동(태그의 `device.ward_id`) | 1:N | 선택 | 0..N | alert.ward_id (NULL 허용) |

- `accel_sample`은 테이블 구조와 FK가 명세에 있지만, 원시 가속도를 backend DB에 저장할지는 팀 합의 전이다(03_낙상.md FL-1). 저장하지 않기로 하면 이 엔티티와 선이 함께 빠진다.

## 키

| 테이블 | 키 | 컬럼 | 비고 |
|---|---|---|---|
| accel_sample | UK1 | (device_id, boot_id, seq) | 중복·재부팅 구분(낙상 계획서 5.3) |
| alert | UK | event_id | 낙상 의심은 `태그 코드 + boot_id + 첫 경보 창의 마지막 seq`로 만드는 안(설계 제안) |
| patient_link | 부분 유일 인덱스 | (device_id) WHERE unlinked_at IS NULL | 공통과 같음 |

## 그리지 않은 관계

| 관계 | 컬럼 | 그리지 않은 이유 | 근거 |
|---|---|---|---|
| device → radar_observation | radar_observation.sensor_device_id | C4001을 장치로 등록하려면 `device.kind`에 센서 값이 필요한데 정리본에 없음. C4001 채택 여부도 미정 | 03_낙상.md FL-6, 00_공통.md CM-7 |
| zone → radar_observation | radar_observation.zone_id | `radar_observation` 테이블 자체가 미확정 | FL-6 |
| device → alert | alert.tag_id | 차팅과 같은 이유로 FK 대상 미정 | 02_차팅.md CH-3 |
| patient_link ↔ accel_sample | 같은 device_id + 측정 시각이 연결 기간 안 | 센서 로그와 환자–태그 연결표를 분리하는 원칙(낙상 계획서 5.5). 시간 범위로 찾는 논리 관계라 FK가 없음 | 03_낙상.md 1절 |
| alert ↔ accel_sample | 같은 태그 + `occurred_at` 전후 구간 | 재학습 구간을 시간으로 꺼내는 논리 관계라 FK가 없음 | 03_낙상.md 4절 |
| ai 모델 버전 → alert | alert.payload.model_version | 모델 버전은 파일(`manifest.json`)로 관리하고 DB 엔티티를 두지 않음 | FL-18 |
