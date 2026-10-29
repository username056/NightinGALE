# 위치추적 ERD

- 명세: [01_위치추적.md](../정리본/01_위치추적.md)
- 대상: `anchor`, `range_measurement`, `position`, `position_anchor`
- 공통 엔티티(`device`, `layout_version`, `zone`)는 이 ERD에서 참조되는 키 컬럼만 표시. 전체 속성은 [ERD_00_공통.md](ERD_00_공통.md)
- 표기는 [ERD_00_공통.md](ERD_00_공통.md#표기)와 같음. 왼쪽이 부모, 오른쪽이 자식, 모든 관계선은 실선

## ERD

```mermaid
erDiagram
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

    device {
        uuid id PK
        text code UK
        text kind
    }
    layout_version {
        uuid id PK
        text version UK
    }
    zone {
        uuid id PK
        uuid layout_version_id UK "UK1, FK 미확정 D1"
        text code UK "UK1"
    }
    anchor {
        uuid id PK
        uuid layout_version_id UK "UK1, UK2, FK 미확정 D1"
        uuid device_id FK, UK "→ device.id, NOT NULL, UK2"
        text code UK "UK1"
        numeric x_m
        numeric y_m
        numeric z_m
        text uwb_session_id
        smallint preamble
    }
    range_measurement {
        uuid id PK
        smallint schema_version
        uuid producer_device_id FK, UK "→ device.id, NOT NULL, UK1"
        text boot_id UK "UK1"
        text uwb_session_id UK "UK1"
        bigint sequence UK "UK1"
        uuid anchor_id FK, UK "→ anchor.id, NOT NULL, UK1"
        uuid target_device_id FK, UK "→ device.id, NOT NULL, UK1"
        text target_kind
        bigint measured_monotonic_ms
        timestamptz measured_at
        integer time_uncertainty_ms
        timestamptz received_at
        numeric distance_m
        text status
        smallint raw_status
        uuid layout_version_id FK "→ layout_version.id, NOT NULL"
        jsonb raw
    }
    position {
        uuid id PK
        uuid target_device_id FK, UK "→ device.id, NOT NULL, UK1"
        text target_kind
        numeric x_m
        numeric y_m
        uuid zone_id FK "→ zone.id, NULL"
        text state
        text method
        numeric residual_m
        integer max_measurement_skew_ms
        timestamptz measured_at UK "UK1"
        timestamptz computed_at "Python 계산 시각"
        timestamptz received_at "서버 수신 시각"
        text source "AUTO, MANUAL, REPLAY"
        uuid layout_version_id FK "→ layout_version.id, NOT NULL"
    }
    position_anchor {
        uuid position_id PK, FK "→ position.id, NOT NULL"
        uuid anchor_id PK, FK "→ anchor.id, NOT NULL"
    }
```

## 관계

| 관계선 | 의미 | 유형 | 부모 쪽 | 자식 쪽 | FK 컬럼 |
|---|---|---|---|---|---|
| device → anchor | 앵커 장치를 배치(같은 장치가 여러 배치 버전에) | 1:N | 필수 | 0..N | anchor.device_id |
| device → range_measurement | 측정을 보낸 장치(앵커 또는 폰) | 1:N | 필수 | 0..N | range_measurement.producer_device_id |
| device → range_measurement | 측정 대상 장치(태그 또는 폰) | 1:N | 필수 | 0..N | range_measurement.target_device_id |
| anchor → range_measurement | 거리의 기준점 | 1:N | 필수 | 0..N | range_measurement.anchor_id |
| layout_version → range_measurement | 측정 당시 배치 버전(`config_version`) | 1:N | 필수 | 0..N | range_measurement.layout_version_id |
| device → position | 위치를 계산한 대상 | 1:N | 필수 | 0..N | position.target_device_id |
| zone → position | 위치가 속한 구역. 위치 미상이면 없음 | 1:N | 선택 | 0..N | position.zone_id (NULL 허용) |
| layout_version → position | 계산 당시 배치 버전 | 1:N | 필수 | 0..N | position.layout_version_id |
| position ↔ anchor | 위치 계산에 쓴 기준점 | N:M (연결 테이블 `position_anchor`) | 필수 | 0..N | position_anchor.position_id, position_anchor.anchor_id |

- `position`의 기준점 수는 0..N으로 그렸다. 정리본 ERD는 1..N(`||--|{`)이지만 기준점 0개면 `unknown`/`stale` 위치를 내므로 명세에서 0..N으로 정했다(01_위치추적.md PS-11).

## 키

| 테이블 | 키 | 컬럼 | 비고 |
|---|---|---|---|
| anchor | UK1 | (layout_version_id, code) | |
| anchor | UK2 | (layout_version_id, device_id) | |
| range_measurement | UK1 | (producer_device_id, boot_id, uwb_session_id, sequence, anchor_id, target_device_id) | 중복 식별 키(UWB 계획서 6.1) |
| position_anchor | PK | (position_id, anchor_id) | 복합 PK |
| position | UK1 | (target_device_id, measured_at) | MQTT 중복 수신 시 한 행만 저장(수정 요청). 최신 위치·경로 조회 인덱스 겸함. `source`는 키에 넣지 않고 재생은 재생 전용 기기 코드로 저장(PS-16 A안) |

## 그리지 않은 관계

| 관계 | 컬럼 | 그리지 않은 이유 | 근거 |
|---|---|---|---|
| layout_version → anchor | anchor.layout_version_id | 배치 버전 모델링(D1) 미정. 한 행 방식이면 부모가 `ward`로 바뀜 | 01_위치추적.md PS-1 |
| device → device_boot | (조건부 엔티티) | 시각 보정 테이블 분리(D6) 미정 | PS-6 |
| range_gap_event, wall, 폰–태그 거리 | (조건부 엔티티) | D9, D10, D3 미정 | 01_위치추적.md 1절 |

- `position.target_device_id`에 간호사 폰을 넣을지(D2)는 관계가 아니라 행 범위 문제라 선은 그렸다. 저장하지 않기로 하면 태그 행만 남는다(PS-2).
