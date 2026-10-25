-- Flyway 첫 마이그레이션. 테이블은 각 기능 브랜치에서 V2 부터 추가한다.
--
-- 규칙
--   파일명  V{번호}__{영역}_{내용}.sql   예) V2__device_tag_anchor.sql, V3__charting_recording_session.sql
--   번호     dev 에 병합된 마지막 번호 + 1. 충돌하면 rebase 후 번호를 올린다.
--   이름     테이블·컬럼은 snake_case. PK 는 id (uuid, gen_random_uuid()).
--   시각     timestamptz 로 저장(UTC). 측정 시각과 서버 수신 시각은 컬럼을 나눈다 (개발 계획서 6.1).
--   환자     환자 원본 정보는 두지 않는다. emr_patient_id 로 참조만 한다 (차팅 계획서 데이터 모델).
--   수정     이미 병합된 마이그레이션은 고치지 않고 새 버전으로 바꾼다.

CREATE EXTENSION IF NOT EXISTS pgcrypto;
