# uwb_sim

하드웨어 없이 UWB 거리 데이터를 만들어 위치 계산(개발 계획서 U8)을 검증하기 위한 시뮬레이터. 지금은 공간·앵커·대상·측정 지점 모델과 참값 거리 계산(S15P31C101-112), 장애물 없는 환경의 거리 오차 모델(S15P31C101-113)까지 있다.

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

이 모델에 없는 것: 거리에 따라 커지는 잡음, 시간에 따라 이어지는 잡음(실측에서 보이면 추가), 벽·몸 가림 오차(S15P31C101-115, 정답 거리에 초과 거리를 더한 값을 `measure_los()`에 넣는 방식으로 이어 붙인다), 파일 출력(S15P31C101-117).
