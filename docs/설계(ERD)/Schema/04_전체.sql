-- =====================================================================
-- 스키마 — 전체: 00_공통 + 01_위치추적 + 02_차팅 + 03_낙상 (테이블 17개)
-- ERD: docs/설계(ERD)/ERD/ERD_04_전체.md
--
-- 설계 문서다. Flyway 마이그레이션이 아니며 backend 에서 실행되지 않는다.
-- 00~03 파일을 실행 순서대로 이어 붙인 것으로, 이 파일만으로 전체 스키마를 만든다 (PostgreSQL 18).
-- 원본은 00~03 파일이다. 고칠 때는 해당 파일을 고친 뒤 이 파일을 다시 만든다.
--   00→01→02→03 순서로 이어 붙이고, 01·03 의 [참조용 공통 테이블] 블록은 뺌 (아래 BEGIN/COMMIT 사이)
-- 한 트랜잭션으로 실행해 중간에 실패하면 아무것도 만들지 않는다.
-- =====================================================================

BEGIN;


-- >>>>> 00_공통.sql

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


-- >>>>> 01_위치추적.sql

-- =====================================================================
-- 스키마 — UWB 위치추적: 앵커 배치·측거 원본·위치
-- 명세: docs/설계(ERD)/정리본/01_위치추적.md, ERD: docs/설계(ERD)/ERD/ERD_01_위치추적.md
-- 선행: 00_공통.sql (device, layout_version, zone)
--
-- 설계 문서다. Flyway 마이그레이션이 아니다. 표기는 00_공통.sql 머리말과 같음.
-- 조건부 엔티티(device_boot D6, range_gap_event D9, wall D10, 폰–태그 거리 D3)는 결정 전이라 만들지 않음
-- =====================================================================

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


-- >>>>> 02_차팅.sql

-- =====================================================================
-- 스키마 — 차팅: 경보·방문·구술·발화·초안
-- 명세: docs/설계(ERD)/정리본/02_차팅.md, ERD: docs/설계(ERD)/ERD/ERD_02_차팅.md
-- 선행: 00_공통.sql (ward). tag_id 의 FK 대상은 미확정
--
-- 설계 문서다. Flyway 마이그레이션이 아니다. 표기는 00_공통.sql 머리말과 같음.
-- 정리본(차팅_1.md)의 Long PK·camelCase 는 V1 규칙에 따라 uuid·snake_case 로 옮김(CH-1)
-- 만들지 않은 것
--   template                 DB 테이블로 둘지 코드·시드로 둘지 미정(CH-20)
--   capture.candidate_tag_ids 별도 테이블 / JSON 컬럼 미정(CH-14)
-- 정리본에 없는 컬럼 (설계 제안)
--   alert·draft 의 updated_at, version. 여러 번 갱신되는 행이라 마지막 갱신 시각과 낙관적 잠금(JPA @Version)을 둔다.
--   두 간호사가 같은 경보를 동시에 확인하거나, 앱과 웹에서 같은 초안을 동시에 고치는 경우를 막는다.
--   updated_at 은 트리거 없이 애플리케이션이 갱신한다(JPA @UpdateTimestamp 등)
-- 이름 주의: alert.type, utterance.text, draft_field.key·value 는 SQL 키워드와 겹친다.
--   PostgreSQL 에서는 그대로 동작한다(비예약어). 정리본의 이름이라 유지하고, 바꿀지는 팀 확인
-- =====================================================================

