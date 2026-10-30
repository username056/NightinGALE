-- 경보 테이블
-- - docs/설계(ERD)/Schema/02_차팅.sql 의 alert 그대로

CREATE TABLE alert (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    event_id        text        NOT NULL,
    type            text        NOT NULL,
    status          text        NOT NULL,
    tag_id          text,
    emr_patient_id  text,
    device_serial   text,
    ward_id         uuid,
    room_name       text,
    bed_no          smallint,
    fall_high_risk  boolean,
    payload         jsonb,
    source          text        NOT NULL,
    occurred_at     timestamptz NOT NULL,
    arrived_at      timestamptz,
    arrived_by      text,
    confirmed_at    timestamptz,
    confirmed_by    text,
    result          text,
    closed_at       timestamptz,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    version         integer     NOT NULL DEFAULT 0,
    CONSTRAINT pk_alert PRIMARY KEY (id),
    CONSTRAINT fk_alert_ward FOREIGN KEY (ward_id) REFERENCES ward (id),
    CONSTRAINT uk_alert_event_id UNIQUE (event_id)
);
CREATE INDEX ix_alert_status_occurred ON alert (status, occurred_at);
CREATE INDEX ix_alert_patient_occurred ON alert (emr_patient_id, occurred_at DESC);
CREATE INDEX ix_alert_ward_occurred ON alert (ward_id, occurred_at DESC);

COMMENT ON TABLE  alert                IS '경보. 발생·첫 방문·현장 확인·종료를 한 행에 기록';
COMMENT ON COLUMN alert.event_id       IS '보낸 쪽 이벤트 ID. 중복 방지';
COMMENT ON COLUMN alert.type           IS 'FALL / FALL_SUSPECT / BEHAVIOR';
COMMENT ON COLUMN alert.status         IS 'OPEN → CONFIRMED → CLOSED';
COMMENT ON COLUMN alert.tag_id         IS '환자 태그 코드(예: patient-tag-01). BEHAVIOR 는 없을 수 있음';
COMMENT ON COLUMN alert.emr_patient_id IS 'EMR 환자 ID. 태그 매핑 실패 시 NULL(환자 미확인 경보)';
COMMENT ON COLUMN alert.device_serial  IS '감지 기기';
COMMENT ON COLUMN alert.ward_id        IS '경보가 난 병동. 모르는 병동 코드면 NULL';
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
COMMENT ON COLUMN alert.updated_at     IS '마지막 갱신 시각(도착·확인·종료, 낙상 경보 묶기)';
COMMENT ON COLUMN alert.version        IS '낙관적 잠금 버전. 갱신할 때마다 1 증가';
