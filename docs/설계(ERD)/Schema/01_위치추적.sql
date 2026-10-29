-- =====================================================================
-- 스키마 — UWB 위치추적: 앵커 배치·측거 원본·위치
-- 명세: docs/설계(ERD)/정리본/01_위치추적.md, ERD: docs/설계(ERD)/ERD/ERD_01_위치추적.md
-- 선행: 00_공통.sql (device, layout_version, zone)
--
-- 설계 문서다. Flyway 마이그레이션이 아니다. 표기는 00_공통.sql 머리말과 같음.
-- 조건부 엔티티(device_boot D6, range_gap_event D9, wall D10, 폰–태그 거리 D3)는 결정 전이라 만들지 않음
-- =====================================================================

-- ---------------------------------------------------------------------
-- [참조용 공통 테이블 시작]
--   이 파일만 단독으로 가져올 때(dbdiagram 등) 참조 대상이 있도록 둔 최소 정의. 실제 정의는 00_공통.sql
--   ERD_01_위치추적.md 에 표시한 엔티티·컬럼과 같음. 선행 파일을 먼저 실행했으면 IF NOT EXISTS 로 건너뜀. 04_전체.sql 에는 넣지 않음
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS device (
    id    uuid NOT NULL DEFAULT gen_random_uuid(),
    code  text NOT NULL,
    kind  text NOT NULL,
    CONSTRAINT pk_device PRIMARY KEY (id),
    CONSTRAINT uk_device_code UNIQUE (code)
);
CREATE TABLE IF NOT EXISTS layout_version (
    id       uuid NOT NULL DEFAULT gen_random_uuid(),
    version  text NOT NULL,
    CONSTRAINT pk_layout_version PRIMARY KEY (id),
    CONSTRAINT uk_layout_version_version UNIQUE (version)
);
CREATE TABLE IF NOT EXISTS zone (
    id                 uuid NOT NULL DEFAULT gen_random_uuid(),
    layout_version_id  uuid NOT NULL,  -- 미확정(D1): FK 를 걸지 않음
    code               text NOT NULL,
    CONSTRAINT pk_zone PRIMARY KEY (id),
    CONSTRAINT uk_zone_layout_version_code UNIQUE (layout_version_id, code)
);
-- [참조용 공통 테이블 끝]

-- ---------------------------------------------------------------------
-- anchor: 특정 배치 버전에서 앵커 장치를 놓은 위치
-- ---------------------------------------------------------------------
CREATE TABLE anchor (
    id                 uuid     NOT NULL DEFAULT gen_random_uuid(),
    layout_version_id  uuid     NOT NULL,  -- 미확정(D1): 부모가 layout_version 또는 ward. FK 를 걸지 않음
    device_id          uuid     NOT NULL,
    code               text     NOT NULL,
    x_m                numeric  NOT NULL,
    y_m                numeric  NOT NULL,
    z_m                numeric  NOT NULL,
    uwb_session_id     text,
    preamble           smallint,
    CONSTRAINT pk_anchor PRIMARY KEY (id),
    CONSTRAINT fk_anchor_device FOREIGN KEY (device_id) REFERENCES device (id),
    CONSTRAINT uk_anchor_layout_version_code UNIQUE (layout_version_id, code),
    CONSTRAINT uk_anchor_layout_version_device UNIQUE (layout_version_id, device_id)
);
CREATE INDEX ix_anchor_device ON anchor (device_id);  -- 설계 제안: FK 인덱스(UK2 는 layout_version_id 가 앞이라 덮지 못함)

COMMENT ON TABLE  anchor                IS '배치 버전별 앵커 설치 위치';
COMMENT ON COLUMN anchor.device_id      IS 'kind = anchor 인 장치';
COMMENT ON COLUMN anchor.code           IS 'A / B / C. 측정 계약의 anchor_id';
COMMENT ON COLUMN anchor.x_m            IS '설치 좌표(m, 줄자 측정)';
COMMENT ON COLUMN anchor.uwb_session_id IS 'UWB 세션 ID (예: 000A0001)';
COMMENT ON COLUMN anchor.preamble       IS 'preamble code 9·10·11·12';

