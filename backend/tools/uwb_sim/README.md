# uwb_sim

UWB 보드 없이 위치 계산(개발 계획서 U8)과 서버 수신·처리(ingest) 코드를 먼저 개발·검증하기 위해, 실제 앵커가 낼 법한 거리 측정 데이터를 만드는 시뮬레이터다(S15P31C101-107).

- **하드웨어를 기다리지 않는다**: 출력 `ranges.csv`가 계획서 6.1 「측정 입력」 형식을 따르므로, 이 데이터로 만든 서버·위치 계산 코드에 나중에 실측 데이터만 바꿔 넣으면 된다.
- **정답이 있다**: 매 측정의 실제 위치·정답 거리·장애물을 알기 때문에, 위치 계산이 틀렸을 때 코드 문제인지 환경 문제인지 구분할 수 있다.
- **원하는 상황을 재현한다**: 벽·몸 가림, 측정 실패, 콜백 없는 유실, 앵커 단절, 시각 어긋남을 같은 seed로 언제든 똑같이 만든다.

수치는 모두 가정값 위의 결과이므로 **실제 성능의 근거로 쓰지 않는다**(아래 「주의」).

## 구성

```
레이아웃 + 이동 경로
  → 앵커마다 자기 측정 순간의 정답 위치
  → 장애물 판정(벽 교차·몸 가림)
  → 거리 오차(LOS·NLOS)
  → 시계·전달 지연·유실·단절
  → ranges.csv(측정값) · truth.csv(정답) · meta.json · plot.svg
```

| 단계 | 하는 일 | 코드 (`uwb_sim/`) | 설정 파일 | Jira |
|---|---|---|---|---|
| 가상 병동 | 공간·구역·벽, 앵커, 대상, 측정 지점, 정답 거리(높이 포함 3D) | `model.py` | `layouts/` | S15P31C101-112 |
| LOS 오차 | 가려진 것이 없을 때: 편향 + 가우시안 잡음 + cm 반올림 + 실패 | `noise.py` | `noise/los-default.json` | S15P31C101-113 |
| NLOS 오차 | 벽 교차 판정, 장애물별 초과 거리(길게만 나옴)와 추가 실패 | `geometry.py`, `noise.py` | `noise/nlos-default.json` | S15P31C101-115 |
| 이동 경로 | 경유점·속도·대기 → 측정 주기마다 정답 위치, 진행 방향 기준 몸 가림 | `path.py` | `paths/` | S15P31C101-116 |
| 타이밍·유실 | 앵커별 측정 순간·자기 시계·서버 도착 지연, 콜백 없는 유실, 단절 | `timing.py` | `timing/` | S15P31C101-308 |
| 실행·출력 | 위 단계를 묶어 실행하고 CSV·JSON·SVG로 남김 | `simulate.py`, `plot.py` | (CLI 옵션) | S15P31C101-117 |

그 밖에 `docs/`(sim-layout-01 가시선 분석), `tests/`(unittest)가 있고, 예시 출력은 저장소의 `data/sim/`에 있다.

```
python -m uwb_sim.simulate --path paths/room-to-exit.json --seed 1 --out ../../../data/sim/room-to-exit-seed1
```

한 번 실행하면 측정값·정답·재현 정보·그림이 폴더에 남는다(아래 「CSV 출력과 시각화」).

Python 3.11 이상, 표준 라이브러리만 사용한다.

```
python -m uwb_sim layouts/sim-layout-01.json   # 레이아웃 검증 + 지점별 참값 거리 출력
python -m unittest discover -s tests            # 테스트
```

(이 폴더에서 실행)

## 레이아웃 파일

단위는 m. 좌표는 병동 도면 공통 좌표(계획서 7.1)이며, 설정을 바꾸면 `config_version`을 올린다.

