-- =====================================================================
-- 스키마 — 공통: 병동·배치·구역·장치·환자–태그 연결
-- 명세: docs/설계(ERD)/정리본/00_공통.md, ERD: docs/설계(ERD)/ERD/ERD_00_공통.md
--
-- 설계 문서다. Flyway 마이그레이션이 아니며 backend 에서 실행되지 않는다.
-- 실행 순서: 00_공통 → 01_위치추적 → 02_차팅 → 03_낙상 (PostgreSQL 18)
--
-- 표기
--   -- 미확정(...)   문서에 결론이 없는 항목. 컬럼은 두되 FK·CHECK 를 걸지 않음
--   -- 설계 제안     문서에 없고 작성자가 제안한 제약·기본값·인덱스
-- 공통 규칙 (backend/src/main/resources/db/migration/V1__init.sql)
--   PK id uuid DEFAULT gen_random_uuid(), snake_case, 시각은 timestamptz(UTC)
--   환자 원본은 두지 않고 emr_patient_id(text)로만 참조, 직원은 staff_id(text)
-- 정하지 않고 둔 것
--   Enum 저장 방식(text+CHECK / enum 타입 / 코드 테이블)이 미확정이라 text 로 두고 값은 COMMENT 에 적음
--   ON DELETE 동작은 문서에 없어 기본값(NO ACTION). 예외: draft_field → draft 는 CASCADE(02_차팅.sql 보관 규칙)
-- 인덱스 (설계 제안)
--   PostgreSQL 은 FK 에 인덱스를 자동으로 만들지 않는다. 앞쪽 컬럼으로 이미 덮는 PK·UK·인덱스가 없는 FK 에 추가한다.
--   예외: 행이 많은 range_measurement·position 의 layout_version_id. 배치 버전은 삭제하지 않으므로(00_공통.md 6절)
--   FK 검사용 인덱스의 쓰기 비용이 더 크다
-- =====================================================================

CREATE EXTENSION IF NOT EXISTS pgcrypto;  -- V1__init.sql 과 같음

-- ---------------------------------------------------------------------
-- ward: 병동
-- ---------------------------------------------------------------------
CREATE TABLE ward (
    id          uuid        NOT NULL DEFAULT gen_random_uuid(),
    code        text        NOT NULL,
    name        text        NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),  -- DEFAULT 는 설계 제안
    CONSTRAINT pk_ward PRIMARY KEY (id),
    CONSTRAINT uk_ward_code UNIQUE (code)
);
COMMENT ON TABLE  ward      IS '병동';
COMMENT ON COLUMN ward.code IS 'EMR 병동 ID (예: ward-3)';

-- ---------------------------------------------------------------------
-- layout_version: 병동 배치 설정 한 벌 (config_version)
--   미확정(D1): 설정 변경 시 새 행(불변 스냅샷)인지, 한 행 수정 + 번호만 증가인지
-- ---------------------------------------------------------------------
CREATE TABLE layout_version (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    ward_id         uuid        NOT NULL,
    version         text        NOT NULL,
    origin_desc     text,
    x_axis_desc     text,
    y_axis_desc     text,
    px_per_m        numeric,
    bounds_min_x_m  numeric,
    bounds_min_y_m  numeric,
    bounds_max_x_m  numeric,
    bounds_max_y_m  numeric,
    floor_plan_key  text,
    active          boolean     NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),  -- DEFAULT 는 설계 제안
    CONSTRAINT pk_layout_version PRIMARY KEY (id),
    CONSTRAINT fk_layout_version_ward FOREIGN KEY (ward_id) REFERENCES ward (id),
    CONSTRAINT uk_layout_version_version UNIQUE (version)
);
-- 병동당 활성 버전 하나
CREATE UNIQUE INDEX uk_layout_version_active_ward ON layout_version (ward_id) WHERE active;
CREATE INDEX ix_layout_version_ward ON layout_version (ward_id);  -- 설계 제안: FK 인덱스(비활성 버전 포함)

COMMENT ON TABLE  layout_version                IS '병동 배치 설정 한 벌. 측정·위치에 실리는 config_version';
COMMENT ON COLUMN layout_version.version        IS 'config_version 문자열 (예: sim-layout-01). 전역 유일';
COMMENT ON COLUMN layout_version.px_per_m       IS '화면 픽셀 ↔ m 축척';
COMMENT ON COLUMN layout_version.floor_plan_key IS '도면 이미지 객체 저장소 키';
COMMENT ON COLUMN layout_version.active         IS '현재 쓰는 버전. 병동당 하나';

