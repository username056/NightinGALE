-- 병동. docs/설계(ERD)/Schema/00_공통.sql 의 ward 그대로.
-- 경보 저장(alert.ward_id FK)에 필요해 테이블과 기본 병동만 둔다.

CREATE TABLE ward (
    id          uuid        NOT NULL DEFAULT gen_random_uuid(),
    code        text        NOT NULL,
    name        text        NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_ward PRIMARY KEY (id),
    CONSTRAINT uk_ward_code UNIQUE (code)
);
COMMENT ON TABLE  ward      IS '병동';
COMMENT ON COLUMN ward.code IS 'EMR 병동 ID (예: ward-3)';

-- 기본 병동. backend/mock-emr 시드(patients.json, staff.json)에 있는 병동과 맞춘다.
INSERT INTO ward (code, name) VALUES
    ('ward-3', '3병동'),
    ('ward-2', '2병동');
