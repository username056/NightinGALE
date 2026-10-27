# processed

- `preprocess` 패키지가 HAR-UP, UMAFall 원본을 학습용 형식으로 바꾼 결과
- 원본처럼 **커밋하지 않음**. 각자 다시 생성
- 전처리 이유·방법·결과: [preprocess/README.md](../../preprocess/README.md)

```bash
cd ai/Fall
uv run python -m preprocess          # 약 10초
```

- 원본 위치: `data/CompleteDataSet/CompleteDataSet.csv`, `data/UMAFall_Dataset_corrected_version/*.csv`
- 경로가 다르면 `--harup`, `--umafall`, `--out` 으로 지정

## 출력 파일

| 파일 | 내용 |
|---|---|
| `recordings.csv` | 기록 × 센서 위치 한 줄씩. 제외한 기록도 사유와 함께 포함 |
| `signals.parquet` | 제외하지 않은 기록의 20Hz 가속도 |
| `windows_chest.npz` | HAR-UP 목 + UMAFall 가슴의 2초 창. **주 입력** |
| `windows_waist.npz` | HAR-UP 벨트 + UMAFall 허리의 2초 창. 보조 실험용 |

## recordings.csv

| 열 | 내용 |
|---|---|
| `rec_id` | 기록 ID. 예: `harup_s01_a01_t1_neck`, `uma_s02_forwardFall_1_2016-06-13_20-43-52_chest` |
| `dataset`, `subject` | `harup` / `umafall`, `harup_01` / `uma_01`. 두 데이터의 피험자는 다른 사람 |
| `position` | `neck`, `belt` (HAR-UP), `chest`, `waist` (UMAFall) |
| `activity`, `kind`, `trial` | 원본 활동 번호·이름, `FALL` / `ADL`, 시도 번호 |
| `impact_s`, `impact_g` | 낙상 기록의 충격 시각(기록 시작 기준 초), 그때의 가속도 크기 |
| `impact_method` | `max_in_fall_tag`(HAR-UP), `max`, `max_near_other_sensors`(UMAFall) |
| `fall_start_s`, `fall_end_s` | HAR-UP 낙상 Tag 구간 |
| `excluded` | 비어 있으면 사용. 사유: `no_data`, `impact_inside_glitch`, `too_short_after_trim`, `weak_impact` |
| `notes` | `startup_quarter_scale_trimmed`, `tag20_after_fall`, `no_positive_window` |
| `glitch_trim_s` | UMAFall 앞부분에서 잘라 낸 길이(초) |
| `raw_samples`, `held_dropped` | 원본 샘플 수, HAR-UP 반복값으로 버린 샘플 수 |
| `samples_20hz`, `duration_s`, `invalid_frac` | 리샘플링 후 샘플 수, 길이, 끊김으로 무효인 비율 |
| `windows`, `windows_pos`, `windows_ignore` | 이 기록에서 나온 창 수 |
| `age`, `gender` | UMAFall 헤더의 피험자 정보 |

## signals.parquet

| 열 | 내용 |
|---|---|
| `rec_id` | `recordings.csv` 와 연결 |
| `t` | 기록 시작 기준 초, 0.05 간격 |
| `ax`, `ay`, `az` | g, 축별 ±8 로 자름 |
| `valid` | 끊김 구간이면 False |

## windows_{group}.npz

```python
d = np.load("windows_chest.npz")
X = d["X"]          # [N, 40, 3] float32, 원시 3축 (g). 3채널·특징은 학습 코드에서 생성
y = d["y"]          # [N] int8: 1 양성, 0 음성, -1 무시
train = y >= 0      # 학습에서는 무시 창 제외
```

| 키 | 내용 |
|---|---|
| `X`, `y` | 창과 라벨 |
| `t_end` | 창 마지막 샘플의 시각(기록 기준 초) |
| `rec_id`, `subject`, `dataset`, `kind` | 창마다 붙은 기록 정보. 분할은 `subject` 기준 |
| `fs`, `win_s`, `hop_s`, `pre_s`, `ignore_before_s`, `ignore_after_s` | 생성 시 설정값 |

- 원시 3축 저장 이유: 3축 무작위 회전 증강에 회전 전 값이 필요
- 무시 창도 저장하는 이유: 사건 단위 평가에 기록의 모든 창 점수가 시간순으로 필요
