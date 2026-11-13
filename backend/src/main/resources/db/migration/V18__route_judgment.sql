-- 경로 판정(S15P31C101-474): 환자 태그의 이동 한 번(trip)이 평소 다니던 경로와 다른지 GMS(LLM)로 판정한 결과.
-- 설계는 docs/이상행동/경로_판정_GMS.md.
-- position_log(V16)를 읽어 이동 한 번씩 route_trip 에 남기고, 최근 이동만 판정해 route_judgment 에 남긴다.
-- 기존 테이블은 건드리지 않는다. 장치가 지워지면 같이 지워진다(다른 테이블의 정리를 막지 않게).

CREATE TABLE route_trip (
    id              uuid         NOT NULL DEFAULT gen_random_uuid(),
    device_id       uuid         NOT NULL,
    emr_patient_id  text,
    started_at      timestamptz  NOT NULL,
    ended_at        timestamptz  NOT NULL,
    time_slot       text         NOT NULL,
    from_zone       text,
    to_zone         text,
    zone_seq        jsonb        NOT NULL,
    length_m        real         NOT NULL,
    cells           jsonb        NOT NULL,
    path            jsonb        NOT NULL,
    source          text         NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_route_trip PRIMARY KEY (id),
    CONSTRAINT fk_route_trip_device FOREIGN KEY (device_id) REFERENCES device (id) ON DELETE CASCADE,
    CONSTRAINT uk_route_trip_start UNIQUE (device_id, started_at),
    CONSTRAINT ck_route_trip_slot CHECK (time_slot IN ('day', 'night')),
    CONSTRAINT ck_route_trip_source CHECK (source IN ('AUTO', 'REPLAY'))
);
-- 환자 화면 조회(환자·시간 범위)
CREATE INDEX ix_route_trip_patient_time ON route_trip (emr_patient_id, started_at);
-- 아직 판정하지 않은 최근 이동 찾기
CREATE INDEX ix_route_trip_ended ON route_trip (ended_at);

COMMENT ON TABLE  route_trip                IS '환자 태그의 이동 한 번(멈춤 → 이동 → 멈춤). position_log 에서 잘라 만든다';
COMMENT ON COLUMN route_trip.emr_patient_id IS '이동을 시작한 시각에 태그에 연결돼 있던 환자. 없으면 NULL';
COMMENT ON COLUMN route_trip.time_slot      IS 'day / night. 병동 배치 설정의 야간 시간(기본 22:00~06:00)으로 나눈다';
COMMENT ON COLUMN route_trip.from_zone      IS '출발 지점의 구역 ID(position_log.zone_id)';
COMMENT ON COLUMN route_trip.to_zone        IS '도착 지점의 구역 ID';
COMMENT ON COLUMN route_trip.zone_seq       IS '지나간 구역 ID 순서(연속 중복 제거). ["room-101", "corridor", "toilet"]';
COMMENT ON COLUMN route_trip.length_m       IS '이동 길이(점 사이 거리 합, m)';
COMMENT ON COLUMN route_trip.cells          IS '지나간 격자 칸 순서(연속 중복 제거). 칸 이름은 "x,y"(기본 1 m 칸의 정수 좌표)';
COMMENT ON COLUMN route_trip.path           IS '위치 점 [[x, y], ...] (m, 0.1 단위). 지도 그림을 다시 그릴 때 쓴다';
COMMENT ON COLUMN route_trip.source         IS 'AUTO / REPLAY. 점 하나라도 재생·시연 위치면 REPLAY';

CREATE TABLE route_judgment (
    id               uuid         NOT NULL DEFAULT gen_random_uuid(),
    trip_id          uuid         NOT NULL,
    status           text         NOT NULL,
    deviation_type   text,
    where_text       text,
    note             text,
    facts            jsonb        NOT NULL,
    votes            smallint     NOT NULL DEFAULT 0,
    votes_different  smallint     NOT NULL DEFAULT 0,
    model            text,
    with_image       boolean      NOT NULL DEFAULT false,
    nurse_label      text,
    nurse_note       text,
    labeled_by       text,
    labeled_at       timestamptz,
    created_at       timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_route_judgment PRIMARY KEY (id),
    CONSTRAINT fk_route_judgment_trip FOREIGN KEY (trip_id) REFERENCES route_trip (id) ON DELETE CASCADE,
    CONSTRAINT uk_route_judgment_trip UNIQUE (trip_id),
    CONSTRAINT ck_route_judgment_status
        CHECK (status IN ('learning', 'routine', 'same', 'different', 'skipped', 'failed')),
    CONSTRAINT ck_route_judgment_type
        CHECK (deviation_type IS NULL OR deviation_type IN
               ('new_destination', 'detour', 'back_and_forth', 'unusual_time', 'direction_change')),
    CONSTRAINT ck_route_judgment_label
        CHECK (nurse_label IS NULL OR nurse_label IN ('correct', 'wrong', 'usual'))
);
-- 환자별 간호사 평가를 다음 판정의 참고로 꺼낼 때
CREATE INDEX ix_route_judgment_labeled ON route_judgment (labeled_at) WHERE nurse_label IS NOT NULL;

COMMENT ON TABLE  route_judgment                 IS '이동 한 번의 경로 판정. 이동당 1건';
COMMENT ON COLUMN route_judgment.status          IS 'learning(평소 기록이 모자람) / routine(평소 경로와 같아 GMS 를 부르지 않음) / same(GMS: 다르지 않음) / different(GMS: 평소와 다름, AI 추정) / skipped(GMS 꺼짐·하루 한도 초과) / failed(GMS 호출 실패)';
COMMENT ON COLUMN route_judgment.deviation_type  IS 'different 일 때만. new_destination / detour / back_and_forth / unusual_time / direction_change';
COMMENT ON COLUMN route_judgment.where_text      IS '어디서부터 달라졌는지(GMS 가 쓴 말)';
COMMENT ON COLUMN route_judgment.note            IS '화면에 띄울 한 줄(GMS 가 쓴 말). 진단명은 쓰지 않는다';
COMMENT ON COLUMN route_judgment.facts           IS '코드가 계산해 GMS 에 준 사실(평소 목적지, 처음 지나는 칸 수, 되돌아온 횟수 등)';
COMMENT ON COLUMN route_judgment.votes           IS 'GMS 를 부른 횟수 중 형식이 맞는 응답 수';
COMMENT ON COLUMN route_judgment.votes_different IS '그중 "다르다"고 한 수. 과반이어야 different';
COMMENT ON COLUMN route_judgment.with_image      IS '지도 그림을 같이 보냈는지';
COMMENT ON COLUMN route_judgment.nurse_label     IS '간호사 평가. correct(맞음) / wrong(아님) / usual(원래 그럼). 같은 환자의 다음 판정에 참고로 넣는다';