| 항목 | 필드 | 설명 |
|---|---|---|
| space | `unit`, `bounds` | `unit`은 `m`만 허용. `bounds` = [x_min, y_min, x_max, y_max] |
| space.zones | `id`, `polygon` | 구역 다각형. 측정 지점의 `zone_id` 검증과 구역 판정에 사용 |
| space.walls | `id`, `a`, `b`, `kind` | 벽 선분. NLOS 판정(S15P31C101-115)에서 사용 |
| anchors | `id`, `board`, `x`, `y`, `z`, `uwb_addr`, `session_id`, `preamble` | `board`는 `c33_shield`/`stella`. 세션·preamble은 계획서 4.2 |
| targets | `target_id`, `target_kind`, `uwb_addr`, `z`, `interval_ms` | `target_kind`는 `patient_tag`/`nurse_phone`. 폰은 `uwb_addr`가 세션마다 바뀌어 `null` |
| points | `id`, `x`, `y`, `zone_id` | 실제 위치를 아는 측정 지점. U12의 10지점과 맞춘다 |

검증 규칙: id 중복 금지, 앵커 3개 이상이고 일직선이 아님(삼각형 넓이 1 m² 이상), 앵커 preamble 중복 금지, 앵커·지점이 공간 안, 지점이 자기 `zone_id` 안, `patient_tag`는 `uwb_addr` 필수.

`true_distance()`는 앵커와 대상의 3차원 직선거리다. UWB가 재는 값이 이것이므로 높이 차이가 포함된다.

## sim-layout-01의 가정값

실제 모사 병동과 착용 방식이 정해지지 않아 아래는 모두 가정이다. 확정되면 값만 고치고 `config_version`을 올린다.

| 항목 | 가정값 | 확정 방법 |
|---|---|---|
| 공간 | 복도 12 × 2.4 m(끝 1 m는 출입문 구역), 복도 위 입원실 4 × 5 m, 입원실 문 폭 1 m | 모사 공간 실측 |
| 앵커 위치 | A 입원실 입구 옆 복도 벽, B 복도 끝 출입문, C 복도 반대쪽 벽(계획서 2절 초안). 벽에서 5 cm 띄움 | 성능 테스트 후 배치 확정 |
| 앵커 높이 | 1.5 m | 설치 시 실측 |
| 착용 높이 | 태그 1.0 m, 폰 1.2 m | 착용 방식 결정 후 |
| 측거 주기 | 200 ms | U5·C6 실측 |
| 측정 지점 | 입원실 4, 복도 5, 출입문 1 | U12 지점과 맞춤 |

## LOS 거리 오차 모델

가려진 것이 없을 때 보드가 낼 법한 측정값을 만든다.

```
측정값 = 정답 거리 + bias_m + 가우시안 잡음(σ = sigma_m) → cm 단위 반올림, 0 미만은 0 → fail_rate 확률로 실패(None)
```

```python
import random
from uwb_sim import load_layout, load_los_noise, measure_los, true_distance

layout = load_layout("layouts/sim-layout-01.json")
noise = load_los_noise("noise/los-default.json")
rng = random.Random(1)  # 같은 seed면 같은 결과

a, p = layout.anchor("A"), layout.points[0]
d = true_distance(a, p.x, p.y, layout.target("patient-tag-01").z)
measured = measure_los(d, noise.boards[a.board], rng)  # m, 실패면 None
```

파라미터 파일(`noise/los-default.json`)은 앵커 보드(`c33_shield`, `stella`)마다 값을 따로 둔다. 두 보드가 같은 성능이라고 가정하지 않기 때문이다(계획서 C14). 검증 규칙: 두 보드 모두 있어야 함, 모르는 보드 금지, `sigma_m` ≥ 0, 0 ≤ `fail_rate` < 1, `unit`은 m.

| 파라미터 | 뜻 | 기본값(가정) | 실측 후 바꾸는 법(계획서 10.1) |
|---|---|---|---|
| `bias_m` | 항상 일정하게 더 길게(+) 또는 짧게(−) 재는 양 | 0.0 | 1·3·5·10 m에서 (측정 평균 − 줄자 거리)의 평균 |
| `sigma_m` | 잴 때마다 흔들리는 정도(표준편차) | 0.05 | 같은 지점 반복 측정값의 표준편차 |
| `fail_rate` | 가려진 것이 없어도 측정이 실패하는 비율 | 0.01 | 실패 콜백 + 순번 누락 / 전체 시도 (U5·C6) |

`sigma_m` 0.05는 판매처 표기 「±10 cm」를 95% 범위(약 2σ)로 해석한 값이고, `fail_rate`는 근거 없는 가정이다. 실측값으로 바꾸면 `config_version`을 올린다.