-- ---------------------------------------------------------------------
-- alert: 경보(낙상·낙상 의심·이상 패턴)
-- ---------------------------------------------------------------------
CREATE TABLE alert (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    event_id        text        NOT NULL,
    type            text        NOT NULL,
    status          text        NOT NULL,
    tag_id          text,        -- 미확정(CH-3): device.code / device.id 참조 / FK 없음
    emr_patient_id  text,
    device_serial   text,
    ward_id         uuid,        -- 수정 요청. NULL 허용은 설계 제안(병동을 알 수 없는 경우)
    room_name       text,        -- 수정 요청: 발생 당시 값 복사(정리본 location 대체)
    bed_no          smallint,    -- 수정 요청: 발생 당시 값 복사
    fall_high_risk  boolean,     -- 수정 요청: 발생 당시 값 복사
    payload         jsonb,
    source          text        NOT NULL,
    occurred_at     timestamptz NOT NULL,
    arrived_at      timestamptz,
    arrived_by      text,
    confirmed_at    timestamptz,
    confirmed_by    text,
    result          text,
    closed_at       timestamptz, -- CH-7: FALL 은 후처리 초안 확정, NOT_FALL 은 현장 확인 때. CLOSED 면 필수(ck_alert_closed_at)
    created_at      timestamptz NOT NULL DEFAULT now(),  -- DEFAULT 는 설계 제안
    updated_at      timestamptz NOT NULL DEFAULT now(),  -- 설계 제안
    version         integer     NOT NULL DEFAULT 0,      -- 설계 제안: 낙관적 잠금
    CONSTRAINT pk_alert PRIMARY KEY (id),
    CONSTRAINT fk_alert_ward FOREIGN KEY (ward_id) REFERENCES ward (id),
    CONSTRAINT uk_alert_event_id UNIQUE (event_id),
    CONSTRAINT ck_alert_closed_at CHECK (status <> 'CLOSED' OR closed_at IS NOT NULL)
);
-- 설계 제안: 미처리 경보 목록, 환자 카드, 병동별 경보 목록(환자 미확인 포함, FK 인덱스 겸함)
CREATE INDEX ix_alert_status_occurred ON alert (status, occurred_at);
CREATE INDEX ix_alert_patient_occurred ON alert (emr_patient_id, occurred_at DESC);
CREATE INDEX ix_alert_ward_occurred ON alert (ward_id, occurred_at DESC);

COMMENT ON TABLE  alert                IS '경보. 발생·첫 방문·현장 확인·종료를 한 행에 기록';
COMMENT ON COLUMN alert.event_id       IS '보낸 쪽 이벤트 ID. 중복 방지';
COMMENT ON COLUMN alert.type           IS 'FALL / FALL_SUSPECT / BEHAVIOR';
COMMENT ON COLUMN alert.status         IS 'FALL: OPEN → CONFIRMED(현장 확인) → CLOSED(낙상 후처리 초안 확정). NOT_FALL: OPEN → CLOSED(현장 확인과 함께)';
COMMENT ON COLUMN alert.tag_id         IS '환자 태그 코드(예: patient-tag-01). BEHAVIOR 는 없을 수 있음. FK 대상 미확정';
COMMENT ON COLUMN alert.emr_patient_id IS 'EMR 환자 ID. 태그 매핑 실패 시 NULL(환자 미확인 경보)';
COMMENT ON COLUMN alert.device_serial  IS '감지 기기';
COMMENT ON COLUMN alert.ward_id        IS '경보가 난 병동. 환자 미확인 경보도 병동별로 조회';
COMMENT ON COLUMN alert.room_name      IS '발생 당시 병실(EMR roomName, 예: 305호). 환자가 옮겨도 바꾸지 않음';
COMMENT ON COLUMN alert.bed_no         IS '발생 당시 침상 번호(EMR bedNo)';
COMMENT ON COLUMN alert.fall_high_risk IS '발생 당시 낙상 고위험 여부(EMR fallHighRisk). 환자 미확인이면 NULL';
COMMENT ON COLUMN alert.payload        IS '유형별 부가 정보. FALL_SUSPECT 의 키는 docs/설계(ERD)/정리본/03_낙상.md 3.4';
COMMENT ON COLUMN alert.source         IS 'AUTO / MANUAL / REPLAY';
COMMENT ON COLUMN alert.occurred_at    IS '발생 시각(장비 시각)';
COMMENT ON COLUMN alert.arrived_by     IS '첫 방문 간호사 EMR staffId';
COMMENT ON COLUMN alert.confirmed_by   IS '현장 확인 간호사 EMR staffId';
COMMENT ON COLUMN alert.result         IS '낙상 FALL / NOT_FALL, 이상 패턴 CHECKED / NO_ISSUE / ACTION_TAKEN';
COMMENT ON COLUMN alert.created_at     IS '서버 수신 시각';
COMMENT ON COLUMN alert.updated_at     IS '마지막 갱신 시각(도착·확인·종료, 낙상 경보 묶기). 설계 제안';
COMMENT ON COLUMN alert.version        IS '낙관적 잠금 버전. 갱신할 때마다 1 증가. 설계 제안';

