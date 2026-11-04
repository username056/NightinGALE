-- 음성 자산 SHA-256 체크섬 필수 (S15P31C101-541)
-- - 업로드 URL 서명에 체크섬이 들어가 저장소가 업로드 때 내용을 검사함 → 발급 요청에서 필수
-- - NOT VALID: 이미 있는 행은 검사하지 않고 이후 추가·수정되는 행에만 강제
--   (V7 이전에 체크섬 없이 직접 넣은 시험용 행이 Capture 에 연결돼 있을 수 있어 지우거나 채울 수 없음)
-- - 기존 행을 정리한 뒤 ALTER TABLE audio_asset VALIDATE CONSTRAINT ck_audio_asset_checksum_required 로 전체 강제
ALTER TABLE audio_asset
    ADD CONSTRAINT ck_audio_asset_checksum_required CHECK (checksum IS NOT NULL) NOT VALID;

COMMENT ON COLUMN audio_asset.checksum IS 'x-amz-checksum-sha256과 같은 표준 base64 SHA-256(44자). V7 이후 필수';
