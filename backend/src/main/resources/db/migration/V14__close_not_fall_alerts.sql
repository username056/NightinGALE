-- 오경보 현장 확인은 후처리 차팅 없이 즉시 종료한다.
UPDATE alert
   SET status = 'CLOSED',
       closed_at = COALESCE(closed_at, confirmed_at, updated_at, created_at, occurred_at, now()),
       updated_at = now(),
       version = version + 1
 WHERE status = 'CONFIRMED'
   AND result = 'NOT_FALL';

-- 과거 수동 데이터까지 CLOSED 불변식에 맞춘 뒤 제약을 건다.
UPDATE alert
   SET closed_at = COALESCE(confirmed_at, updated_at, created_at, occurred_at, now()),
       updated_at = now(),
       version = version + 1
 WHERE status = 'CLOSED'
   AND closed_at IS NULL;

ALTER TABLE alert
    ADD CONSTRAINT ck_alert_closed_at
    CHECK (status <> 'CLOSED' OR closed_at IS NOT NULL);

COMMENT ON COLUMN alert.status    IS 'FALL: OPEN → CONFIRMED(현장 확인) → CLOSED(낙상 후처리 초안 확정). NOT_FALL: OPEN → CLOSED(현장 확인과 함께)';
COMMENT ON COLUMN alert.closed_at IS '종료 시각. CLOSED 면 반드시 있음. NOT_FALL 은 confirmed_at 과 같음';
