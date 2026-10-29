-- =====================================================================
-- 스키마 — 낙상: 원시 가속도·C4001 관찰
-- 명세: docs/설계(ERD)/정리본/03_낙상.md, ERD: docs/설계(ERD)/ERD/ERD_03_낙상.md
-- 선행: 00_공통.sql (device)
--
-- 설계 문서다. Flyway 마이그레이션이 아니다. 표기는 00_공통.sql 머리말과 같음.
-- 낙상 의심 사건은 새 테이블 없이 alert(02_차팅.sql)에 type = 'FALL_SUSPECT' 로 저장한다.
--   payload 키(설계 제안): model_version, score, threshold, first_window_end_at,
--   last_window_end_at, n_alarms, evidence, zone_state, zone_age_ms, accel_quality, radar
-- 두 테이블 모두 저장 여부 자체가 미확정이다(FL-1, FL-6).
-- =====================================================================

-- ---------------------------------------------------------------------
-- [참조용 공통 테이블 시작]
--   이 파일만 단독으로 가져올 때(dbdiagram 등) 참조 대상이 있도록 둔 최소 정의. 실제 정의는 00_공통.sql·02_차팅.sql
--   ERD_03_낙상.md 에 표시한 엔티티·컬럼과 같음. 선행 파일을 먼저 실행했으면 IF NOT EXISTS 로 건너뜀. 04_전체.sql 에는 넣지 않음
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS device (
    id    uuid NOT NULL DEFAULT gen_random_uuid(),
    code  text NOT NULL,
    kind  text NOT NULL,
    CONSTRAINT pk_device PRIMARY KEY (id),
    CONSTRAINT uk_device_code UNIQUE (code)
);
CREATE TABLE IF NOT EXISTS ward (
    id    uuid NOT NULL DEFAULT gen_random_uuid(),
    code  text NOT NULL,
    CONSTRAINT pk_ward PRIMARY KEY (id),
    CONSTRAINT uk_ward_code UNIQUE (code)
);
CREATE TABLE IF NOT EXISTS patient_link (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    emr_patient_id  text        NOT NULL,
    device_id       uuid        NOT NULL,
    linked_at       timestamptz NOT NULL,
    unlinked_at     timestamptz,
    CONSTRAINT pk_patient_link PRIMARY KEY (id),
    CONSTRAINT fk_patient_link_device FOREIGN KEY (device_id) REFERENCES device (id)
);
CREATE TABLE IF NOT EXISTS alert (  -- 실제 정의는 02_차팅.sql
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    event_id        text        NOT NULL,
    type            text        NOT NULL,
    status          text        NOT NULL,
    tag_id          text,        -- 미확정(CH-3): FK 를 걸지 않음
    emr_patient_id  text,
    ward_id         uuid,
    room_name       text,
    bed_no          smallint,
    fall_high_risk  boolean,
    payload         jsonb,
    occurred_at     timestamptz NOT NULL,
    result          text,
    created_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_alert PRIMARY KEY (id),
    CONSTRAINT fk_alert_ward FOREIGN KEY (ward_id) REFERENCES ward (id),
    CONSTRAINT uk_alert_event_id UNIQUE (event_id)
);
-- [참조용 공통 테이블 끝]

