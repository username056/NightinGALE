-- Mock EMR 저장소(H2). 우리 서버(backend)의 DB·마이그레이션과는 따로다.
-- 환자는 DB 가 비었을 때 시드(patients.json)에서 넣고, 간호기록은 MEMR-05 로 받는다.

CREATE TABLE patient (
    emr_patient_id VARCHAR PRIMARY KEY,
    ward_id        VARCHAR NOT NULL,
    name           VARCHAR,
    birth_date     DATE,
    sex            VARCHAR,
    room_name      VARCHAR NOT NULL,
    bed_no         INTEGER NOT NULL,
    fall_high_risk BOOLEAN NOT NULL,
    diagnosis      VARCHAR,
    admitted_at    DATE,
    status         VARCHAR NOT NULL,
    updated_at     TIMESTAMP(9) WITH TIME ZONE
);

-- record_no 는 기록 ID(EMR-REC-0001)의 숫자다. fields_json 은 칸 목록 [{"key", "value"}] 을 받은 순서대로 둔다
CREATE TABLE nursing_record (
    record_no       BIGINT PRIMARY KEY,
    external_id     VARCHAR NOT NULL UNIQUE,
    emr_patient_id  VARCHAR NOT NULL REFERENCES patient (emr_patient_id),
    author_staff_id VARCHAR NOT NULL,
    recorded_at     TIMESTAMP(9) WITH TIME ZONE NOT NULL,
    template_type   VARCHAR NOT NULL,
    fields_json     CHARACTER LARGE OBJECT NOT NULL,
    source          VARCHAR NOT NULL,
    created_at      TIMESTAMP(9) WITH TIME ZONE NOT NULL
);

CREATE INDEX nursing_record_patient_idx ON nursing_record (emr_patient_id);
