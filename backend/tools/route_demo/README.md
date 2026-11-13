# route_demo

경로 판정(`backend/src/main/java/.../route`, 설계 `docs/이상행동/3_이동경로이상/경로_판정_GMS.md`)을 확인하는 시연 데이터.
가상 환자 한 명이 221호 침대에서 14일 동안 평소대로 다닌 이동과, 오늘의 평소와 다른 이동을 `position_log` 에 넣는다.
실제 환자 데이터가 아니다.

## 들어가는 것

| 구분 | 내용 |
|---|---|
| 평소 14일 | 하루 6번 왕복: 새벽 화장실(14일 중 12일), 아침 화장실, 오전 창가, 오후 휴게실, 저녁 화장실, 취침 전 화장실 |
| 오늘, 평소대로 | 화장실 왕복 (55분 전). 판정 `routine` 이 기대값 |
| 오늘, 옆 병실 | 222호 안으로 들어감 (42분 전) |
| 오늘, 왔다 갔다 | 화장실로 가다가 복도에서 되돌아오기를 반복 (28분 전) |
| 새벽, 비상계단 | 가장 최근 새벽 03:12 에 복도 서쪽 끝을 지나 비상계단 안으로 |

- 시각은 넣는 순간을 기준으로 계산된다. 언제 넣어도 평소 14일과 방금 일어난 이동이 된다.
- 위치는 `source = REPLAY` 로 들어간다. 하루 지표 집계(보행 속도 등)는 REPLAY 를 빼므로 그쪽 판정에는 섞이지 않는다.
- 전용 태그(`route-demo-tag`)를 만들어 쓴다. 실제 태그에 넣으면 진짜 위치와 섞인다.
- 메모리의 실시간 위치에는 들어가지 않으므로 지도의 태그 위치나 위험 구역 경보는 생기지 않는다.

## 넣기

```bash
psql -v tag=route-demo-tag -v patient=<EMR 환자 ID> -f seed_route_demo.sql
```

- `patient` 는 태그가 연결되지 않은 환자로 고른다(이미 태그가 있는 환자에 연결하면 그 환자의 태그 표시가 바뀐다).
- 서버 DB 는 컨테이너 안에 있으므로 `docker compose exec -T postgres psql -U <사용자> -d <DB> -v ... -f -` 에 파일을 표준 입력으로 준다.
- 다시 실행하면 그 태그의 시연 위치와 이동·판정을 지우고 새로 넣는다.

## 확인

넣은 뒤 서버가 10초 안에 이동을 만들고, 최근 24시간 안의 이동을 한 바퀴(10초)에 3개씩 판정한다.

```
GET /api/patients/<EMR 환자 ID>/routes                      이동과 판정
GET /api/patients/<EMR 환자 ID>/routes?onlyDifferent=true   "평소 경로와 다름"만
GET /api/patients/<EMR 환자 ID>/routes/<tripId>/map         지도 그림(PNG)
```

DB 에서 바로 보려면:

```sql
SELECT t.started_at, t.from_zone, t.to_zone, j.status, j.deviation_type, j.note, j.votes_different, j.votes
  FROM route_trip t LEFT JOIN route_judgment j ON j.trip_id = t.id
 WHERE t.device_id = (SELECT id FROM device WHERE code = 'route-demo-tag')
   AND t.started_at > now() - interval '1 day'
 ORDER BY t.started_at;
```

## 고치기

SQL 은 테스트 코드가 만든다. `backend/src/test/java/com/ssafy/nightingale/route/RouteDemoData.java` 를 고치고
`RouteDemoSeedWriterTest` 를 돌리면 `backend/build/route-demo/seed_route_demo.sql` 이 나온다. 그 파일을 여기에 복사한다.

## 지우기

`seed_route_demo.sql` 끝의 주석에 있는 SQL 을 실행한다(이동·판정, 시연 위치, 환자 연결, 태그).
