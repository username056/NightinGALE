-- S15P31C101-330: 자동 EMR 전송 상태와 수동 복사 보조 흐름
ALTER TABLE draft DROP CONSTRAINT ck_draft_status;

ALTER TABLE draft
    ADD CONSTRAINT ck_draft_status
        CHECK (status IN (
            'DRAFT', 'CONFIRMED', 'SENDING', 'SENT',
            'SEND_FAILED', 'SEND_UNKNOWN', 'COPIED'
        ));

COMMENT ON COLUMN draft.status IS
    'DRAFT → CONFIRMED → SENDING → SENT/SEND_FAILED/SEND_UNKNOWN, SEND_FAILED → COPIED';
