-- 병동 배치 설정(layout_version)과 구역(zone). docs/설계(ERD)/Schema/00_공통.sql 을 따르되 아래만 정해서 넣는다.
--   D1: 설정을 바꾸면 새 행을 만든다(불변). 그래서 zone 의 부모는 layout_version 이고 FK 를 건다.
--   CM-3·CM-8 등 아직 테이블이 정해지지 않은 평면도(벽·문·창)·앵커·침상·출입문·mmWave·관리자 설정값은 extras(jsonb) 에 둔다.
--   도면 이미지가 아직 없어 floor_plan_key·px_per_m·축 설명 컬럼은 넣지 않는다.
--   좌표는 numeric 대신 double precision. 측위·화면 모두 실수로 다룬다.
--   zone.seq: 위치 서버가 앞에서부터 처음 맞는 구역을 쓰므로 등록 순서를 남긴다.
--   zone.bed_no 는 넣지 않는다. 침상은 extras.beds 의 bedNo.
-- 등록·조회 API 는 S15P31C101-272. 요청·응답 구조는 공통 도면 frontend/src/mocks/data/lab-layout.json 과 같다.

CREATE TABLE layout_version (
    id              uuid             NOT NULL DEFAULT gen_random_uuid(),
    ward_id         uuid             NOT NULL,
    version         text             NOT NULL,
    bounds_min_x_m  double precision NOT NULL,
    bounds_min_y_m  double precision NOT NULL,
    bounds_max_x_m  double precision NOT NULL,
    bounds_max_y_m  double precision NOT NULL,
    extras          jsonb            NOT NULL,
    active          boolean          NOT NULL,
    created_at      timestamptz      NOT NULL DEFAULT now(),
    CONSTRAINT pk_layout_version PRIMARY KEY (id),
    CONSTRAINT fk_layout_version_ward FOREIGN KEY (ward_id) REFERENCES ward (id),
    CONSTRAINT uk_layout_version_version UNIQUE (version)
);
-- 병동당 활성 버전 하나
CREATE UNIQUE INDEX uk_layout_version_active_ward ON layout_version (ward_id) WHERE active;
CREATE INDEX ix_layout_version_ward ON layout_version (ward_id);

COMMENT ON TABLE  layout_version         IS '병동 배치 설정 한 벌. 측정·위치에 실리는 config_version. 바꾸면 새 행';
COMMENT ON COLUMN layout_version.version IS 'config_version 문자열 (예: lab-2026-11-09-v4). 전역 유일';
COMMENT ON COLUMN layout_version.extras  IS '평면도·앵커 좌표 변환·앵커 실측·신호 앵커 별칭·앵커·침상·출입문·mmWave·관리자 설정값. 테이블이 정해지면 옮김';
COMMENT ON COLUMN layout_version.active  IS '현재 쓰는 버전. 병동당 하나';

CREATE TABLE zone (
    id                 uuid     NOT NULL DEFAULT gen_random_uuid(),
    layout_version_id  uuid     NOT NULL,
    seq                integer  NOT NULL,
    code               text     NOT NULL,
    kind               text,
    name               text,
    room_name          text,
    polygon            jsonb    NOT NULL,
    CONSTRAINT pk_zone PRIMARY KEY (id),
    CONSTRAINT fk_zone_layout_version FOREIGN KEY (layout_version_id) REFERENCES layout_version (id),
    CONSTRAINT uk_zone_layout_version_code UNIQUE (layout_version_id, code)
);

COMMENT ON TABLE  zone           IS '구역 다각형(입원실·복도·화장실·출입문)';
COMMENT ON COLUMN zone.seq       IS '등록 순서(0부터). 위치 서버는 앞에서부터 처음 맞는 구역을 쓴다';
COMMENT ON COLUMN zone.code      IS '구역 코드. 위치의 zone_id (예: room-101, corridor)';
COMMENT ON COLUMN zone.kind      IS 'room / corridor / toilet / exit (대시보드 ZoneKind). 값 확정 전(CM-5)이라 CHECK 없음, NULL 허용';
COMMENT ON COLUMN zone.name      IS '표시 이름 (예: 305호). API 의 label';
COMMENT ON COLUMN zone.room_name IS '입원실이면 EMR roomName (예: 305호)';
COMMENT ON COLUMN zone.polygon   IS '[[x, y], ...] (m)';

