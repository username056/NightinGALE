# UMAFall

- 스페인 Universidad de Málaga 가 2016~2017년에 수집한 낙상·일상 행동 데이터셋
- 스마트폰 1대와 SensorTag 4개를 몸 여러 곳에 달고 기록
- 이 폴더: figshare 수정본(`UMAFall_Dataset_corrected_version.zip`)을 푼 것
- 우리 프로젝트 용도: **사전학습용 공개 데이터**. 학습한 모델을 [Our_DataSet](../Our_DataSet/README.md)의 환자복 착용 데이터로 파인튜닝

| 항목 | 내용 |
|---|---|
| 출처 | https://figshare.com/articles/dataset/UMA_ADL_FALL_Dataset_zip/4214283 (file 43076140) |
| 버전 | figshare v8 (2025-12-01), doi:10.6084/m9.figshare.4214283.v8 |
| 이용 조건 | **CC BY 4.0**. 사용 시 아래 논문과 사이트 인용 필수 |
| 파일 | CSV 746개, 약 276MB. 기록 하나 = 파일 하나 |

- figshare 에 수정 전 원본(`UMAFall_Dataset.zip`)도 있음. 수정 내용은 페이지 설명에 없음

## 1. 데이터 소개

### 피험자

- 19명(14~68세)
- 피험자 1·3(67·68세), 9·12(55·51세)는 **일상 행동만** 수행, 낙상 없음

| 피험자 | 나이 | 성별 | 파일 (일상 / 낙상) | CHEST 데이터가 있는 파일 | WAIST 데이터가 있는 파일 |
|---|---|---|---|---|---|
| 1 | 67 | F | 19 / 0 | 19 / 0 | 19 / 0 |
| 2 | 22 | F | 30 / 19 | 30 / 19 | 30 / 19 |
| 3 | 68 | M | 18 / 0 | 18 / 0 | 18 / 0 |
| 4 | 27 | M | 30 / 12 | 30 / 12 | 30 / 12 |
| 5 | 24 | M | 31 / 18 | 31 / 18 | 31 / 18 |
| 6 | 25 | M | 33 / 17 | 33 / 17 | 33 / 17 |
| 7 | 28 | M | 27 / 6 | 26 / 6 | 27 / 6 |
| 8 | 22 | F | 4 / 6 | 4 / 6 | 4 / 6 |
| 9 | 55 | M | 34 / 0 | 34 / 0 | 12 / 0 |
| 10 | 19 | M | 19 / 0 | 19 / 0 | 3 / 0 |
| 11 | 26 | M | 18 / 18 | 18 / 18 | 18 / 18 |
| 12 | 51 | F | 33 / 0 | 33 / 0 | 12 / 0 |
| 13 | 14 | F | 20 / 0 | 20 / 0 | 0 / 0 |
| 14 | 22 | F | 23 / 9 | 23 / 9 | 23 / 9 |
| 15 | 26 | M | 21 / 12 | 21 / 12 | 21 / 12 |
| 16 | 21 | M | 5 / 6 | 5 / 6 | 5 / 6 |
| 17 | 27 | F | 10 / 11 | 10 / 11 | 10 / 10 |
| 18 | 24 | M | 133 / 56 | 133 / 56 | 120 / 56 |
| 19 | 24 | F | 30 / 18 | 30 / 18 | 12 / 0 |
| 합계 | | | 538 / 208 | **537 / 208** | 428 / 189 |

### 활동

- 파일명의 활동 이름. 괄호 안은 CHEST 데이터가 있는 파일 수

| 구분 | 활동 |
|---|---|
| 낙상 | `backwardFall`(73), `forwardFall`(71), `lateralFall`(64) |
| 일상 | `Sitting_GettingUpOnAChair`(64), `Walking`(63), `Bending`(59), `LyingDown_OnABed`(57), `Hopping`(53), `MakingACall`(46), `HandsUp`(43), `OpeningDoor`(43), `Aplausing`(41), `Jogging`(28), `GoDownstairs`(20), `GoUpstairs`(20) |

- 같은 피험자·활동·시도 번호가 겹치는 파일 65쌍. 기록 시각이 달라 서로 다른 기록으로 취급

### 센서와 샘플링