-- ---------------------------------------------------------------------
-- range_measurement: 앵커·폰이 올린 거리 원본. 실패한 측정도 저장
--   미확정(D4): 보관 기간, 날짜별 파티션, 폰 원본 저장, PK 타입(uuid / bigint)
-- ---------------------------------------------------------------------
CREATE TABLE range_measurement (
    id                     uuid        NOT NULL DEFAULT gen_random_uuid(),  -- 미확정(D4): bigint 여부
    schema_version         smallint    NOT NULL,
    producer_device_id     uuid        NOT NULL,
    boot_id                text        NOT NULL,
    uwb_session_id         text        NOT NULL,
    sequence               bigint      NOT NULL,
    anchor_id              uuid        NOT NULL,
    target_device_id       uuid        NOT NULL,
    target_kind            text        NOT NULL,
    measured_monotonic_ms  bigint      NOT NULL,
    measured_at            timestamptz,
    time_uncertainty_ms    integer,
    received_at            timestamptz NOT NULL DEFAULT now(),  -- DEFAULT 는 설계 제안
    distance_m             numeric,
    status                 text        NOT NULL,
    raw_status             smallint,
    layout_version_id      uuid        NOT NULL,
    raw                    jsonb,                              -- 미확정(D5)
    CONSTRAINT pk_range_measurement PRIMARY KEY (id),
    CONSTRAINT fk_range_measurement_producer FOREIGN KEY (producer_device_id) REFERENCES device (id),
    CONSTRAINT fk_range_measurement_anchor FOREIGN KEY (anchor_id) REFERENCES anchor (id),
    CONSTRAINT fk_range_measurement_target FOREIGN KEY (target_device_id) REFERENCES device (id),
    CONSTRAINT fk_range_measurement_layout_version FOREIGN KEY (layout_version_id) REFERENCES layout_version (id),
    -- 중복 식별 키 (UWB 계획서 6.1)
    CONSTRAINT uk_range_measurement_dedup
        UNIQUE (producer_device_id, boot_id, uwb_session_id, sequence, anchor_id, target_device_id)
);
-- 설계 제안: FK 인덱스. producer_device_id 는 중복 식별 키가 앞쪽 컬럼으로 덮음.
-- layout_version_id 는 행이 많고 배치 버전을 삭제하지 않아 두지 않음(00_공통.sql 머리말)
CREATE INDEX ix_range_measurement_anchor ON range_measurement (anchor_id);
CREATE INDEX ix_range_measurement_target ON range_measurement (target_device_id);

COMMENT ON TABLE  range_measurement                      IS '앵커·폰이 올린 거리 원본. 해석은 positioning 이 함';
COMMENT ON COLUMN range_measurement.producer_device_id    IS '보낸 장치(앵커 또는 폰)';
COMMENT ON COLUMN range_measurement.boot_id               IS '보낸 장치의 부팅 ID. 재부팅마다 바뀜';
COMMENT ON COLUMN range_measurement.sequence              IS '순번. 유실 감지';
COMMENT ON COLUMN range_measurement.target_device_id      IS '측정 대상(태그 또는 폰)';
COMMENT ON COLUMN range_measurement.target_kind           IS 'patient_tag / nurse_phone';
COMMENT ON COLUMN range_measurement.measured_monotonic_ms IS '장치 단조 시각(ms)';
COMMENT ON COLUMN range_measurement.measured_at           IS '공통 시각. 보정 전에는 NULL';
COMMENT ON COLUMN range_measurement.received_at           IS '서버 수신 시각';
COMMENT ON COLUMN range_measurement.distance_m            IS '거리(m). 실패면 NULL';
COMMENT ON COLUMN range_measurement.status                IS '해석한 상태(ok 등). 실패도 저장';
COMMENT ON COLUMN range_measurement.layout_version_id     IS '측정 계약의 config_version';
COMMENT ON COLUMN range_measurement.raw                   IS '미확정(D5). 원시값 보존(nlos·rssi·aoa 등)';