-- 기본 배치. 3병동에 공통 도면(frontend/src/mocks/data/lab-layout.json, lab-2026-11-09-v4)을 그대로 넣는다.
-- 도면에 없는 관리자 설정값은 기본값, 입원실 구역에는 EMR 병실 이름을 더한다. 이후 도면 변경은 등록 API(PUT /api/wards/ward-3/layout)로.
WITH v AS (
    INSERT INTO layout_version (ward_id, version, bounds_min_x_m, bounds_min_y_m, bounds_max_x_m, bounds_max_y_m, extras, active)
    SELECT w.id, 'lab-2026-11-09-v4', -4.9, 0, 19.5, 13.6,
        '{
          "walls": [],
          "plan": {
            "walls": [
              {"id":"outer-bottom","a":[-4.9,0],"b":[19.5,0],"thickness":0.25},
              {"id":"outer-right","a":[19.5,0],"b":[19.5,13.6],"thickness":0.25},
              {"id":"outer-top","a":[19.5,13.6],"b":[-4.9,13.6],"thickness":0.25},
              {"id":"outer-left","a":[-4.9,13.6],"b":[-4.9,0],"thickness":0.25},
              {"id":"room303-left","a":[0,0],"b":[0,8.1],"thickness":0.25},
              {"id":"staff-left","a":[0,10.6],"b":[0,13.6],"thickness":0.25},
              {"id":"room305-right","a":[14.6,0],"b":[14.6,8.1],"thickness":0.25},
              {"id":"room-between","a":[7.3,0],"b":[7.3,8.1],"thickness":0.15},
              {"id":"room303-front-left","a":[0,8.1],"b":[5.9,8.1],"thickness":0.15},
              {"id":"room303-front-right","a":[6.8,8.1],"b":[7.3,8.1],"thickness":0.15},
              {"id":"room305-front-left","a":[7.3,8.1],"b":[13.2,8.1],"thickness":0.15},
              {"id":"room305-front-right","a":[14.1,8.1],"b":[14.6,8.1],"thickness":0.15},
              {"id":"staff-front","a":[0,10.6],"b":[9.05,10.6],"thickness":0.15},
              {"id":"block-left","a":[11.35,10.6],"b":[11.35,13.6],"thickness":0.15},
              {"id":"block-bottom","a":[11.35,10.6],"b":[19.5,10.6],"thickness":0.15},
              {"id":"stairs-top","a":[-4.9,5.7],"b":[-1.3,5.7],"thickness":0.15},
              {"id":"toilet-top","a":[14.6,8.1],"b":[18.1,8.1],"thickness":0.15}
            ],
            "openings": [
              {"id":"door-303","a":[5.9,8.1],"b":[6.8,8.1],"kind":"sliding","side":-1},
              {"id":"door-305","a":[13.2,8.1],"b":[14.1,8.1],"kind":"sliding","side":-1},
              {"id":"door-staff","a":[9.05,10.6],"b":[11.35,10.6],"kind":"double","side":1}
            ],
            "windows": [
              {"id":"win-303","a":[1.55,0],"b":[5.75,0],"thickness":0.25},
              {"id":"win-305","a":[8.85,0],"b":[13.05,0],"thickness":0.25}
            ],
            "solids": [
              {"id":"block","polygon":[[11.35,10.6],[19.5,10.6],[19.5,13.6],[11.35,13.6]]}
            ]
          },
          "mapTransform": {"tx":14.3,"ty":7.75,"rotDeg":180},
          "anchorsMeasured": {"A":[0,0],"B":[4.1,-0.34],"C":[2.8,7.75]},
          "signalAnchors": [{"id":"A","aliases":["c33-02"]},{"id":"B","aliases":[]},{"id":"C","aliases":[]}],
          "anchors": [],
          "beds": [],
          "doors": [],
          "mmwaveSensors": [],
          "settings": {"bedRadiusM":1.5,"approachRadiusM":3,"nightStart":"22:00","nightEnd":"06:00"}
        }'::jsonb,
        true
    FROM ward w
    WHERE w.code = 'ward-3'
    RETURNING id
)
INSERT INTO zone (layout_version_id, seq, code, kind, name, room_name, polygon)
SELECT v.id, z.seq, z.code, z.kind, z.name, z.room_name, z.polygon::jsonb
FROM v
CROSS JOIN (VALUES
    (0, 'room-303', 'room', '303호', '303호', '[[0,0],[7.3,0],[7.3,8.1],[0,8.1]]'),
    (1, 'room-101', 'room', '305호', '305호', '[[7.3,0],[14.6,0],[14.6,8.1],[7.3,8.1]]'),
    (2, 'corridor', 'corridor', '복도', NULL, '[[0,8.1],[19.5,8.1],[19.5,10.6],[0,10.6]]'),
    (3, 'staff-only', 'room', '관계자 외 출입 금지', NULL, '[[0,10.6],[11.35,10.6],[11.35,13.6],[0,13.6]]'),
    (4, 'lounge', 'corridor', '휴게실', NULL, '[[-4.9,5.7],[0,5.7],[0,13.6],[-4.9,13.6]]'),
    (5, 'stairs', 'exit', '비상계단', NULL, '[[-4.9,0],[0,0],[0,5.7],[-4.9,5.7]]'),
    (6, 'toilet', 'toilet', '화장실', NULL, '[[14.6,0],[19.5,0],[19.5,8.1],[14.6,8.1]]')
) AS z(seq, code, kind, name, room_name, polygon);
