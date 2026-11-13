# 설계(ERD)

> **지금 DB 는 [ERD_현재.md](ERD_현재.md)** (그림 [ERD_현재.png](ERD_현재.png)). Flyway 마이그레이션 기준이고, 아래 폴더의 초안과 다르면 그쪽이 맞다. 아래는 10-29 초안 기록이다.

- 계획서·정리본을 바탕으로 만든 초기 DB 스키마 설계 (최종 통합본 아님)
- 미확정 항목은 확정하지 않고 표시만 함
- 작성일: 2026-10-29, 상태: 초안

## 폴더

| 폴더 | 내용 |
|---|---|
| [정리본/](정리본/) | 영역별 명세. 엔티티·테이블 명세·관계·생성/수정/삭제·미확정/충돌 목록 |
| [ERD/](ERD/) | Mermaid ERD만 모은 파일. 확인된 관계만 실선, 영역별 + 전체 요약(`ERD_04_전체.md`) |
| [Schema/](Schema/) | PostgreSQL 18 DDL. `00`→`01`→`02`→`03` 순서로 실행하거나 `04_전체.sql` 하나로 실행. 01·03은 단독으로 가져올 수 있게 공통 테이블 최소 정의(`IF NOT EXISTS`) 포함. Flyway 마이그레이션 아님 |

| 영역 | 명세 | 테이블 |
|---|---|---|
| 공통 | `00_공통` | ward, layout_version, zone, device, patient_link |
| 위치추적 | `01_위치추적` | anchor, range_measurement, position, position_anchor |
| 차팅 | `02_차팅` | alert, visit, capture, utterance, draft, draft_field |
| 낙상 | `03_낙상` | accel_sample, radar_observation (+ alert `type = FALL_SUSPECT`) |

## 공통 규칙

- `backend/src/main/resources/db/migration/V1__init.sql` 규칙 적용
- 이름 snake_case, PK `id uuid DEFAULT gen_random_uuid()`
- 시각 `timestamptz`(UTC), 측정 시각과 수신 시각은 별도 컬럼
- 환자·직원 테이블 없음. EMR `emr_patient_id`·`staff_id`(text, FK 아님)로만 참조
- Enum은 text + COMMENT에 값 목록
- 단위: 거리·좌표 m, 시간 차이 ms, 가속도 g

## 표기

- 확정 여부: 확정 / 규칙 적용 / 설계 제안 / 수정 요청(팀 수정 요청 반영, 2026-10-29) / 미확정 / 충돌
- ID: `Dn`(위치추적 정리본 원본 7절), `CM-n`(공통), `PS-n`(위치추적), `CH-n`(차팅), `FL-n`(낙상)
- 명세 안의 `차팅_1.md`·`차팅_2.md`·`위치추적.md` 인용은 팀 원본 정리본 기준 (저장소에는 없음)

## 결정 필요 항목

| # | 항목 | 관련 ID |
|---|---|---|
| 1 | 차팅 PK·이름 규칙 (uuid·snake_case 적용 여부) | CH-1 |
| 2 | 차팅 → 장치 참조 키 (`tag_id` FK 대상) | CM-14, CH-3 |
| 3 | 배치 버전 모델링 (zone·anchor의 부모) | D1, CM-2, CM-4, PS-1 |
| 4 | `device.kind`·`zone.kind` 값 | CM-5, CM-7, FL-6 |
| 5 | 경보 상태·결과값·수락, 재학습 라벨 대응 | CH-6, CH-7, CH-9, FL-10, FL-11 |
| 6 | 차팅 EMR 전송 방식(복사/전송)과 초안 삭제 후 남길 기록 | CH-13, CH-21, CH-22 |
| 7 | 경보–초안 카디널리티 (0..1 / 0..N) | CH-10 |
| 8 | 간호사 폰 위치 저장 여부 | D2, PS-2 |
| 9 | 대용량 원본 보관 (측거·원시 가속도) | D4, PS-4, FL-1, FL-2, FL-14 |
| 10 | ai 서비스 → backend 낙상 의심 계약 | FL-8, FL-13 |