이 모델에 없는 것: 거리에 따라 커지는 잡음, 시간에 따라 이어지는 잡음(실측에서 보이면 추가). 벽·몸 가림은 아래 NLOS 모델이 이 모델 위에 얹는다.

## NLOS 거리 과대 측정 모델

벽이나 사람 몸이 앵커와 대상 사이를 가리면 전파가 돌아오거나 느려져 거리가 **길게만** 나오고, 신호가 약해져 실패가 늘어난다.

```
장애물마다 fail_rate 확률로 실패(None)
→ 초과 거리 = Σ 장애물별 지수분포(평균 excess_mean_m)
→ measure_los(정답 거리 + 초과 거리)   ← LOS 잡음·편향·cm 반올림·LOS 실패율도 그대로 적용
```

장애물이 없으면 `measure_los()`와 결과가 같다. 장애물이 여럿이면 초과 거리는 더하고 실패 확률은 각각 따로 적용한다.

```python
from uwb_sim import load_nlos_noise, measure, walls_between

nlos = load_nlos_noise("noise/nlos-default.json")
walls = walls_between(layout.space, (a.x, a.y), (p.x, p.y))  # 이 직선이 지나는 벽
obstacles = [w.kind for w in walls]                           # 몸에 가렸으면 "body"를 더한다
measured = measure(d, noise.boards[a.board], obstacles, nlos, rng)
```

- 벽: `walls_between()`이 레이아웃의 벽 선분과 앵커–대상 직선의 교차로 판정한다. 벽 끝점(문 틈 가장자리)에 닿거나 벽과 겹쳐 평행하게 지나는 경우는 통과로 본다. 벽은 바닥부터 천장까지 막는다고 보고 높이는 따지지 않는다.
- 몸(`body`): 진행 방향이 있어야 판정할 수 있어 이 모델은 「가렸다」는 입력만 받는다. 판정은 이동 경로(S15P31C101-116)에서 정한다.
- 어떤 장애물에 가렸는지는 호출하는 쪽이 이미 알고 있으므로(`obstacles`), 파일 출력(S15P31C101-117)에서 정답 NLOS 라벨로 남긴다. 보드가 보고하는 `nlos` 필드는 뜻을 아직 모르므로(계획서 C5) 흉내 내지 않는다.

파라미터 파일(`noise/nlos-default.json`)은 장애물 종류마다 값을 둔다. 키는 레이아웃 벽의 `kind`와 `body`다. 검증 규칙: `excess_mean_m` ≥ 0, 0 ≤ `fail_rate` < 1, `unit`은 m. `check_wall_kinds(layout, nlos)`는 레이아웃에 나오는 벽 종류가 파일에 모두 있는지 확인한다.

| 장애물 | `excess_mean_m` | `fail_rate` | 실측 후 바꾸는 법 |
|---|---|---|---|
| `drywall` | 0.3 | 0.05 | 벽 너머 1·3·5 m에서 (측정 평균 − 줄자 거리 − LOS 편향), 실패 비율. 계획서 10.1에 없는 조건이라 추가 필요 |
| `body` | 0.5 | 0.10 | 계획서 10.1 「몸 가림·방향 영향」 조건에서 같은 방식 |

모두 근거 없는 가정값이다. 실측값으로 바꾸면 `config_version`을 올린다.

한계: 초과 거리를 측정마다 새로 뽑는다. 실제로는 같은 자리에 서 있으면 반사 경로가 같아 비슷한 크기로 계속 밀리므로, 중앙값 필터 같은 처리가 실제보다 좋아 보일 수 있다. 실측에서 확인되면 위치별로 이어지는 초과 거리로 바꾼다.

sim-layout-01에서 어느 지점·앵커 쌍이 벽에 가리는지는 [docs/sim-layout-01-los.md](docs/sim-layout-01-los.md)에 도면과 함께 정리했다. 입원실 지점 12쌍 중 11쌍이 가리고, 복도·출입문 지점은 모두 가리지 않는다.

## 환자 이동 경로(simwalk)

경유점·속도·대기 시간으로 경로를 정의하면, 대상의 측정 주기(`interval_ms`, 200 ms)마다 정답 위치를 만든다. 경유점 사이는 일정 속도의 직선으로 걷고, 무작위 요소는 없다(같은 파일이면 항상 같은 결과). 오차는 위의 LOS·NLOS 모델이 입힌다.

