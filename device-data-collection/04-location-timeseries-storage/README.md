# 위치·시계열 데이터 저장 방식 조사 (PostGIS·TimescaleDB)

Jira: S15P31C101-92

관제 서버 DB는 PostgreSQL로 정했다. 위치 이력과 센서 시계열을 그대로 테이블에 넣을지, PostGIS·TimescaleDB 확장을 쓸지 비교한다.

## 1. 우리 데이터의 특징

| 항목 | 값 | 근거 |
|---|---|---|
| 좌표 | 건물 도면 기준 x, y(m) + 층. 위경도가 아님 | 계획서 9.6.1 |
| 쓰기량 | 대원 2명 × 5초 = 시간당 약 1,440행. 잔류자 앱·센서 이벤트를 더해도 사건당 수만 행 | 계획서 9.4, 17 |
| 읽기 | 대원·잔류자 현재 위치, 최근 N분 궤적, 사건 리포트, 재계산용 원시 패킷 재생 | 계획서 9.6.7, 13장 |
| 보관 | 사건 종료 후 7일, 이후 삭제 | 계획서 18.4 |
| 공간 계산 | 위치 계산(삼변측량 등)은 서버 Java 코드에서 한다 | 계획서 9.6 |

→ **양이 매우 작고, 좌표계가 평면(로컬 직교 좌표)이며, 삭제 단위가 "사건"이다.**

## 2. PostGIS

PostgreSQL에 공간 타입·함수·인덱스를 더하는 확장.

- 타입: `geometry(Point, 0)`처럼 SRID 0(단위 없는 평면)으로 도면 좌표를 넣을 수 있다. 위경도라면 `geography` 또는 SRID 4326.
- 함수 예: `ST_DWithin`(반경 안), `ST_Contains`(다각형 안), `ST_Distance`, `ST_MakeLine`(궤적 선).
- 인덱스: GiST 공간 인덱스. "이 방(다각형) 안에 있는 잔류자", "대원 반경 5m 안 잔류자" 같은 질의가 빨라진다.
- Spring/JPA: `hibernate-spatial` + JTS(`org.locationtech.jts.geom.Point`)로 엔티티 필드에 매핑된다.
- Docker: `postgis/postgis` 이미지.

**필요해지는 경우**: 도면에 방·구역 다각형을 그려 "구역별 남은 인원", "수색 완료 구역" 같은 공간 질의를 DB에서 하고 싶을 때. 점 수십 개 수준이면 Java에서 계산해도 충분하다.

## 3. TimescaleDB

PostgreSQL 위에서 시계열 테이블을 자동 분할해 주는 확장.

- **Hypertable**: 일반 테이블을 `create_hypertable('location_log', 'ts')`로 바꾸면 시간 구간별 청크(chunk)로 자동 분할된다. SQL은 그대로.
- **보관 정책**: `add_retention_policy('location_log', INTERVAL '7 days')` → 오래된 청크를 통째로 삭제(DELETE보다 훨씬 가볍다). 하이퍼테이블당 정책 1개.
- **압축**: 오래된 청크를 열 단위로 압축. 최근 데이터는 행 형태로 유지.
- **연속 집계(continuous aggregate)**: 1분·1시간 요약을 자동 갱신. 원본을 지운 구간의 요약을 다시 갱신하면 요약도 사라질 수 있으니 갱신 범위를 주의.
- **라이선스**: 보관 정책·압축·연속 집계는 Apache 2.0 빌드에 없고 TSL(Timescale License) 빌드에 있다. 자체 호스팅은 무료지만, 배포판 패키지에 따라 Apache 빌드만 들어 있는 경우가 있다.
- Docker: `timescale/timescaledb`(기본), `timescale/timescaledb-ha`(PostGIS 포함).
- PostGIS와 함께 쓸 수 있다: 하이퍼테이블에 geometry 열 + GiST 인덱스.

**필요해지는 경우**: 수백만~수억 행, 장기 보관, 대시보드 집계 질의가 많을 때. 우리 데이터량에서는 이점이 거의 없다.

## 4. 확장 없이 PostgreSQL만 쓸 때

| 필요 | 방법 |
|---|---|
| 시간 범위 조회 | `(incident_id, node_id, ts)` 복합 B-tree 인덱스 |
| 대용량 append-only | 시간 순으로만 쌓이면 `ts`에 BRIN 인덱스(B-tree보다 수십~수백 배 작음). 우리 규모에서는 B-tree로 충분 |
| 보관·삭제 | 사건 종료 7일 뒤 배치에서 `incident_id` 단위 DELETE. 행이 적어 vacuum 부담 작음. 커지면 월·주 단위 선언적 파티셔닝 후 `DROP PARTITION` |
| 위치 | `x_m double precision, y_m double precision, floor smallint` 열 |
| 공간 질의 | 대상이 적으므로 Java에서 거리·다각형 포함 계산 |

## 5. 비교

| 기준 | PostgreSQL만 | + PostGIS | + TimescaleDB |
|---|---|---|---|
| 설치·운영 | 기본 | 이미지 교체 | 이미지 교체, 라이선스 빌드 확인 |
| JPA 매핑 | 기본 타입 | hibernate-spatial, JTS | 기본(DDL만 추가) |
| 우리 데이터량 성능 | 충분 | 충분 | 충분(이점 없음) |
| 보관·삭제 | 배치 DELETE | 배치 DELETE | 보관 정책 자동 |
| 공간 질의 | Java 계산 | SQL + 공간 인덱스 | (PostGIS 필요) |
| 테스트(Testcontainers 등) | 쉬움 | 이미지만 바꾸면 됨 | 이미지만 바꾸면 됨 |

## 6. 결론

1. **일반 PostgreSQL로 시작한다.** 위치는 `x_m, y_m, floor` 숫자 열, 시간은 `timestamptz`.
2. 테이블은 성격별로 나눈다.
   - `raw_packet`: 원시 수신 그대로(재계산·디버깅용). append-only. 중복 판정 유니크 키(03 문서).
   - `location_log`: 계산된 위치 이력. append-only. `(incident_id, node_id, ts)` 인덱스.
   - `*_current`(또는 메모리 캐시): 개체별 현재 상태. 갱신(UPSERT).
3. 삭제는 사건 단위 배치(계획서 18.4, `RETENTION_DAYS`). 모든 이력 테이블에 `incident_id`를 둬서 한 번에 지운다.
4. 나중에 바꾸기 쉽게: 시간 열 이름·타입을 통일하고 append-only로 유지하면 TimescaleDB 하이퍼테이블 전환이 DDL 한 줄이다. 구역 다각형 기능이 생기면 그때 PostGIS를 넣고 `geometry(Point,0)` 열을 추가한다.

## 참고

- TimescaleDB 보관 정책 API: https://docs.timescale.com/api/latest/data-retention/add_retention_policy
- TimescaleDB 라이선스(TSL): https://www.tigerdata.com/legal/licenses
- Apache 빌드에서 압축 불가 사례(Zabbix): https://support.zabbix.com/browse/ZBX-20743
- TimescaleDB와 PostgreSQL 확장(PostGIS) 함께 쓰기: https://oneuptime.com/blog/post/2026-01-27-timescaledb-postgresql-extensions/markdown
- BRIN 인덱스(Crunchy Data): https://crunchydata.com/blog/postgresql-brin-indexes-big-data-performance-with-minimal-storage
