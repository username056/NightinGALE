-- 이상행동(S15P31C101-453): 보행 속도 저하·활동 반경 감소 판정의 데이터.
-- 설계는 docs/이상행동/이상행동_설계_보행속도_활동반경.md 3절.
-- 파이썬 위치 서버가 MQTT 로 보낸 위치를 position_log 에 쌓고(이동 1 Hz·정지 0.1 Hz), 02:00 에 전날분을 daily_mobility 로
-- 집계해 직전 14일 평소와 비교한 결과를 behavior_finding 에 남긴다. 판정은 pattern 모듈(pattern.detected·스냅샷 patterns)로 웹 카드에 보이고,
-- 경보(alert)는 만들지 않는다(2026-11-10). 기존 테이블은 건드리지 않는다.

CREATE TABLE position_log (
    id           bigserial    NOT NULL,
    device_id    uuid         NOT NULL,
    measured_at  timestamptz  NOT NULL,
    x_m          real         NOT NULL,
    y_m          real         NOT NULL,
    zone_id      text,
    state        text         NOT NULL,
    source       text         NOT NULL,
    CONSTRAINT pk_position_log PRIMARY KEY (id),
    CONSTRAINT fk_position_log_device FOREIGN KEY (device_id) REFERENCES device (id),
    CONSTRAINT ck_position_log_state CHECK (state IN ('valid', 'degraded')),
    CONSTRAINT ck_position_log_source CHECK (source IN ('AUTO', 'REPLAY'))
);
-- 하루 집계(태그·시간 범위)
CREATE INDEX ix_position_log_device_time ON position_log (device_id, measured_at);
-- 보관 기간(30일) 삭제
CREATE INDEX ix_position_log_time ON position_log (measured_at);

COMMENT ON TABLE  position_log             IS '환자 태그 위치 이력. 이동 중 1 Hz, 정지 중 10 초에 1개. 30일 뒤 삭제';
COMMENT ON COLUMN position_log.device_id   IS 'kind = patient_tag 인 장치. 간호사 폰 위치는 저장하지 않음';
COMMENT ON COLUMN position_log.measured_at IS '위치 계산에 쓴 거리를 측정한 시각(UTC)';
COMMENT ON COLUMN position_log.x_m         IS '병동 도면 좌표 x(m)';
COMMENT ON COLUMN position_log.y_m         IS '병동 도면 좌표 y(m)';
COMMENT ON COLUMN position_log.zone_id     IS '(x, y)가 들어 있는 구역';
COMMENT ON COLUMN position_log.state       IS 'valid / degraded. stale·unknown 은 저장하지 않음';
COMMENT ON COLUMN position_log.source      IS 'AUTO / REPLAY. REPLAY 는 재생·시연 플래그가 켜졌을 때만 집계에 포함';

CREATE TABLE daily_mobility (
    id                 uuid        NOT NULL DEFAULT gen_random_uuid(),
    device_id          uuid        NOT NULL,
    emr_patient_id     text,
    day                date        NOT NULL,
    gait_speed_mps     numeric,
    gait_speed_cv      numeric,
    n_gait_segments    integer     NOT NULL DEFAULT 0,
    sustained_walk_m   numeric,
    total_distance_m   numeric,
    radius_m           numeric,
    zones_visited      integer,
    valid_min          integer     NOT NULL DEFAULT 0,
    quality            text        NOT NULL,
    created_at         timestamptz NOT NULL DEFAULT now(),
    updated_at         timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_daily_mobility PRIMARY KEY (id),
    CONSTRAINT fk_daily_mobility_device FOREIGN KEY (device_id) REFERENCES device (id),
    CONSTRAINT uk_daily_mobility UNIQUE (device_id, day),
    CONSTRAINT ck_daily_mobility_quality CHECK (quality IN ('ok', 'insufficient'))
);
-- 환자별 기준선(직전 14일) 조회
CREATE INDEX ix_daily_mobility_patient_day ON daily_mobility (emr_patient_id, day);