-- ---------------------------------------------------------------------
-- visit: 간호사의 환자 방문
-- ---------------------------------------------------------------------
CREATE TABLE visit (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    staff_id        text        NOT NULL,
    nurse_name      text,                  -- V15: visit.changed nurseName (JWT)
    ward_id         text,                  -- V15: 방문 간호사 병동 코드(JWT). 실시간 알림 병동
    tag_id          text        NOT NULL,  -- 미확정(CH-3): FK 대상
    emr_patient_id  text,                  -- V15: 미등록·미연결 태그면 NULL(방문은 열림)
    started_at      timestamptz NOT NULL,
    ended_at        timestamptz,
    end_type        text,                  -- CH-11: REQUESTED(앱 종료 요청) / TIMEOUT(30분 자동 종료)
    source          text        NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_visit PRIMARY KEY (id),
    CONSTRAINT ck_visit_source CHECK (source IN ('AUTO', 'MANUAL', 'REPLAY')),
    CONSTRAINT ck_visit_end_type CHECK (end_type IS NULL OR end_type IN ('REQUESTED', 'TIMEOUT')),
    CONSTRAINT ck_visit_ended CHECK ((ended_at IS NULL) = (end_type IS NULL)),
    CONSTRAINT ck_visit_range CHECK (ended_at IS NULL OR ended_at >= started_at)
);
-- 같은 간호사·환자의 열린 방문 하나(V15). 라운딩 중 여러 환자 방문은 동시에 열려 있어도 된다
CREATE UNIQUE INDEX uk_visit_open_staff_patient ON visit (staff_id, emr_patient_id) WHERE ended_at IS NULL AND emr_patient_id IS NOT NULL;
CREATE UNIQUE INDEX uk_visit_open_staff_unlinked_tag ON visit (staff_id, tag_id) WHERE ended_at IS NULL AND emr_patient_id IS NULL;
-- 30분 자동 종료 대상
CREATE INDEX ix_visit_open_started ON visit (started_at) WHERE ended_at IS NULL;
-- 설계 제안: 마지막 방문 조회(VIS-02)
CREATE INDEX ix_visit_patient_started ON visit (emr_patient_id, started_at DESC);

COMMENT ON TABLE  visit          IS '간호사의 환자 방문';
COMMENT ON COLUMN visit.staff_id IS '방문 간호사 EMR staffId (JWT)';
COMMENT ON COLUMN visit.tag_id   IS '앱이 보낸 환자 태그 코드. FK 대상 미확정';
COMMENT ON COLUMN visit.ended_at IS 'NULL 이면 열린 방문';
COMMENT ON COLUMN visit.end_type IS 'REQUESTED(앱 종료 요청) / TIMEOUT(30분 자동 종료)';
COMMENT ON COLUMN visit.source   IS 'AUTO / MANUAL / REPLAY';

