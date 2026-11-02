-- 장치와 환자–태그 연결. docs/설계(ERD)/Schema/00_공통.sql 의 device·patient_link 그대로.
-- 낙상 가속도 수신(accel_batch.device_id FK)과 경보의 환자 찾기에 필요하다. 등록 API 는 S15P31C101-268·270.

CREATE TABLE device (
    id            uuid        NOT NULL DEFAULT gen_random_uuid(),
    code          text        NOT NULL,
    kind          text        NOT NULL,
    board         text,
    uwb_addr      text,
    ward_id       uuid,
    staff_id      text,
    ref_height_m  numeric,
    battery_pct   smallint,
    last_seen_at  timestamptz,
    created_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_device PRIMARY KEY (id),
    CONSTRAINT fk_device_ward FOREIGN KEY (ward_id) REFERENCES ward (id),
    CONSTRAINT uk_device_code UNIQUE (code)
);
CREATE INDEX ix_device_ward ON device (ward_id);

COMMENT ON TABLE  device              IS '장치(환자 태그·간호사 폰·앵커)';
COMMENT ON COLUMN device.code         IS '팀 공통 논리 ID (예: patient-tag-01, anchor-A, nurse1). UWB 계약의 target_id·producer_id';
COMMENT ON COLUMN device.kind         IS 'patient_tag / nurse_phone / anchor (위치추적 정리본). 값 표기 미확정(CM-7)';
COMMENT ON COLUMN device.board        IS 'c33_shield / stella / phone';
COMMENT ON COLUMN device.uwb_addr     IS '현재 UWB 주소. 폰은 세션마다 바뀔 수 있어 식별에 쓰지 않음';
COMMENT ON COLUMN device.staff_id     IS 'nurse_phone 일 때 EMR staffId (예: N-001). FK 아님';
COMMENT ON COLUMN device.ref_height_m IS '미확정(D7). 대상 기준 높이(m)';
COMMENT ON COLUMN device.battery_pct  IS '배터리(%)';
COMMENT ON COLUMN device.last_seen_at IS '마지막 수신 시각. 같은 행에 쓰기가 몰리지 않게 몇 초 간격으로만 갱신';

CREATE TABLE patient_link (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    emr_patient_id  text        NOT NULL,
    device_id       uuid        NOT NULL,
    linked_at       timestamptz NOT NULL,
    unlinked_at     timestamptz,
    CONSTRAINT pk_patient_link PRIMARY KEY (id),
    CONSTRAINT fk_patient_link_device FOREIGN KEY (device_id) REFERENCES device (id)
);
-- 태그 하나에 활성 환자 한 명
CREATE UNIQUE INDEX uk_patient_link_active_device ON patient_link (device_id) WHERE unlinked_at IS NULL;
CREATE INDEX ix_patient_link_device ON patient_link (device_id);
CREATE INDEX ix_patient_link_emr_patient ON patient_link (emr_patient_id);

COMMENT ON TABLE  patient_link                IS 'EMR 환자 ↔ 환자 태그 연결 이력. 환자 정보는 저장하지 않음';
COMMENT ON COLUMN patient_link.emr_patient_id IS 'EMR 환자 ID (예: P-0001). FK 아님';
COMMENT ON COLUMN patient_link.unlinked_at    IS '연결 종료(태그 교체·퇴원). NULL 이면 활성';

-- 기본 환자 태그. 등록 API(S15P31C101-268) 전까지 시연·수집용. 코드는 UWB 시뮬레이터(tools/uwb_sim)와 같다.
INSERT INTO device (code, kind, board, ward_id)
SELECT t.code, 'patient_tag', 'stella', w.id
FROM (VALUES ('patient-tag-01'), ('patient-tag-02'), ('patient-tag-03')) AS t(code)
CROSS JOIN ward w
WHERE w.code = 'ward-3';