```json
{
  "path_id": "room-to-exit",
  "layout": "sim-layout-01",
  "target_id": "patient-tag-01",
  "speed_mps": 0.6,
  "waypoints": [
    {"point": "P02", "dwell_s": 10},
    {"point": "P04"},
    {"x": 8.0, "y": 1.2},
    {"point": "P10", "dwell_s": 5}
  ]
}
```

| 필드 | 설명 |
|---|---|
| `layout` | 레이아웃의 `config_version`. 다르면 오류 |
| `target_id` | 레이아웃의 대상. 측정 주기를 여기서 가져온다 |
| `speed_mps` | 기본 보행 속도. 경유점에 `speed_mps`를 적으면 그 경유점까지 오는 구간만 바꾼다 |
| `waypoints[].point` 또는 `x`·`y` | 측정 지점 ID(좌표가 레이아웃과 자동으로 맞음) 또는 좌표. 둘 중 하나만 |
| `waypoints[].dwell_s` | 도착한 뒤 머무는 시간(기본 0) |

검증 규칙: `layout`·`target_id` 일치, 경유점 2개 이상, 경유점이 어느 구역 안, 속도 > 0, 대기 ≥ 0, **구간이 벽을 지나지 않음**(`walls_between()`, 문 틈으로 지나야 함).

```python
from uwb_sim import load_path, obstacles_at, poses

walk = load_path("paths/room-to-exit.json", layout)
for pose in poses(layout, walk):                       # t_ms, x, y, heading_deg, zone_id, moving
    for a in layout.anchors:
        obstacles = obstacles_at(layout, pose, a)       # 벽 종류 + 몸에 가렸으면 "body"
        d = true_distance(a, pose.x, pose.y, layout.target(walk.target_id).z)
        measured = measure(d, noise.boards[a.board], obstacles, nlos, rng)
```

- 방향 `heading_deg`: 동쪽 0°, 북쪽 90°. 대기 중에는 직전 이동 방향을 유지하고, 첫 대기 동안은 첫 이동 구간의 방향이다.
- 몸 가림: 태그를 몸 앞쪽에 찬다고 보고, 진행 방향에서 `front_half_angle_deg`(기본 90°)보다 더 벗어난 앵커, 즉 등 뒤의 앵커는 몸에 가린 것으로 본다. 정확히 90°는 가리지 않는다.
- 앵커마다 다른 순간에 재는 것은 아래 「측정 시각·유실·단절」에서 `pose_at()`으로 다룬다.

| 예시 경로 | 내용 | 길이 |
|---|---|---|
| `paths/room-to-exit.json` | 침대(P02) 10초 대기 → 문(P04) → 복도 → 출입문(P10) 5초 대기. 이탈 판정, 입원실 NLOS → 복도 LOS 전환 시험 | 34.7초, 174개 |
| `paths/point-tour.json` | P01~P10을 차례로 들러 각 10초 대기. 지점별 정지 정확도(U12와 같은 10지점) 시험 | 133.4초, 668개 |

| 가정값 | 값 | 확정 방법 |
|---|---|---|
| 보행 속도 | 0.6 m/s | 요양병원 입원 노인을 일반 성인(약 1.2 m/s)보다 느리게 잡음. 관찰·문헌으로 조정 |
| 태그 착용 위치 | 몸 앞쪽 | 착용 방식 결정 후. 손목이면 가림 양상이 달라짐 |
| 몸 가림 기준 각도 | 90° | 계획서 10.1 「몸 가림·방향 영향」 실측으로 조정 |

이 모델에 없는 것: 걸음 흔들림, 곡선 경로, 누운 자세(침대에서도 서 있는 것처럼 계산). 경로로 측정값을 만들고 파일로 남기는 것은 아래 「CSV 출력과 시각화」에서 한다.

## CSV 출력과 시각화

`python -m uwb_sim.simulate`는 앵커마다 자기 측정 일정에 따라, 그 순간의 정답 위치(`pose_at()`)에서 장애물을 판정하고(`obstacles_at()`) 측정값을 만들어(`measure()`) 출력 폴더에 네 파일을 쓴다.

