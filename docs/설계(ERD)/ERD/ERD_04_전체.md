# 전체 관계 요약 ERD

- 영역별 ERD의 실선 관계를 모두 모은 요약이다. 새 관계는 없다.
- 엔티티는 PK·FK·UK 컬럼과 FK가 미확정인 참조 컬럼만 표시했다. 전체 속성은 영역별 ERD를 본다.
- 표기는 [ERD_00_공통.md](ERD_00_공통.md#표기)와 같음. 왼쪽이 부모, 오른쪽이 자식, 모든 관계선은 실선

| 영역 | ERD | 엔티티 |
|---|---|---|
| 공통 | [ERD_00_공통.md](ERD_00_공통.md) | ward, layout_version, zone, device, patient_link |
| 위치추적 | [ERD_01_위치추적.md](ERD_01_위치추적.md) | anchor, range_measurement, position, position_anchor |
| 차팅 | [ERD_02_차팅.md](ERD_02_차팅.md) | alert, visit, capture, utterance, draft, draft_field |
| 낙상 | [ERD_03_낙상.md](ERD_03_낙상.md) | accel_sample, radar_observation (+ alert 사용) |

## ERD

```mermaid
erDiagram
    ward ||--o{ layout_version : "병동의 배치 버전"
    ward |o--o{ device : "장치가 배정된 병동"
    device ||--o{ patient_link : "환자 태그의 연결 이력"
    device ||--o{ anchor : "앵커 장치를 배치"
    device ||--o{ range_measurement : "측정을 보낸 장치"
    device ||--o{ range_measurement : "측정 대상 장치"
    anchor ||--o{ range_measurement : "거리의 기준점"
    layout_version ||--o{ range_measurement : "측정 당시 배치 버전"
    device ||--o{ position : "위치를 계산한 대상"
    zone |o--o{ position : "위치가 속한 구역"
    layout_version ||--o{ position : "계산 당시 배치 버전"
    position ||--o{ position_anchor : "계산에 쓴 기준점 (N:M)"
    anchor ||--o{ position_anchor : "위치 계산에 쓰임 (N:M)"
    alert |o--o{ capture : "낙상 후처리 구술"
    alert |o--o{ draft : "낙상 후처리 초안"
    capture ||--o{ utterance : "구술을 이루는 발화"
    capture ||--o| draft : "구술로 만든 초안"
    draft ||--o{ draft_field : "초안의 칸별 값"
    device ||--o{ accel_sample : "환자 태그의 가속도 샘플"
    ward |o--o{ alert : "경보가 난 병동"

    ward {
        uuid id PK
        text code UK
    }
    layout_version {
        uuid id PK
        uuid ward_id FK "→ ward.id, NOT NULL"
        text version UK
    }
    zone {
        uuid id PK
        uuid layout_version_id UK "UK1, FK 미확정 D1"
        text code UK "UK1"
    }
    device {
        uuid id PK
        text code UK
        uuid ward_id FK "→ ward.id, NULL"
    }
    patient_link {
        uuid id PK
        text emr_patient_id "EMR 환자 ID"
        uuid device_id FK "→ device.id, NOT NULL"
    }
    anchor {
        uuid id PK
        uuid layout_version_id UK "UK1, UK2, FK 미확정 D1"
        uuid device_id FK, UK "→ device.id, NOT NULL, UK2"
        text code UK "UK1"
    }
    range_measurement {
        uuid id PK
        uuid producer_device_id FK, UK "→ device.id, NOT NULL, UK1"
        text boot_id UK "UK1"
        text uwb_session_id UK "UK1"
        bigint sequence UK "UK1"
        uuid anchor_id FK, UK "→ anchor.id, NOT NULL, UK1"
        uuid target_device_id FK, UK "→ device.id, NOT NULL, UK1"
        uuid layout_version_id FK "→ layout_version.id, NOT NULL"
    }
    position {
        uuid id PK
        uuid target_device_id FK, UK "→ device.id, NOT NULL, UK1"
        uuid zone_id FK "→ zone.id, NULL"
        uuid layout_version_id FK "→ layout_version.id, NOT NULL"
        timestamptz measured_at UK "UK1"
    }
    position_anchor {
        uuid position_id PK, FK "→ position.id, NOT NULL"
        uuid anchor_id PK, FK "→ anchor.id, NOT NULL"
    }
    alert {
        uuid id PK
        text event_id UK
        text tag_id "태그 코드, FK 미확정"
        text emr_patient_id "EMR 환자 ID"
        uuid ward_id FK "→ ward.id, NULL"
    }
    visit {
        uuid id PK
        text staff_id "EMR staffId"
        text tag_id "태그 코드, FK 미확정"
        text emr_patient_id "EMR 환자 ID"
    }
    capture {
        uuid id PK
        uuid alert_id FK "→ alert.id, NULL"
    }
    utterance {
        uuid id PK
        uuid capture_id FK, UK "→ capture.id, NOT NULL, UK1"
        integer seq UK "UK1"
        integer revision UK "UK1, 0 = 원문"
    }
    draft {
        uuid id PK
        uuid capture_id FK, UK "→ capture.id, NOT NULL"
        uuid alert_id FK "→ alert.id, NULL"
        text external_id UK
    }
    draft_field {
        uuid id PK
        uuid draft_id FK, UK "→ draft.id, NOT NULL, UK1"
        text key UK "UK1"
    }
    accel_sample {
        uuid id PK
        uuid device_id FK, UK "→ device.id, NOT NULL, UK1"
        text boot_id UK "UK1"
        bigint seq UK "UK1"
    }
    radar_observation {
        uuid id PK
        uuid sensor_device_id "C4001, FK 미확정"
        uuid zone_id "FK 미확정"
    }
```

## 관계 요약

| 영역 | 관계선 | 유형 | 부모 쪽 | FK 컬럼 |
|---|---|---|---|---|
| 공통 | ward → layout_version | 1:N | 필수 | layout_version.ward_id |
| 공통 | ward → device | 1:N | 선택 | device.ward_id |
| 공통 | device → patient_link | 1:N | 필수 | patient_link.device_id |
| 위치추적 | device → anchor | 1:N | 필수 | anchor.device_id |
| 위치추적 | device → range_measurement (보낸 장치) | 1:N | 필수 | range_measurement.producer_device_id |
| 위치추적 | device → range_measurement (대상) | 1:N | 필수 | range_measurement.target_device_id |
| 위치추적 | anchor → range_measurement | 1:N | 필수 | range_measurement.anchor_id |
| 위치추적 | layout_version → range_measurement | 1:N | 필수 | range_measurement.layout_version_id |
| 위치추적 | device → position | 1:N | 필수 | position.target_device_id |
| 위치추적 | zone → position | 1:N | 선택 | position.zone_id |
| 위치추적 | layout_version → position | 1:N | 필수 | position.layout_version_id |
| 위치추적 | position ↔ anchor | N:M (`position_anchor`) | 필수 | position_anchor.position_id, anchor_id |
| 차팅 | alert → capture | 1:N | 선택 | capture.alert_id |
| 차팅 | alert → draft | 1:N (정리본 0..1, CH-10) | 선택 | draft.alert_id |
| 차팅 | capture → utterance | 1:N | 필수 | utterance.capture_id |
| 차팅 | capture → draft | 1:1 | 필수 | draft.capture_id |
| 차팅 | draft → draft_field | 1:N | 필수 | draft_field.draft_id |
| 낙상 | device → accel_sample | 1:N | 필수 | accel_sample.device_id |
| 차팅 | ward → alert | 1:N | 선택 | alert.ward_id |

자식 쪽은 모두 0개 이상(1:1은 0..1)이다.

## 영역 사이에서 그리지 않은 관계

요약 ERD에서 `visit`, `radar_observation`이 공통 엔티티와 떨어져 보이는 이유다. 차팅 묶음은 `ward → alert`로만 공통과 이어진다.

| 관계 | 컬럼 | 이유 | 근거 |
|---|---|---|---|
| device → alert, visit | alert.tag_id, visit.tag_id | 차팅 정리본은 태그 코드 문자열로 참조. FK 대상(`device.code` / `device.id` / FK 없음) 미정 | 00_공통.md CM-14, 02_차팅.md CH-3 |
| layout_version → zone, anchor | zone.layout_version_id, anchor.layout_version_id | 배치 버전 모델링(D1) 미정 | 00_공통.md CM-2, 01_위치추적.md PS-1 |
| device, zone → radar_observation | sensor_device_id, zone_id | C4001 장치 종류 값과 채택 여부 미정 | 03_낙상.md FL-6 |
| zone → alert | alert.room_name, bed_no | 발생 당시 병실·침상 값을 복사해 두므로 FK 없음 | 02_차팅.md CH-8 |
| EMR 환자·직원 → 여러 테이블 | emr_patient_id, staff_id 등 | EMR은 DB 밖. 문자열 참조만 함 | `../README.md` 공통 규칙 |
| 시간 범위 연결(alert·patient_link ↔ accel_sample, visit → alert 도착 기록) | 없음 | FK가 아닌 시각·업무 규칙 연결 | 02_차팅.md 2.2, 03_낙상.md 5절 |
