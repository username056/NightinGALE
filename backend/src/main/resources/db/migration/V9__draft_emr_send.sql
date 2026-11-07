-- S15P31C101-332: Mock EMR 자동 전송의 시도·결과 추적
--   send_attempt       실제 HTTP 호출 횟수(최초 전송 포함). 선점할 때 1 올리고 그 값을 그 시도의 번호(fencing token)로 씀
--   prepare_attempt    EMR 본문 생성 연속 실패 횟수. 본문을 만든 뒤 HTTP 선점에 성공하면 0으로 초기화
--   send_uncertain     한 번이라도 저장 여부를 몰랐으면 true. 다시 false 로 안 내림. true 면 수동 복사(SEND_FAILED)를 열지 않음
--   sending_started_at 이번 시도를 선점한 시각. 결과가 반영되지 않은 채 lease 를 넘기면 회수
--   next_send_at       결과가 반영된 재시도 대기 건의 다음 시도 가능 시각. NULL 이면 결과 대기(또는 결과 없음) 상태
--   next_prepare_at    본문 생성에 실패한 건의 다음 생성 가능 시각. 상한에 닿아 끝나거나 선점에 성공하면 NULL
--   send_error         마지막 실패 종류(CONNECTION_REFUSED, TIMEOUT, EXTERNAL_ID_CONFLICT, MAX_ATTEMPTS 등)
--   resend_requested_at 간호사의 다시 보내기 대기 요청 시각(SEND_UNKNOWN 만). worker 가 선점하거나 SENT 가 되면 NULL
--   resend_requested_by 마지막 다시 보내기 요청 간호사 staffId. 감사용이라 지우지 않음
ALTER TABLE draft
    ADD COLUMN send_attempt       integer     NOT NULL DEFAULT 0,
    ADD COLUMN prepare_attempt    integer     NOT NULL DEFAULT 0,
    ADD COLUMN send_uncertain     boolean     NOT NULL DEFAULT false,
    ADD COLUMN sending_started_at timestamptz,
    ADD COLUMN next_send_at       timestamptz,
    ADD COLUMN next_prepare_at    timestamptz,
    ADD COLUMN sent_at            timestamptz,
    ADD COLUMN emr_record_id      text,
    ADD COLUMN send_error         text,
    ADD COLUMN resend_requested_at timestamptz,
    ADD COLUMN resend_requested_by text;

ALTER TABLE draft
    ADD CONSTRAINT ck_draft_send_attempt CHECK (send_attempt >= 0),
    ADD CONSTRAINT ck_draft_prepare_attempt CHECK (prepare_attempt >= 0),
    ADD CONSTRAINT ck_draft_sending_started CHECK (status <> 'SENDING' OR sending_started_at IS NOT NULL),
    ADD CONSTRAINT ck_draft_sent_audit CHECK (
        status <> 'SENT' OR (sent_at IS NOT NULL AND emr_record_id IS NOT NULL)
    ),
    ADD CONSTRAINT ck_draft_send_failure_error CHECK (
        status NOT IN ('SEND_FAILED', 'SEND_UNKNOWN') OR send_error IS NOT NULL
    ),
    -- 수동 복사(SEND_FAILED·그 뒤 COPIED)는 한 번도 저장 여부를 몰랐던 적이 없을 때만 열림. 앱 규칙이 틀려도 중복 입력을 DB 가 막음
    ADD CONSTRAINT ck_draft_copy_requires_certain CHECK (
        status NOT IN ('SEND_FAILED', 'COPIED') OR send_uncertain = false
    ),
    -- 다시 보내기 대기 요청은 SEND_UNKNOWN 에만. 상태가 바뀌는 쪽(선점·SENT)이 요청을 지우지 않으면 DB 가 막음
    ADD CONSTRAINT ck_draft_resend_pending CHECK (resend_requested_at IS NULL OR status = 'SEND_UNKNOWN'),
    ADD CONSTRAINT ck_draft_resend_requester CHECK (
        resend_requested_at IS NULL OR resend_requested_by IS NOT NULL
    ),
    -- 서로 다른 초안이 같은 EMR 기록으로 완료되지 않게. NULL 은 여러 행이 가져도 됨
    ADD CONSTRAINT uk_draft_emr_record UNIQUE (emr_record_id);

-- 회수 스케줄러의 네 후보 조회에 맞춘 부분 인덱스
CREATE INDEX ix_draft_send_confirmed ON draft (confirmed_at, id) WHERE status = 'CONFIRMED';
CREATE INDEX ix_draft_send_retry ON draft (next_send_at, id)
    WHERE status = 'SENDING' AND next_send_at IS NOT NULL;
CREATE INDEX ix_draft_send_stale ON draft (sending_started_at, id)
    WHERE status = 'SENDING' AND next_send_at IS NULL;
CREATE INDEX ix_draft_send_resend ON draft (resend_requested_at, id)
    WHERE status = 'SEND_UNKNOWN' AND resend_requested_at IS NOT NULL;