| Position | 기기 | 비고 |
|---|---|---|
| RIGHTPOCKET | 스마트폰(LG H815 또는 Samsung SM-G900F) | 약 200Hz |
| **CHEST** | **SensorTag (MPU-9250, ±16g)** | 약 20Hz (샘플 간격 중앙값 49ms). 745개 파일에 있음 ← 주 입력 |
| WAIST | SensorTag | 약 20Hz. **129개 파일은 헤더에만 있고 데이터 0행** ← 보조 |
| WRIST, ANKLE | SensorTag | ANKLE 은 101개 파일에 없음 |

- 기록 길이 대부분 약 15초. 센서는 몸에 직접 고정
- 가속도 단위 g. 가슴 센서 정지 시 크기 중앙값 1.01g
- 가슴 가속도 크기 최댓값: 낙상 중앙값 3.0g(최대 13.8g), 일상 중앙값 1.5g. 8g 초과 파일 낙상 13개, 일상 7개
- **가슴 센서 앞부분 1/4 크기 구간**
  - 가슴 기록 125개가 가만히 있어도 0.25g 로 찍히다가 어느 순간 정상(1g)으로 바뀜
  - 항상 기록 맨 앞, 길이 0.1~9.8초. 허리 센서에서는 미발견
  - 예전에 "가슴 최댓값이 1g 근처인 낙상"으로 보였던 기록의 원인
  - 전처리에서 잘라 냄, 충격이 이 구간 안인 낙상 6건은 제외

### 파일 구조

- 파일명: `UMAFall_Subject_{번호}_{ADL|Fall}_{활동}_{시도}_{날짜}_{시각}.csv`
- `%` 로 시작하는 헤더 줄: 피험자 정보(나이, 키, 체중, 성별), 활동, 센서 목록
- 센서 목록 형식: `MAC; Sensor_ID; Position; 기기`
- **Sensor_ID 와 부위의 대응은 파일마다 헤더에서 읽어야 함**

```
%C4:BE:84:70:64:8A; 1; CHEST; SensorTag
```

- 데이터 줄: 세미콜론으로 구분한 7개 값, 열 이름 줄 없음

| 열 | 내용 |
|---|---|
| TimeStamp | 기록 시작 기준 ms (파일 안 모든 센서 공유) |
| Sample No | 센서별 순번 |
| X, Y, Z | 축 값 (가속도면 g) |
| Sensor Type | 0 가속도, 1 자이로, 2 자기장 |
| Sensor ID | 헤더의 Sensor_ID |

```python
import io, re
import pandas as pd

lines = open(path, encoding="latin-1").readlines()
pos = {}
for l in lines:
    m = re.match(r"%\s*([0-9A-Fa-f:]{17});\s*(\d+);\s*(\w+);", l.strip())
    if m:
        pos[m.group(3)] = int(m.group(2))
body = "".join(l for l in lines if l.strip() and not l.lstrip().startswith("%"))
df = pd.read_csv(io.StringIO(body), sep=";", header=None, usecols=range(7),
                 names=["ts_ms", "n", "x", "y", "z", "type", "sid"])
chest = df[(df.type == 0) & (df.sid == pos["CHEST"])]   # 비어 있으면 그 파일은 건너뜀
```

## 2. 우리 프로젝트에서의 활용

### 사용 센서

- 환자 태그(Stella)는 **환자복 가슴 쪽에 부착**(프로젝트 계획서 7.1)
- 이 데이터에 환자복 착용 센서는 없음 → 위치가 가장 가까운 센서 선택

| 센서 | 용도 | 이유 |
|---|---|---|
| **CHEST** | **주 입력**. 사용 기록 739개(일상 537, 낙상 202), 피험자 19명 | 위치가 환자복 가슴과 같음. 허리보다 기록도 많음 |
| WAIST | 보조. 사전학습 데이터 확장 비교 실험 | 몸통이지만 신호 모양이 가슴과 다름 |
| WRIST, ANKLE | 학습 입력 미사용. 낙상 충격 시각 교차 확인에만 사용 | 팔다리 움직임이 섞임 |
| RIGHTPOCKET | 미사용 | 허벅지 움직임이 섞이고 기기가 다름 |

- **센서를 몸에 직접 고정한 데이터임. 환자복에 부착한 태그는 천에 붙어 천과 함께 흔들리고 충격이 완충됨**
  - 공개 데이터만으로 메울 수 없는 차이 → Our_DataSet 파인튜닝 단계 필수