-- ---------------------------------------------------------------------
-- capture: 구술 접수
-- ---------------------------------------------------------------------
CREATE TABLE capture (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    staff_id        text        NOT NULL,
    captured_at     timestamptz NOT NULL,
    template_type   text        NOT NULL,
    -- candidate_tag_ids: 미확정(CH-14). 저장 방식이 정해지면 추가
    alert_id        uuid,
    process_status  text,                  -- 미확정(CH-15): 값·재시도 방식
    created_at      timestamptz NOT NULL DEFAULT now(),  -- DEFAULT 는 설계 제안
    CONSTRAINT pk_capture PRIMARY KEY (id),
    CONSTRAINT fk_capture_alert FOREIGN KEY (alert_id) REFERENCES alert (id)
);
CREATE INDEX ix_capture_alert ON capture (alert_id);  -- 설계 제안: FK 인덱스
COMMENT ON TABLE  capture                IS '구술 접수 한 건';
COMMENT ON COLUMN capture.staff_id       IS '작성자 EMR staffId (JWT)';
COMMENT ON COLUMN capture.template_type  IS 'ROUNDING / FALL_FOLLOWUP';
COMMENT ON COLUMN capture.alert_id       IS '낙상 후처리 대상 경보';
COMMENT ON COLUMN capture.process_status IS 'GPT 처리 실패 상태·재시도. 값 미확정';
COMMENT ON COLUMN capture.created_at     IS '접수 시각';

-- ---------------------------------------------------------------------
-- utterance: 구술의 발화
--   수정 요청(보관 규칙): 초안 확정 전까지만 두는 임시 데이터. 수정은 덮어쓰기(이력 없음).
--   확정해 EMR 로 보내면 같은 구술의 draft·draft_field 와 함께 삭제(capture 는 남음)
-- ---------------------------------------------------------------------
CREATE TABLE utterance (
    id          uuid    NOT NULL DEFAULT gen_random_uuid(),
    capture_id  uuid    NOT NULL,
    seq         integer NOT NULL,
    speaker     text    NOT NULL,
    text        text    NOT NULL,
    start_sec   integer NOT NULL,
    CONSTRAINT pk_utterance PRIMARY KEY (id),
    CONSTRAINT fk_utterance_capture FOREIGN KEY (capture_id) REFERENCES capture (id),
    CONSTRAINT uk_utterance_capture_seq UNIQUE (capture_id, seq)  -- 설계 제안
);
COMMENT ON TABLE  utterance           IS '구술의 발화 단위. 초안 근거 연결에 사용. 확정 전 임시, 수정은 덮어쓰기, EMR 전송 후 삭제';
COMMENT ON COLUMN utterance.seq       IS '발화 순서';
COMMENT ON COLUMN utterance.speaker   IS 'NURSE / PATIENT / OTHER';
COMMENT ON COLUMN utterance.start_sec IS '구술 시작 기준 초';