-- ---------------------------------------------------------------------
-- position: 위치 엔진(Python)이 계산해 보낸 위치(대상별 경로). 서버는 받아서 저장만 함
--   미확정(D2): 간호사 폰 위치를 저장할지
--   이름 주의: position 은 SQL 키워드(PostgreSQL 비예약)라 그대로 동작하지만 pg_dump 등은 "position" 으로
--   따옴표를 붙인다. 정리본의 이름이라 유지하고, 바꿀지는 팀 확인
-- ---------------------------------------------------------------------
CREATE TABLE position (
    id                       uuid        NOT NULL DEFAULT gen_random_uuid(),
    target_device_id         uuid        NOT NULL,
    target_kind              text        NOT NULL,
    x_m                      numeric,
    y_m                      numeric,
    zone_id                  uuid,
    state                    text        NOT NULL,
    method                   text        NOT NULL,
    residual_m               numeric,
    max_measurement_skew_ms  integer,
    measured_at              timestamptz NOT NULL,
    computed_at              timestamptz NOT NULL,
    received_at              timestamptz NOT NULL DEFAULT now(),  -- 수정 요청. DEFAULT 는 설계 제안
    source                   text        NOT NULL,                -- 수정 요청
    layout_version_id        uuid        NOT NULL,
    CONSTRAINT pk_position PRIMARY KEY (id),
    CONSTRAINT fk_position_target FOREIGN KEY (target_device_id) REFERENCES device (id),
    CONSTRAINT fk_position_zone FOREIGN KEY (zone_id) REFERENCES zone (id),
    CONSTRAINT fk_position_layout_version FOREIGN KEY (layout_version_id) REFERENCES layout_version (id),
    -- 수정 요청: MQTT 중복 수신 시 한 행만 저장. 최신 위치·경로 조회 인덱스(정리본 제안)도 겸함
    -- 확정(PS-16 A안): source 는 키에 넣지 않음. 재생 위치는 재생 전용 기기 코드 + 기본 현재 시각으로 넣어
    --   같은 기기에서 AUTO 행과 부딪히지 않게 함
    CONSTRAINT uk_position_target_measured UNIQUE (target_device_id, measured_at)
);
-- 설계 제안: FK 인덱스. target_device_id 는 위 UK 가 덮고, layout_version_id 는 range_measurement 와 같은 이유로 제외
CREATE INDEX ix_position_zone ON position (zone_id);

COMMENT ON TABLE  position             IS '위치 엔진(Python)이 계산한 위치. 위치 미상이면 x_m·y_m·zone_id 가 NULL';
COMMENT ON COLUMN position.target_kind IS 'patient_tag / nurse_phone. 환자·간호사 혼동 금지';
COMMENT ON COLUMN position.state       IS 'valid / degraded / stale / unknown';
COMMENT ON COLUMN position.method      IS '계산법(최소제곱 등)';
COMMENT ON COLUMN position.residual_m  IS '잔차. 보장 오차가 아님';
COMMENT ON COLUMN position.measured_at IS '근거 측정 시각. age_ms 는 조회 때 계산';
COMMENT ON COLUMN position.computed_at IS '위치 엔진(Python) 계산 시각';
COMMENT ON COLUMN position.received_at IS '서버 수신 시각. 감시 공백(3초/30초) 판단에 사용';
COMMENT ON COLUMN position.source      IS 'AUTO / MANUAL / REPLAY. REPLAY(개발·시연용 재생 경로)는 재생 전용 기기 코드로 저장하고 measured_at 은 기본으로 재생 시점 현재 시각(PS-16). 환자 경로·패턴 학습·통계에서 제외. 실시간 position.updated 의 replay 필드와 대응';

-- ---------------------------------------------------------------------
-- position_anchor: 위치 계산에 쓴 기준점 (position ↔ anchor N:M)
--   정리본이 연결 테이블로 명시해 V1 의 "PK 는 id" 규칙 대신 복합 PK
-- ---------------------------------------------------------------------
CREATE TABLE position_anchor (
    position_id  uuid NOT NULL,
    anchor_id    uuid NOT NULL,
    CONSTRAINT pk_position_anchor PRIMARY KEY (position_id, anchor_id),
    CONSTRAINT fk_position_anchor_position FOREIGN KEY (position_id) REFERENCES position (id),
    CONSTRAINT fk_position_anchor_anchor FOREIGN KEY (anchor_id) REFERENCES anchor (id)
);
CREATE INDEX ix_position_anchor_anchor ON position_anchor (anchor_id);  -- 설계 제안: FK 인덱스(PK 는 position_id 가 앞)
COMMENT ON TABLE position_anchor IS '위치 계산에 쓴 기준점(UWB 계획서 6.2 anchor_ids)';