| 옵션 | 기본값 | 설명 |
|---|---|---|
| `--path` | (필수) | 경로 파일 |
| `--out` | (필수) | 출력 폴더 |
| `--seed` | 1 | 난수 seed. 같으면 네 파일이 바이트 단위까지 같다 |
| `--layout`, `--los`, `--nlos` | `layouts/sim-layout-01.json`, `noise/los-default.json`, `noise/nlos-default.json` | 설정 파일 |
| `--timing` | `timing/default.json` | 앵커별 측정 시각·시계·지연·유실. `timing/ideal.json`이면 모든 앵커가 같은 순간에 재고 지연·유실이 없다 |
| `--outage` | 없음 | 앵커 단절 구간 `앵커:시작ms-끝ms`(예: `A:10000-20000`). 여러 번 줄 수 있다 |
| `--front-half-angle` | 90 | 몸 가림 기준 각도 |

| 파일 | 내용 |
|---|---|
| `ranges.csv` | 앵커가 서버로 보낸 측정값, **서버 도착(`received_at_ms`) 순서**. 유실·단절된 측정은 없다. 위치 계산 코드는 이 파일만 읽는다 |
| `truth.csv` | 모든 측정 시도의 정답, 측정 순서. 유실 행이 있으므로 `ranges.csv`와 행 순서가 같지 않다. 채점할 때만 `anchor_id` + `sequence`로 붙인다 |
| `meta.json` | 설정 버전(레이아웃·LOS·NLOS·타이밍), seed, 단절 구간, 앵커별 시도·전달·유실·단절 수, 실패율·가림 비율·평균 오차. 생성 시각은 넣지 않는다 |
| `plot.svg` | 위: 도면과 정답 이동 경로. 아래: 앵커마다 정답 거리(선)와 측정값(점, 가림은 주황, 실패는 ×), 유실(아래 눈금), 단절 구간(회색) |

`ranges.csv` 컬럼은 계획서 6.1 「측정 입력」 제안 계약의 필드 이름을 따른다.

| 컬럼 | 예 | 설명 |
|---|---|---|
| `schema_version` | 1 | |
| `producer_id` | anchor-A | |
| `boot_id` | sim-room-to-exit-seed1-A | 앵커마다 다름. 중복 판별 키는 생산자·부팅·세션·순번(계획서 6.1) |
| `session_id` | 000A0001 | 레이아웃의 앵커 세션 |
| `sequence` | 0, 1, 2… | 앵커별 순번. 명시적 실패·유실·단절도 번호를 쓰므로, 유실·단절은 **순번 구멍**으로 보인다(보드의 `seqCtr`처럼) |
| `target_id`, `target_kind` | patient-tag-01, patient_tag | |
| `anchor_id` | A | |
| `measured_monotonic_ms` | 88123 | **앵커 자기 시계.** 켜진 뒤 흐른 시간이라 앵커끼리 비교할 수 없다(계획서 7.2) |
| `received_at_ms` | 44 | 서버 시계(시뮬레이션 시작 = 0)로 본 도착 시각. 측정 시각 + 전달 지연 |
| `distance_m` | 3.32 | 명시적 실패면 빈칸 |
| `status` | ok / fail | 명시적 실패 행도 남긴다(계획서 4.6) |
| `raw_distance_cm` | 332 | 보드 원시값 흉내. 실패는 65535(0xFFFF, 계획서 4.4) |
| `config_version` | sim-layout-01 | |

`truth.csv` 컬럼: `anchor_id`, `sequence`, `t_ms`(공통 시각으로 본 실제 측정 순간), `x_m`, `y_m`, `zone_id`, `heading_deg`, `moving`(0/1), `true_distance_m`, `obstacles`(예: `drywall;body`, 없으면 빈칸), `delivery`(`delivered` / `dropped` / `outage`).

가시선 도면(`docs/sim-layout-01-los.svg`)도 코드로 다시 그릴 수 있다.

```
python -m uwb_sim.plot layouts/sim-layout-01.json docs/sim-layout-01-los.svg
```

## 측정 시각·유실·단절