COMMENT ON TABLE  daily_mobility                  IS '환자 태그의 하루 이동 지표. 02:00 에 전날 position_log 를 집계. 영구 보관';
COMMENT ON COLUMN daily_mobility.emr_patient_id   IS '집계 시점(그날 정오)에 태그에 연결돼 있던 환자. 없으면 NULL(판정 안 함)';
COMMENT ON COLUMN daily_mobility.day              IS '집계한 날(Asia/Seoul)';
COMMENT ON COLUMN daily_mobility.gait_speed_mps   IS '직선 이동 구간(길이 3 m 이상, 직진도 0.9 이상) 속도의 중앙값. 구간 10개 미만이면 NULL';
COMMENT ON COLUMN daily_mobility.gait_speed_cv    IS '같은 구간 속도의 변동계수(표준편차 / 평균)';
COMMENT ON COLUMN daily_mobility.n_gait_segments  IS '속도 계산에 쓴 직선 이동 구간 수';
COMMENT ON COLUMN daily_mobility.sustained_walk_m IS '멈춤 없이 걸은 최대 길이(m)';
COMMENT ON COLUMN daily_mobility.total_distance_m IS '이동 구간 길이 합(m). 정지 중 지터는 세지 않음';
COMMENT ON COLUMN daily_mobility.radius_m         IS '회전 반경(m). 1 Hz 위치의 평균점에서 떨어진 거리의 RMS';
COMMENT ON COLUMN daily_mobility.zones_visited    IS '그날 머문 구역 종류 수';
COMMENT ON COLUMN daily_mobility.valid_min        IS '위치가 있는 분 수. 240분 미만이면 insufficient';
COMMENT ON COLUMN daily_mobility.quality          IS 'ok / insufficient. insufficient 인 날은 기준선·판정에서 뺌';

CREATE TABLE behavior_finding (
    id              uuid        NOT NULL DEFAULT gen_random_uuid(),
    emr_patient_id  text        NOT NULL,
    device_id       uuid        NOT NULL,
    day             date        NOT NULL,
    item            text        NOT NULL,
    level           text        NOT NULL,
    baseline_mean   numeric,
    baseline_sd     numeric,
    baseline_days   smallint,
    current_value   numeric     NOT NULL,
    unit            text        NOT NULL,
    cum7            numeric,
    started_on      date        NOT NULL,
    days            smallint    NOT NULL,
    quality         text        NOT NULL,
    rules           text[]      NOT NULL,
    evidence        jsonb,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT pk_behavior_finding PRIMARY KEY (id),
    CONSTRAINT fk_behavior_finding_device FOREIGN KEY (device_id) REFERENCES device (id),
    CONSTRAINT uk_behavior_finding_day UNIQUE (emr_patient_id, item, day),
    CONSTRAINT ck_behavior_finding_item CHECK (item IN ('gait_speed', 'activity_range')),
    CONSTRAINT ck_behavior_finding_level CHECK (level IN ('watch', 'change', 'recovered'))
);

COMMENT ON TABLE  behavior_finding               IS '하루 판정 결과. 같은 환자·항목은 하루 1건';
COMMENT ON COLUMN behavior_finding.item          IS 'gait_speed(보행 속도) / activity_range(활동 반경·이동 거리)';
COMMENT ON COLUMN behavior_finding.level         IS 'watch(주의) / change(변화, 경보) / recovered(기준선 안으로 복귀)';
COMMENT ON COLUMN behavior_finding.baseline_mean IS '직전 14일(ok 인 날) 평균';
COMMENT ON COLUMN behavior_finding.baseline_sd   IS '직전 14일 표준편차(하한 적용)';
COMMENT ON COLUMN behavior_finding.baseline_days IS '기준선에 쓴 날 수(7 미만이면 판정 안 함)';
COMMENT ON COLUMN behavior_finding.current_value IS '당일 값. gait_speed 는 m/s, activity_range 는 하루 이동 거리 m';
COMMENT ON COLUMN behavior_finding.cum7          IS '최근 7일 누적 변화(첫날 − 마지막날). gait_speed 만';
COMMENT ON COLUMN behavior_finding.started_on    IS '변화가 시작된 날(CUSUM 변화점 또는 처음 걸린 날)';
COMMENT ON COLUMN behavior_finding.days          IS '시작일부터 며칠째인지';
COMMENT ON COLUMN behavior_finding.rules         IS '걸린 규칙. R1 급변 / R2 누적 / R3 추세 / R4 절대';
COMMENT ON COLUMN behavior_finding.evidence      IS '판정 근거(최근 값·기준선). 경보 카드와 환자 화면이 보여 줌';
