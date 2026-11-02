-- 낙상: 태그 가속도 원시값. 태그 묶음 하나가 한 행(축별 배열).
-- ERD 03_낙상 accel_sample(샘플당 1행)에서 바꿈: 50Hz 면 태그당 하루 432만 행이라 묶음 단위로 저장한다(FL-3, 2026-11-02).
-- 수신 API 는 노션 「(낙상 감지) API 명세서」 FD-01. 보관 기간(FL-14)은 발표 범위 밖이라 두지 않는다.

CREATE TABLE accel_batch (
    id            uuid        NOT NULL DEFAULT gen_random_uuid(),
    device_id     uuid        NOT NULL,
    boot_id       text        NOT NULL,
    seq_from      bigint      NOT NULL,
    seq_to        bigint      NOT NULL,
    sample_count  smallint    NOT NULL,
    seq           bigint[]    NOT NULL,
    t_ms          bigint[]    NOT NULL,
    ax_g          real[]      NOT NULL,
    ay_g          real[]      NOT NULL,
    az_g          real[]      NOT NULL,
    range_g       smallint    NOT NULL,
    placement     text        NOT NULL,
    measured_at   timestamptz,
    received_at   timestamptz NOT NULL DEFAULT now(),
    gateway_id    text,
    source        text        NOT NULL,
    CONSTRAINT pk_accel_batch PRIMARY KEY (id),
    CONSTRAINT fk_accel_batch_device FOREIGN KEY (device_id) REFERENCES device (id),
    -- 같은 묶음이 동시에 두 번 들어온 경우의 마지막 방어선. 평소 중복은 seq 로 걸러서 넣지 않는다
    CONSTRAINT uk_accel_batch_first_seq UNIQUE (device_id, boot_id, seq_from)
);
-- 시간 범위 조회(재학습 구간 추출). measured_at 은 시계 동기 전 NULL 이라 received_at 으로 건다
CREATE INDEX ix_accel_batch_device_received ON accel_batch (device_id, received_at);
-- 수신 때 이미 받은 순번 찾기(seq_to >= 새 묶음 첫 순번). 순서대로 들어오면 걸리는 행이 없어 부팅이 길어져도 느려지지 않는다
CREATE INDEX ix_accel_batch_boot_seq_to ON accel_batch (device_id, boot_id, seq_to);

COMMENT ON TABLE  accel_batch              IS '태그 3축 가속도 원시값. 태그 묶음당 1행';
COMMENT ON COLUMN accel_batch.device_id    IS 'kind = patient_tag 인 장치';
COMMENT ON COLUMN accel_batch.boot_id      IS '태그 부팅 ID. 재부팅마다 바뀌고 seq 는 다시 시작';
COMMENT ON COLUMN accel_batch.seq_from     IS '이 행 첫 샘플 순번';
COMMENT ON COLUMN accel_batch.seq_to       IS '이 행 마지막 샘플 순번. 중간에 빠진 순번이 있을 수 있다';
COMMENT ON COLUMN accel_batch.seq          IS '샘플별 순번. 이미 받은 샘플을 다시 받으면 빼고 저장해 빈 순번이 생길 수 있다';
COMMENT ON COLUMN accel_batch.t_ms         IS '샘플별 태그 단조 시각(ms). 계획서 sample_time';
COMMENT ON COLUMN accel_batch.ax_g         IS '샘플별 x축 가속도(g)';
COMMENT ON COLUMN accel_batch.range_g      IS '측정 범위(±g)';
COMMENT ON COLUMN accel_batch.placement    IS '착용 위치 (예: chest_left). 값 목록 미확정(FL-16)';
COMMENT ON COLUMN accel_batch.measured_at  IS '첫 샘플의 공통 시각. 게이트웨이 시계가 동기화되지 않았으면 NULL(FL-7)';
COMMENT ON COLUMN accel_batch.received_at  IS '서버 수신 시각';
COMMENT ON COLUMN accel_batch.gateway_id   IS '보낸 게이트웨이 (예: c33-01)';
COMMENT ON COLUMN accel_batch.source       IS 'AUTO / REPLAY';