실제 앵커는 세션이 따로 돌아 재는 순간이 어긋나고, 보드마다 켜진 시각과 시계 속도가 다르며, 서버 도착도 늦고 들쭉날쭉하다. 실패 콜백 없이 사라지는 측정과, 앵커가 한동안 끊기는 경우도 있다. 위치 계산 쪽의 시각 정렬(계획서 7.2), 순번으로 유실 감지(4.3), 측정 중단 감지(12절)를 시험하기 위한 모델이다.

파라미터 파일(`timing/*.json`)은 앵커마다 값을 둔다.

| 파라미터 | 뜻 | 기본값(`timing/default.json`, 가정) |
|---|---|---|
| `phase_ms` | 측정 주기(200 ms) 안에서 그 앵커가 재는 시점. 앵커마다 다른 순간의 위치를 잰다 | A 0, B 67, C 133 |
| `boot_offset_ms` | 경로 시작 때 앵커가 켜진 뒤 흐른 시간 | A 88123, B 152040, C 5310 |
| `drift_ppm` | 앵커 시계 속도 오차. `measured_monotonic_ms` = `boot_offset_ms` + t × (1 + ppm × 10⁻⁶) | A +20, B −15, C +35 |
| `latency_mean_ms`, `latency_jitter_ms` | 서버 도착까지 지연(가우시안, 0 미만은 0). 도착 순서가 바뀔 수 있다 | A·B(Wi-Fi) 30 ± 20, C(USB 브리지) 15 ± 5 |
| `drop_rate` | 콜백 없이 사라지는 측정 비율 | 0.005 |

- 유실(`dropped`)·단절(`outage`)된 측정은 `ranges.csv`에 없고 `truth.csv`에만 `delivery`로 남는다. 순번은 계속 증가한다.
- 단절은 전원은 그대로이고 서버 전달·세션이 끊긴 경우다. 재부팅(`boot_id`가 바뀌고 순번이 0부터 다시 시작)은 아직 없다.
- 오차와 타이밍은 난수를 따로 쓴다. 측정 순서가 같으면 유실률·지연을 바꿔도 각 측정의 거리 오차는 같다.
- `timing/ideal.json`(모두 0)이면 S15P31C101-117과 같은 측정값이 나온다(`tests/test_timing.py`에서 확인).
- 검증 규칙: 레이아웃의 모든 앵커가 있고 모르는 앵커가 없음, 0 ≤ `phase_ms` < 측정 주기, `boot_offset_ms` ≥ 0, 지연 ≥ 0, 0 ≤ `drop_rate` < 1, 단절은 있는 앵커이고 0 ≤ 시작 < 끝.

모두 근거 없는 가정값이다. 실제 값은 U5·C6(앵커 3개 동시 측거, 갱신 주기·드롭률)과 U6(서버 전달) 실측으로 바꾼다.

## 예시 출력

`data/sim/`에 있다(seed 1, `timing/default.json`).

| 폴더 | 길이 | 시도 / 전달 | 유실 (A / B / C) | 명시적 실패율 (A / B / C) | 가림 비율 (A / B / C) |
|---|---|---|---|---|---|
| `room-to-exit-seed1` | 34.7초 | 521 / 517 | 2 / 1 / 1 | 9.9% / 1.7% / 7.0% | 100% / 43.1% / 80.3% |
| `room-to-exit-seed1-outage-A` | 34.7초, A 10~20초 단절 | 521 / 467 | 2 / 1 / 1 (A 단절 50) | 12.3% / 1.7% / 7.0% | 100% / 43.1% / 80.3% |
| `point-tour-seed1` | 133.4초 | 2002 / 1990 | 4 / 5 / 3 | 11.5% / 3.8% / 11.1% | 98.4% / 49.6% / 78.9% |

앵커 A는 거의 항상 가린다. 입원실에서는 벽, 복도에서 출입문 쪽으로 걸을 때는 등 뒤에 있어 몸에 가리기 때문이다. 수치는 모두 가정값 위의 결과다.

## 확인된 점

sim-layout-01(가정 배치) 기준이다. 아래는 오차 파라미터와 무관한 기하학적 결과라, 공간 치수·앵커 위치가 실제와 비슷하면 그대로 유효하다.