-- ---------------------------------------------------------------------
-- draft: 간호기록 초안
--   수정 요청(보관 규칙): 확정 전까지만 두는 임시 데이터. 수정은 덮어쓰기(이력 없음).
--   확정해 EMR 로 보내면 draft_field·utterance 와 함께 삭제
--   alert_id 에 UK 를 걸지 않음: 정리본의 경보–초안 0..1 표기가 다른 관계와 모순(CH-10)
-- ---------------------------------------------------------------------
CREATE TABLE draft (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    capture_id      uuid        NOT NULL,
    staff_id        text        NOT NULL,
    emr_patient_id  text,
    needs_patient   boolean     NOT NULL,
    template_type   text        NOT NULL,
    status          text        NOT NULL,
    alert_id        uuid,
    location        text,
    external_id     text        NOT NULL,  -- 생성 규칙 미확정(CH-16)
    emr_record_id   text,
    confirmed_at    timestamptz,
    sent_at         timestamptz,           -- 정리본 "(제안)"
    created_at      timestamptz NOT NULL DEFAULT now(),  -- DEFAULT 는 설계 제안
    updated_at      timestamptz NOT NULL DEFAULT now(),  -- 설계 제안
    version         integer     NOT NULL DEFAULT 0,      -- 설계 제안: 낙관적 잠금
    CONSTRAINT pk_draft PRIMARY KEY (id),
    CONSTRAINT fk_draft_capture FOREIGN KEY (capture_id) REFERENCES capture (id),
    CONSTRAINT fk_draft_alert FOREIGN KEY (alert_id) REFERENCES alert (id),
    CONSTRAINT uk_draft_capture UNIQUE (capture_id),
    CONSTRAINT uk_draft_external_id UNIQUE (external_id),                                      -- 설계 제안
    CONSTRAINT ck_draft_patient_before_confirm CHECK (status = 'DRAFT' OR emr_patient_id IS NOT NULL),  -- 설계 제안
    CONSTRAINT ck_draft_sent_has_record CHECK (status <> 'SENT' OR emr_record_id IS NOT NULL)          -- 설계 제안
);
CREATE INDEX ix_draft_alert ON draft (alert_id);  -- 설계 제안: FK 인덱스
COMMENT ON TABLE  draft                IS '간호기록 초안. 구술 1건당 1건. 확정 전 임시, EMR 전송 후 삭제';
COMMENT ON COLUMN draft.staff_id       IS '작성자 EMR staffId. 본인만 조회·수정';
COMMENT ON COLUMN draft.emr_patient_id IS '대상 환자. 미지정이면 NULL, 미지정 상태로는 확정 불가';
COMMENT ON COLUMN draft.needs_patient  IS '환자 직접 지정 필요';
COMMENT ON COLUMN draft.template_type  IS 'ROUNDING / FALL_FOLLOWUP. capture 와 같은 값';
COMMENT ON COLUMN draft.status         IS 'DRAFT → CONFIRMED → SENT / SEND_FAILED';
COMMENT ON COLUMN draft.alert_id       IS '낙상 후처리 초안이면 대상 경보';
COMMENT ON COLUMN draft.location       IS '구역명(백엔드 1 POS-04 결과)';
COMMENT ON COLUMN draft.external_id    IS 'EMR 중복 방지 키 (예: DRAFT-88). 재전송 시 같은 값';
COMMENT ON COLUMN draft.emr_record_id  IS 'SENT 일 때 EMR 기록 ID';
COMMENT ON COLUMN draft.confirmed_at   IS '확정 시각. 이후 수정 불가';
COMMENT ON COLUMN draft.sent_at        IS 'EMR 전송 성공 시각';
COMMENT ON COLUMN draft.updated_at     IS '마지막 갱신 시각. 설계 제안';
COMMENT ON COLUMN draft.version        IS '낙관적 잠금 버전. 앱·웹 동시 수정 방지. 설계 제안';

-- ---------------------------------------------------------------------
-- draft_field: 초안의 칸별 값
--   미확정(CH-19): draft 의 JSON 컬럼으로 대신할 수도 있음
-- ---------------------------------------------------------------------
CREATE TABLE draft_field (
    id        uuid NOT NULL DEFAULT gen_random_uuid(),  -- 정리본에 PK 없음. V1 규칙 적용
    draft_id  uuid NOT NULL,
    key       text NOT NULL,
    value     text NOT NULL,
    CONSTRAINT pk_draft_field PRIMARY KEY (id),
    -- 설계 제안: draft 를 지우면 칸 값도 함께 지움(보관 규칙)
    CONSTRAINT fk_draft_field_draft FOREIGN KEY (draft_id) REFERENCES draft (id) ON DELETE CASCADE,
    CONSTRAINT uk_draft_field_draft_key UNIQUE (draft_id, key)  -- 설계 제안
);
COMMENT ON TABLE  draft_field     IS '초안의 칸별 값. 저장 방식 미확정';
COMMENT ON COLUMN draft_field.key IS '칸 키. EMR fields key·템플릿 칸 key 와 같게';


-- >>>>> 03_낙상.sql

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

COMMIT;