-- ---------------------------------------------------------------------
-- accel_sample: Stella 태그의 3축 가속도 원시 샘플
--   미확정(FL-1): backend DB 에 저장할지 (원시 가속도 경로는 팀 합의 전)
--   미확정(FL-2): PK 타입·파티션. 50Hz 면 태그당 하루 약 432만 행
--   미확정(FL-3): 샘플당 1행 / 묶음당 1행(배열). 이 문서는 낙상 계획서 2.1·2.5 형식대로 샘플당 1행
--   환자 ID 는 넣지 않음(낙상 계획서 5.5). 착용자는 측정 시각의 patient_link 로 찾음
-- ---------------------------------------------------------------------
CREATE TABLE accel_sample (
    id                     uuid        NOT NULL DEFAULT gen_random_uuid(),  -- 미확정(FL-2): bigint 여부
    device_id              uuid        NOT NULL,
    boot_id                text        NOT NULL,
    seq                    bigint      NOT NULL,
    measured_monotonic_ms  bigint      NOT NULL,
    measured_at            timestamptz,                            -- 설계 제안. 보정 전 NULL(FL-7)
    received_at            timestamptz NOT NULL DEFAULT now(),     -- DEFAULT 는 설계 제안
    ax_g                   real        NOT NULL,
    ay_g                   real        NOT NULL,
    az_g                   real        NOT NULL,
    range_g                smallint    NOT NULL,
    placement              text        NOT NULL,                   -- 값 목록 미확정(FL-16)
    quality                text,
    session_id             text,                                   -- 미확정(FL-4): 운영 의미
    CONSTRAINT pk_accel_sample PRIMARY KEY (id),
    CONSTRAINT fk_accel_sample_device FOREIGN KEY (device_id) REFERENCES device (id),
    -- 중복·재부팅 구분 (낙상 계획서 5.3)
    CONSTRAINT uk_accel_sample_dedup UNIQUE (device_id, boot_id, seq)
);
-- 설계 제안: 시간 범위 조회(추론 입력, 확인된 경보 전후 구간 재학습 추출).
-- measured_at 은 시각 보정 전 NULL 이고 보정 방식이 미확정(FL-7)이라 항상 값이 있는 received_at 으로 건다.
-- device_id FK 는 uk_accel_sample_dedup 이 앞쪽 컬럼으로 덮는다
CREATE INDEX ix_accel_sample_device_received ON accel_sample (device_id, received_at);
COMMENT ON TABLE  accel_sample                       IS 'Stella 태그 3축 가속도 원시 샘플. 저장 여부 미확정';
COMMENT ON COLUMN accel_sample.device_id             IS 'kind = patient_tag 인 장치';
COMMENT ON COLUMN accel_sample.boot_id               IS '태그 부팅 ID. 재부팅마다 바뀜';
COMMENT ON COLUMN accel_sample.seq                   IS '샘플 순번. 누락 감지';
COMMENT ON COLUMN accel_sample.measured_monotonic_ms IS '장치 단조 시각(ms). 계획서 sample_time';
COMMENT ON COLUMN accel_sample.measured_at           IS '공통 시각. 보정 전 NULL';
COMMENT ON COLUMN accel_sample.received_at           IS '서버 수신 시각';
COMMENT ON COLUMN accel_sample.ax_g                  IS 'x축 가속도(g). 단위는 g 로 정규화';
COMMENT ON COLUMN accel_sample.range_g               IS '측정 범위(±g, 시작값 8)';
COMMENT ON COLUMN accel_sample.placement             IS '착용 위치 (예: chest). 값 미확정';
COMMENT ON COLUMN accel_sample.quality               IS '샘플 품질 (예: valid, 포화). 값 미확정';
COMMENT ON COLUMN accel_sample.session_id            IS '계획서 2.1 필드. 운영 의미 미확정';

-- ---------------------------------------------------------------------
-- radar_observation: C4001 mmWave 구역 관찰
--   미확정(FL-6): device.kind 에 센서 값이 없어 sensor_device_id 에 FK 를 걸지 않음.
--                C4001 채택 여부도 미정. zone_id 도 같은 이유로 FK 를 걸지 않음
--   MVP 는 존재 모드만. 모드별로 제공하지 않는 값은 NULL
-- ---------------------------------------------------------------------
CREATE TABLE radar_observation (
    id                uuid        NOT NULL DEFAULT gen_random_uuid(),
    sensor_device_id  uuid        NOT NULL,   -- 미확정(FL-6): FK 대상 device (센서 값 필요)
    zone_id           uuid,                   -- 미확정(FL-6): FK 대상 zone
    measured_at       timestamptz NOT NULL,
    received_at       timestamptz NOT NULL DEFAULT now(),  -- DEFAULT 는 설계 제안
    mode              text        NOT NULL,
    valid             boolean     NOT NULL,
    presence          boolean,
    distance_m        numeric,
    speed_mps         numeric,
    energy            integer,
    raw               text,                   -- 설계 제안
    CONSTRAINT pk_radar_observation PRIMARY KEY (id)
);
COMMENT ON TABLE  radar_observation            IS 'C4001 mmWave 구역 관찰. 채택 여부 미확정';
COMMENT ON COLUMN radar_observation.mode       IS 'presence(존재 모드) / distance_speed(거리·속도 모드). 값 이름은 설계 제안';
COMMENT ON COLUMN radar_observation.presence   IS '사람 감지 여부($DFHPD). 정지·미세 움직임 포함';
COMMENT ON COLUMN radar_observation.distance_m IS '타깃 거리(m). 미보정 참고값';
COMMENT ON COLUMN radar_observation.speed_mps  IS '타깃 속도(m/s)';
COMMENT ON COLUMN radar_observation.energy     IS '에너지 값. 힘·부상 정도가 아님';
COMMENT ON COLUMN radar_observation.raw        IS '원시 문장 ($DFDMD,...*)';