- **입원실은 앵커 배치에 불리하다.** 앵커 3개가 모두 복도에 있어, 입원실 지점 4개 × 앵커 3개 = 12쌍 중 11쌍이 벽에 가린다(문 틈으로 보이는 P04–C만 예외). 입원실 안 위치는 거의 전부 실제보다 길게 나온 거리로 계산되므로 낙상 위치처럼 입원실 안 정확도가 필요한 기능에 불리하다. 상세는 [docs/sim-layout-01-los.md](docs/sim-layout-01-los.md).
- **복도는 벽 대신 몸이 가린다.** 복도·출입문 지점은 벽 기준으로 모두 가리지 않지만, 출입문 쪽으로 걸으면 등 뒤가 되는 앵커 A(그리고 지나친 뒤의 C)가 환자 몸에 가린다. 예시 출력에서 앵커 A의 가림 비율이 98~100%인 이유다.
- **착용 높이 보정이 필요하다.** 같은 자리에서 착용 높이만 달라도(태그 1.0 m, 폰 1.2 m) 앵커 근처에서 정답 거리가 최대 13 cm 다르다(P10–B 0.673 m 대 0.541 m). 목표 정확도(태그 30 cm)에 비해 작지 않으므로 계획서 7.1의 높이 보정을 빼면 안 된다.

## 주의

- **수치는 성능이 아니다.** 실패율·평균 오차, 이 데이터로 계산한 위치 오차는 모두 가정 파라미터(`noise/`, `timing/`, `layouts/`)에서 나온 값이다. 파라미터를 바꾸면 결과가 그대로 따라 바뀌므로, 「목표 정확도를 달성했다」의 근거로 쓰지 않는다(계획서 10.1).
- **시뮬레이션에 맞춰 튜닝하지 않는다.** 필터·가중치·정렬 창을 이 시뮬레이터에서 가장 좋게 나오도록 조정하면, 실제가 아니라 가정한 오차 모델(지수분포 NLOS, 가우시안 잡음 등)에 맞춘 것이 된다. 시뮬레이션은 코드가 맞게 동작하는지 확인하는 데 쓰고, 튜닝은 실측 데이터로 한다.
- **모델이 단순하다.** 같은 자리에서 이어지는 NLOS 오차, 3D 벽·가구·문틀, 누운 자세, 손목 착용, 재부팅, 폰 쪽 전달 경로는 없다. 각 모델 절의 「이 모델에 없는 것」을 참고한다.
- **위치 계산 코드는 `ranges.csv`만 읽는다.** `truth.csv`는 채점할 때만 붙인다.

## 다음 단계

1. **활용**: 서버 ingest와 위치 계산(U8) 개발에 `data/sim/`을 쓴다. 필요하면 `ranges.csv`를 서버 API로 다시 보내는 replay 도구를 추가한다(ingest API 형식이 정해진 뒤).
2. **실측 보정**: 하드웨어 측정 결과로 가정값을 바꾸고 각 파일의 `config_version`을 올린다.

   | 측정 (개발 계획서) | 바꿀 파일 |
   |---|---|
   | U2 1:1 거리(1·3·5·10 m), U3 필드 의미 | `noise/los-default.json` (`bias_m`, `sigma_m`, `fail_rate`) |
   | 10.1 몸 가림·방향 영향, 벽 너머 조건(10.1에 추가 필요) | `noise/nlos-default.json` |
   | U5·C6 앵커 3개 동시 측거, 갱신 주기·드롭률 / U6 서버 전달 | `timing/default.json` |
   | 모사 병동 실측, 앵커 설치 위치·높이, 착용 방식 | `layouts/`, `paths/` |

3. **시뮬레이터 검증**: 실제 태그를 차고 `paths/room-to-exit.json`과 같은 경로를 걸어, 앵커별 실측 오차 분포(평균·표준편차·실패율·가림 구간의 초과 거리)를 보정한 시뮬레이션과 비교한다. 분포가 비슷하면 그때부터 배치 비교처럼 상대적인 판단에 시뮬레이션을 쓸 수 있다. 크게 다르면 모델(특히 NLOS의 시간 상관)을 고친다.
4. **배치 비교**: 앵커 하나를 입원실 안으로 옮긴 레이아웃을 따로 만들어, `python -m uwb_sim.plot`으로 가시선을 다시 그리고 같은 경로로 시뮬레이션해 현재 배치와 비교한다.
