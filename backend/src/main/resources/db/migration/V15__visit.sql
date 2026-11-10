-- 간호사 환자 방문(VIS-01). 앱이 UWB 근접(30 cm·10초)으로 시작하고 멀어지면 끝낸다.
-- - 같은 간호사가 여러 환자 방문을 동시에 열어 둘 수 있다(라운딩). 같은 환자는 열린 방문 하나
-- - 태그에 연결된 환자가 없어도(미등록·미연결) 방문은 연다. 녹음·구술은 그대로 진행되고 초안은 환자 미정으로 간호사가 지정한다
-- - 30분이 지나도 열려 있으면 서버가 TIMEOUT 으로 닫는다
-- - 방문이 시작되면 그 환자의 열린 경보에 첫 도착(arrived_at·arrived_by)을 남긴다

CREATE TABLE visit (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    staff_id        text        NOT NULL,
    nurse_name      text,
    ward_id         text,
    tag_id          text        NOT NULL,
    emr_patient_id  text,
    started_at      timestamptz NOT NULL,
    ended_at        timestamptz,
    end_type        text,
    source          text        NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_visit PRIMARY KEY (id),
    CONSTRAINT ck_visit_source CHECK (source IN ('AUTO', 'MANUAL', 'REPLAY')),
    CONSTRAINT ck_visit_end_type CHECK (end_type IS NULL OR end_type IN ('REQUESTED', 'TIMEOUT')),
    CONSTRAINT ck_visit_ended CHECK ((ended_at IS NULL) = (end_type IS NULL)),
    CONSTRAINT ck_visit_range CHECK (ended_at IS NULL OR ended_at >= started_at)
);

-- 같은 간호사·환자의 열린 방문은 하나. 다른 환자 방문은 동시에 열려 있어도 된다
CREATE UNIQUE INDEX uk_visit_open_staff_patient ON visit (staff_id, emr_patient_id)
    WHERE ended_at IS NULL AND emr_patient_id IS NOT NULL;
-- 환자를 모르는 방문은 같은 간호사·태그로 하나
CREATE UNIQUE INDEX uk_visit_open_staff_unlinked_tag ON visit (staff_id, tag_id)
    WHERE ended_at IS NULL AND emr_patient_id IS NULL;
-- 환자별 마지막 방문(스냅샷 lastVisits), 현장 확인 때 확인 간호사의 방문 찾기
CREATE INDEX ix_visit_patient_started ON visit (emr_patient_id, started_at DESC);
-- 30분 자동 종료 대상
CREATE INDEX ix_visit_open_started ON visit (started_at) WHERE ended_at IS NULL;

COMMENT ON TABLE  visit                IS '간호사 환자 방문. 앱 UWB 근접으로 시작·종료';
COMMENT ON COLUMN visit.staff_id       IS '방문 간호사 EMR staffId(JWT)';
COMMENT ON COLUMN visit.nurse_name     IS '방문 간호사 이름(JWT). visit.changed payload 의 nurseName';
COMMENT ON COLUMN visit.ward_id        IS '방문 간호사 병동 코드(JWT). 실시간 알림을 보낼 병동';
COMMENT ON COLUMN visit.tag_id         IS '앱이 보낸 환자 태그 코드(device.code)';
COMMENT ON COLUMN visit.emr_patient_id IS '시작 시각에 태그에 연결돼 있던 환자. 미등록·미연결 태그면 NULL(도착 기록·현장 확인·lastVisits 에서 빠짐)';
COMMENT ON COLUMN visit.ended_at       IS '종료 시각. NULL 이면 열린 방문';
COMMENT ON COLUMN visit.end_type       IS 'REQUESTED(앱 종료 요청) / TIMEOUT(30분 자동 종료)';
COMMENT ON COLUMN visit.source         IS 'AUTO / MANUAL / REPLAY';

-- 현장 확인 때 확인 간호사가 경보 뒤 그 환자 곁에 있었던 방문. NULL 이면 도착 기록 없이 확인
ALTER TABLE alert ADD COLUMN confirm_visit_id uuid;
ALTER TABLE alert
    ADD CONSTRAINT fk_alert_confirm_visit FOREIGN KEY (confirm_visit_id) REFERENCES visit (id);
COMMENT ON COLUMN alert.confirm_visit_id IS '현장 확인 간호사의 방문(경보 발생~확인 사이에 그 환자 곁). NULL 이면 도착 기록 없이 확인';