-- ---------------------------------------------------------------------
-- zone: 구역 다각형
-- ---------------------------------------------------------------------
CREATE TABLE zone (
    id                 uuid     NOT NULL DEFAULT gen_random_uuid(),
    layout_version_id  uuid     NOT NULL,  -- 미확정(D1): 부모가 layout_version 또는 ward. FK 를 걸지 않음
    code               text     NOT NULL,
    kind               text,               -- 미확정(CM-5): 값 목록 충돌
    name               text,
    room_name          text,
    bed_no             smallint,
    polygon            jsonb    NOT NULL,
    CONSTRAINT pk_zone PRIMARY KEY (id),
    CONSTRAINT uk_zone_layout_version_code UNIQUE (layout_version_id, code)
);
COMMENT ON TABLE  zone           IS '구역 다각형(입원실·침상·복도·출입문 등)';
COMMENT ON COLUMN zone.code      IS '구역 코드 (예: room-101, bed-101-1, corridor, exit-door)';
COMMENT ON COLUMN zone.kind      IS '미확정. 차팅_2: ROOM/BED/CORRIDOR/EXIT, 위치추적: room/corridor/toilet/exit_approach';
COMMENT ON COLUMN zone.name      IS '표시 이름 (예: 305호 1번 침상)';
COMMENT ON COLUMN zone.room_name IS 'BED 구역의 병실 이름. EMR roomName 과 매칭';
COMMENT ON COLUMN zone.bed_no    IS 'BED 구역의 침상 번호. EMR bedNo 와 매칭';
COMMENT ON COLUMN zone.polygon   IS '[[x, y], ...] (m)';

-- ---------------------------------------------------------------------
-- device: 장치 (환자 태그·간호사 폰·앵커)
-- ---------------------------------------------------------------------
CREATE TABLE device (
    id            uuid        NOT NULL DEFAULT gen_random_uuid(),
    code          text        NOT NULL,
    kind          text        NOT NULL,  -- 미확정(CM-7): 값 표기·센서 포함 여부
    board         text,
    uwb_addr      text,
    ward_id       uuid,
    staff_id      text,
    ref_height_m  numeric,               -- 미확정(D7): 둘 곳이 device 인지 배치 버전인지
    battery_pct   smallint,
    last_seen_at  timestamptz,
    created_at    timestamptz NOT NULL DEFAULT now(),  -- DEFAULT 는 설계 제안
    CONSTRAINT pk_device PRIMARY KEY (id),
    CONSTRAINT fk_device_ward FOREIGN KEY (ward_id) REFERENCES ward (id),
    CONSTRAINT uk_device_code UNIQUE (code)
);
CREATE INDEX ix_device_ward ON device (ward_id);  -- 설계 제안: FK 인덱스

COMMENT ON TABLE  device              IS '장치(환자 태그·간호사 폰·앵커)';
COMMENT ON COLUMN device.code         IS '팀 공통 논리 ID (예: patient-tag-01, anchor-A, nurse1). UWB 계약의 target_id·producer_id';
COMMENT ON COLUMN device.kind         IS 'patient_tag / nurse_phone / anchor (위치추적 정리본). 차팅_2 는 PATIENT_TAG/ANCHOR/PHONE';
COMMENT ON COLUMN device.board        IS 'c33_shield / stella / phone';
COMMENT ON COLUMN device.uwb_addr     IS '현재 UWB 주소. 폰은 세션마다 바뀔 수 있어 식별에 쓰지 않음';
COMMENT ON COLUMN device.staff_id     IS 'nurse_phone 일 때 EMR staffId (예: N-001). FK 아님';
COMMENT ON COLUMN device.ref_height_m IS '미확정(D7). 대상 기준 높이(m)';
-- 갱신 주기 미확정. 측거·가속도 수신마다 갱신하면 같은 행에 초당 수십 번 쓰기가 몰린다
-- (설계 제안: 메모리에 모았다가 몇 초 간격으로 갱신)
COMMENT ON COLUMN device.battery_pct  IS '배터리(%). 갱신 주기 미확정';
COMMENT ON COLUMN device.last_seen_at IS '마지막 수신 시각. 갱신 주기 미확정(수신마다 갱신하지 않는 안이 설계 제안)';

-- ---------------------------------------------------------------------
-- patient_link: EMR 환자 ↔ 환자 태그 연결 이력
-- ---------------------------------------------------------------------
CREATE TABLE patient_link (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    emr_patient_id  text        NOT NULL,
    device_id       uuid        NOT NULL,
    linked_at       timestamptz NOT NULL,
    unlinked_at     timestamptz,
    CONSTRAINT pk_patient_link PRIMARY KEY (id),
    CONSTRAINT fk_patient_link_device FOREIGN KEY (device_id) REFERENCES device (id)
);
-- 태그 하나에 활성 환자 한 명. 환자당 활성 태그 수 제한은 미확정(D11)이라 두지 않음
CREATE UNIQUE INDEX uk_patient_link_active_device ON patient_link (device_id) WHERE unlinked_at IS NULL;
CREATE INDEX ix_patient_link_device ON patient_link (device_id);            -- 설계 제안: FK 인덱스(종료된 연결 포함)
CREATE INDEX ix_patient_link_emr_patient ON patient_link (emr_patient_id);  -- 설계 제안: 환자 기준 태그 조회

COMMENT ON TABLE  patient_link                IS 'EMR 환자 ↔ 환자 태그 연결 이력. 환자 정보는 저장하지 않음';
COMMENT ON COLUMN patient_link.emr_patient_id IS 'EMR 환자 ID (예: P-0001). FK 아님';
COMMENT ON COLUMN patient_link.unlinked_at    IS '연결 종료(태그 교체·퇴원). NULL 이면 활성';