### 전처리와 라벨링

- 코드와 상세 규칙: [preprocess/README.md](../../preprocess/README.md)
- 요약
  - 헤더에서 부위별 Sensor_ID 를 읽고 `Sensor Type = 0`(가속도) 행만 사용
  - 가슴 앞부분 1/4 크기 구간 잘라 냄
  - 20Hz 균일 격자에 선형 보간(HAR-UP 과 같은 주기) → 축별 ±8g 자르기(Stella 설정안)
  - 데이터 0행이거나 2초보다 짧은 기록은 제외
- **샘플별 낙상 시각 라벨 없음** → 가속도 크기 최대점을 충격 시각으로 사용
  - 같은 파일의 다른 몸 센서 최대점과 1초 안에서 맞는지 교차 확인
  - 어긋나면 다른 센서 최대점들의 중앙값 ±1초 안에서 다시 찾음(가슴 2건)
  - 가슴 기준 충격 시각: 기록 시작 후 중앙값 2.9초

| 창 (과거 2초, 0.2초 간격) | 라벨 |
|---|---|
| 충격이 창 안에 있고, 창 시작보다 0.3초 이상 뒤 | 양성(FALL_LIKE) |
| 충격 1.5초 전 ~ 3초 후에 걸치지만 양성이 아닌 창 | 무시(학습 제외) |
| 그 밖의 창(일상 파일 전체, 낙상 전후) | 음성(ADL) |

### 활용 포인트

- **고령 피험자 4명(51~68세)의 일상 행동** 보유
  - 낙상 데이터는 없으니 학습보다 고령자 오경보 확인용 테스트 세트로 따로 떼어 보는 방안
- `LyingDown_OnABed`, `Sitting_GettingUpOnAChair`: 시연 조건("침대에 앉았다 일어나는 동작에는 뜨지 않음")과 직결된 음성. 오경보 따로 집계
- `Jogging`, `Hopping`: 요양병원 환자에게 없는 동작. 오경보 수치는 이 활동을 뺀 값도 함께 기록
  - `Hopping` 은 체공 시간 때문에 크기 중앙값이 낮음. 오류 아님
- **피험자 18이 가슴 기록의 약 25%(187/739) 차지**
  - 피험자 단위 분할(GroupKFold), 피험자별 결과도 확인해 한 사람에게 치우치지 않았는지 점검
- 환자복 태그는 천이 접히거나 당겨지면 기울어짐
  - **방향에 영향받지 않는 입력**(가속도 크기, 중력 방향 기준 수직·수평 성분, 기울기 변화) 사용
  - 또는 3축 무작위 회전 증강
- HAR-UP 과 합치면 피험자 36명
  - 한쪽으로 학습하고 다른 쪽으로 테스트하는 데이터셋 교차 평가로 장비·착용 변화 시 성능 하락 정도 가늠

- 초기 확인 결과(HAR-UP 목과 합친 RF): [HAR-UP README](../CompleteDataSet/README.md)의 "초기 확인 결과" 절

### 한계

- 낙상은 젊은 피험자(14~28세)만 수행. 매트 위 연출 낙상
- 충격 시각을 크기 최대점으로 추정하므로 감지 지연 평가는 HAR-UP 보다 거침
- 기록이 15초로 짧아 오경보율을 "시간당 몇 건"으로 환산하면 실제 병동보다 크게 나옴

## 인용

- 데이터를 쓴 결과물에는 아래 논문 중 하나와 figshare 페이지를 함께 인용

> Casilari, E., Santoyo-Ramón, J. A., Cano-García, J. M. "UMAFall: A Multisensor Dataset for the Research on Automatic Fall Detection." Procedia Computer Science 110 (2017): 32-39.

> Santoyo-Ramón, J. A., Casilari, E., Cano-García, J. M. "Analysis of a smartphone-based architecture with multiple mobility sensors for fall detection with supervised learning." Sensors 18.4 (2018): 1155.

> Casilari, E., Santoyo-Ramón, J. A. (2018). UMAFall: Fall Detection Dataset (Universidad de Malaga). figshare. Dataset. https://doi.org/10.6084/m9.figshare.4214283.v8
