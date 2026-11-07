-- S15P31C101-593: 접수 간호사 병동(JWT wardId, EMR 병동 코드)
--   초안 준비 알림의 간호사 병동, 미처리 목록의 환자 미정 초안 병동 기준
--   이전에 접수된 행은 NULL(그 행은 간호사 병동 알림·환자 미정 목록에서 빠짐)
ALTER TABLE capture ADD COLUMN ward_id text;
