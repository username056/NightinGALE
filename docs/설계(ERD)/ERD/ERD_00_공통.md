# 공통 ERD

- 명세: [00_공통.md](../정리본/00_공통.md) (속성 설명·확정 여부·충돌 목록)
- 대상: `ward`, `layout_version`, `zone`, `device`, `patient_link`

## 표기

| 표기 | 뜻 |
|---|---|
| `A \|\|--o{ B` | 1:N. B의 FK가 NOT NULL(부모 필수), A 하나에 B 0개 이상 |
| `A \|o--o{ B` | 1:N. B의 FK가 NULL 허용(부모 선택) |
| `A \|\|--o\| B` | 1:1. B의 FK가 NOT NULL이고 UK(A 하나에 B 0..1) |
| N:M | 연결 테이블과 1:N 관계 두 개로 표현 |
| FK 주석 `"→ 대상, NOT NULL"` | 참조 대상과 NULL 허용 여부 |
| `UK1`, `UK2` 주석 | 복합 유일 키 묶음. 묶음 구성은 아래 "키" 표 |
| `FK 미확정` 주석 | 참조 대상이 정해지지 않아 FK로 표시하지 않고 관계선도 그리지 않음 |

관계선은 모두 문서에서 확인된 관계이고 실선이다. 왼쪽이 부모, 오른쪽이 자식이다.

## ERD

```mermaid
erDiagram
    ward ||--o{ layout_version : "병동의 배치 버전"
    ward |o--o{ device : "장치가 배정된 병동"
    device ||--o{ patient_link : "환자 태그의 연결 이력"

    ward {
        uuid id PK
        text code UK "EMR 병동 ID"
        text name
        timestamptz created_at
    }
    layout_version {
        uuid id PK
        uuid ward_id FK "→ ward.id, NOT NULL"
        text version UK "config_version"
        text origin_desc
        text x_axis_desc
        text y_axis_desc
        numeric px_per_m
        numeric bounds_min_x_m
        numeric bounds_min_y_m
        numeric bounds_max_x_m
        numeric bounds_max_y_m
        text floor_plan_key
        boolean active
        timestamptz created_at
    }
    zone {
        uuid id PK
        uuid layout_version_id UK "UK1, FK 미확정 D1"
        text code UK "UK1"
        text kind
        text name
        text room_name
        smallint bed_no
        jsonb polygon
    }
    device {
        uuid id PK
        text code UK "장치 논리 ID"
        text kind
        text board
        text uwb_addr
        uuid ward_id FK "→ ward.id, NULL"
        text staff_id "EMR staffId"
        numeric ref_height_m
        smallint battery_pct
        timestamptz last_seen_at
        timestamptz created_at
    }
    patient_link {
        uuid id PK
        text emr_patient_id "EMR 환자 ID"
        uuid device_id FK "→ device.id, NOT NULL"
        timestamptz linked_at
        timestamptz unlinked_at
    }
```

## 관계

| 관계선 | 의미 | 유형 | 부모 쪽 | 자식 쪽 | FK 컬럼 |
|---|---|---|---|---|---|
| ward → layout_version | 병동의 배치 버전 | 1:N | 필수 | 0..N | layout_version.ward_id (NOT NULL) |
| ward → device | 장치가 배정된 병동 | 1:N | 선택 | 0..N | device.ward_id (NULL 허용) |
| device → patient_link | 환자 태그의 연결 이력 | 1:N | 필수 | 0..N | patient_link.device_id (NOT NULL) |

## 키

| 테이블 | 키 | 컬럼 | 비고 |
|---|---|---|---|
| ward | UK | code | |
| layout_version | UK | version | 전역 유일 |
| layout_version | 부분 유일 인덱스 | (ward_id) WHERE active | 병동당 활성 버전 하나. Mermaid로 표시할 수 없어 여기에만 적음 |
| zone | UK1 | (layout_version_id, code) | layout_version_id의 FK 대상은 미확정 |
| device | UK | code | |
| patient_link | 부분 유일 인덱스 | (device_id) WHERE unlinked_at IS NULL | 태그 하나에 활성 환자 한 명 |

## 그리지 않은 관계

| 관계 | 컬럼 | 그리지 않은 이유 | 근거 |
|---|---|---|---|
| layout_version → zone | zone.layout_version_id | 배치 버전 모델링(D1)이 정해지지 않음. 한 행 방식이면 부모가 `ward`로 바뀜. `차팅_2.md`는 zone을 병동에 직접 붙임 | 00_공통.md CM-2, CM-4 |
| EMR 환자 → patient_link | patient_link.emr_patient_id | EMR은 DB 밖. 문자열 참조만 함(FK 없음) | 00_공통.md 3.5 |
| EMR 직원 → device | device.staff_id | 위와 같음. 폰–간호사 연결 방향도 계획서와 충돌 | 00_공통.md CM-9 |
| ward → zone, zone 계층(병실–침상) | 없음 | 문서에 FK가 없음. 침상 구역과 EMR 침상은 `room_name`·`bed_no` 값으로만 맞춤 | 00_공통.md 3.3 |
