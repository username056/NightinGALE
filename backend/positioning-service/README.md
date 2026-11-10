# positioning-service (UWB 위치 서버)

앵커가 잰 UWB 거리로 태그 위치를 계산한다. 백엔드가 넘긴 거리(MQTT `nightingale/ranges`)를 받아 0.5초마다 위치(`nightingale/positions`, UWB 계획서 6.2)를 낸다. 백엔드 `positioning` 모듈이 받아 `position.updated` 로 안드로이드·웹에 보낸다.

설계: [docs/위치추정/서버_위치계산_설계.md](../../docs/위치추정/서버_위치계산_설계.md) · Jira S15P31C101-625(632)

```
앵커 → 백엔드 ─ nightingale/ranges → [여기] ─ nightingale/positions → 백엔드 → position.updated
```

## 계산

ng-relay(로컬 시험 도구)에서 2026-11-09 실험 방 실측으로 정한 규칙을 그대로 옮겼다(`posserver/engine.py`).

1. 태그·앵커별 최근 1초 거리 중앙값, 보정 `d − 0.21 m`
2. 위치 팀 `trilat2d.solve_xy`(embedded/uwb/positioning)
3. 걸러내기: 거리 일관성 q 3단계(애매하면 부정확·구역 유지, 크게 어긋나면 가려진 앵커 하나 빼고 두 앵커로), 벽 통과 금지(조금 넘으면 벽 앞으로, 같은 구역 2초면 받음. 문틀에서 0.3 m 안으로 지나면 문으로 본다). 앵커 하나의 거리가 아예 없으면 남은 두 앵커의 두 원 교점 중 직전 위치에 가까운 쪽(벽 못 넘음, 도면 안, 앵커 방을 드나들 때만 구역 변경, degraded)
4. 위치 팀 `PositionFilter`(점프 거부·경계·칼만)
5. 거리가 안 오면 제자리, 3초 stale, 30초 unknown
6. 표시 안정화(`posserver/stabilize.py`, **기본 꺼짐** — 11/10 보정 없는 위치가 더 자연스러워 끔, `STABLE_ENABLED=1` 이면 켬): 도면 밖이면 가장 가까운 구역 안으로, 가만히 있으면 마커 고정(1.5초·3.5초 중앙값이 모두 0.9 m 넘게 벗어나야 따라가고, 두 중앙값이 3초 동안 가까워야 다시 고정), valid ↔ degraded 는 1.5초 이어질 때만 바꿈
7. 보낼 위치는 최근 3개(1.5초) 중앙값(`posserver/median.py`, `MEDIAN_N`, 1 이면 끔). 3 m 넘게 건너뛰거나 2초 넘게 끊기면 새로 시작

도면(벽·구역·좌표 변환·앵커 실측 좌표·별칭)은 공통 도면 `frontend/src/mocks/data/lab-layout.json` 하나에서 읽는다. 앵커 A 거리는 낙상 게이트웨이로 와서 이름이 `c33-02` 라 도면의 `signalAnchors` 별칭으로 A 에 붙인다.

## 실행

```bash
uv sync
uv run pytest -q                                   # 11/09 거리 기록 재생이 ng-relay 와 0.1 m 안에서 같은지, 메시지 형식
MQTT_HOST=127.0.0.1 MQTT_PORT=1883 uv run python -m posserver   # 로컬 브로커
```

| 환경 변수 | 기본 | 설명 |
|---|---|---|
| `MQTT_HOST`, `MQTT_PORT` | `mosquitto`, `1883` | 브로커 |
| `MQTT_USERNAME`, `MQTT_PASSWORD` | `positioning`, (빈 값) | 계정(거리 읽기·위치 쓰기) |
| `RANGES_TOPIC`, `POSITIONS_TOPIC` | `nightingale/ranges`, `nightingale/positions` | 토픽 |
| `LAYOUT_PATH` | 이미지 `/app/layout.json` | 공통 도면 |
| `POSITIONING_LIB` | 이미지 `/app/lib`, 레포는 `embedded/uwb/positioning` | 위치 팀 계산 코드 |
| `POS_<필드>` | `engine.Settings` | 문턱값. 예: `POS_OFFSET_M=0.21`, `POS_Q_MIN=-8` |
| `STABLE_<필드>` | `stabilize.StabilizeSettings` | 표시 안정화. 기본 꺼짐, `STABLE_ENABLED=1` 이면 켬. 예: `STABLE_LOCK_M=0.9`(작을수록 빨리 따라가고 더 흔들림) |

## 이미지·배포

- 빌드 문맥은 레포 최상위(`docker build -f backend/positioning-service/Dockerfile .`). 계산 코드·도면을 함께 넣고, 보낼 파일은 `Dockerfile.dockerignore` 가 정한다.
- `--target check` 는 시험만 돈다(CI `positioning-check`). 운영은 `runtime`, compose 서비스 `positioning`.
- 도면이나 위치 팀 코드가 바뀌어 dev 에 머지되면 백엔드 배포 job 이 이미지를 다시 만든다.

## 시험 데이터

`tests/fixtures/corridor_2026-11-09*.csv`: 실험 방(305호)에서 복도를 왕복한 기록 3개. 0.5초마다 앵커별 거리 중앙값(m)과 ng-relay 가 낸 지도 좌표·상태. 계산 규칙을 바꾸면 ng-relay 로 다시 만든다.
