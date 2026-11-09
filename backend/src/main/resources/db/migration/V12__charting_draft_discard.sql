-- 확정 전 초안 폐기.
-- 초안·STT·접수는 물리 삭제하고, 음성 자산 행만 삭제 감사와 객체 삭제 회수 근거로 남긴다.

ALTER TABLE audio_asset
    ADD COLUMN deleted_at timestamptz,
    ADD COLUMN deleted_by text,
    ADD COLUMN object_deleted_at timestamptz;

ALTER TABLE audio_asset DROP CONSTRAINT ck_audio_asset_status;
ALTER TABLE audio_asset ADD CONSTRAINT ck_audio_asset_status CHECK (
    status IN ('UPLOAD_PENDING', 'READY', 'FAILED', 'DELETED')
);
ALTER TABLE audio_asset ADD CONSTRAINT ck_audio_asset_deleted_audit CHECK (
    status <> 'DELETED' OR (deleted_at IS NOT NULL AND deleted_by IS NOT NULL)
);
ALTER TABLE audio_asset ADD CONSTRAINT ck_audio_asset_object_deleted CHECK (
    object_deleted_at IS NULL OR status = 'DELETED'
);

CREATE INDEX ix_audio_asset_delete_pending ON audio_asset (deleted_at, id)
    WHERE status = 'DELETED' AND object_deleted_at IS NULL;

COMMENT ON COLUMN audio_asset.deleted_at IS '확정 전 초안을 폐기해 음성 자산을 논리 삭제한 시각';
COMMENT ON COLUMN audio_asset.deleted_by IS '초안을 폐기한 간호사 staffId';
COMMENT ON COLUMN audio_asset.object_deleted_at IS 'RustFS 객체 삭제를 확인한 시각. NULL이면 회수 대상';
