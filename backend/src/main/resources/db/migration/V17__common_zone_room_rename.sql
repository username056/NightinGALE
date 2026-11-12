-- 병실 이름 변경(S15P31C101-743). 안드로이드 앱 지도에 맞춰 도면 오른쪽 병실(room-101) 305호 → 221호, 왼쪽 병실(room-303) 303호 → 222호.
-- 구역 코드·좌표·벽·문은 그대로라 위치 서버의 zone_id 는 영향이 없다. 이름(name = API label)과 EMR 병실 이름(room_name)만 바꾼다.
--
-- 스냅샷은 환자 roomName 과 구역 room_name 을 이름으로 맞춰 환자를 구역에 붙인다. 그래서 Mock EMR 시드(patients.json)의 병실도 같이 바꿨다.
--
-- V13 주석은 도면 변경을 등록 API 로 하라고 하지만 이번에는 마이그레이션으로 한다.
--   등록 API 로 운영에서만 바꾸면 로컬·테스트 DB 는 303·305호로 남아, 같이 바뀐 Mock EMR 시드와 어긋나 환자의 구역이 빈다.
--   버전은 바꾸지 않는다(D1)는 원칙을 이름 두 칸에 한해 어기는 대신, 지금 쓰는 버전만 바꾸고 이전 버전은 그때 이름대로 둔다.
--   다른 병동 도면에도 같은 구역 코드가 있을 수 있어 ward-3 으로 좁힌다.
-- 이미 만들어진 경보의 alert.room_name 은 발생 당시 병실이라 바꾸지 않는다.
UPDATE zone z
   SET name = r.new_name,
       room_name = r.new_name
  FROM layout_version lv
  JOIN ward w ON w.id = lv.ward_id
 CROSS JOIN (VALUES
       ('room-101', '221호'),
       ('room-303', '222호')
     ) AS r(code, new_name)
 WHERE z.layout_version_id = lv.id
   AND lv.active
   AND w.code = 'ward-3'
   AND z.code = r.code;
