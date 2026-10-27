# UMAFall

스페인 Universidad de Málaga 가 2016~2017년에 수집한 낙상·일상 행동 데이터셋이다. 스마트폰 1대와 SensorTag 4개를 몸 여러 곳에 달고 기록했다. 이 폴더는 figshare 에 올라온 수정본(`UMAFall_Dataset_corrected_version.zip`)을 푼 것이다.

우리 프로젝트에서는 **사전학습용 공개 데이터**로 쓴다. 이 데이터로 학습한 모델을 [Our_DataSet](../Our_DataSet/README.md) 의 환자복 착용 데이터로 파인튜닝한다.

| 항목 | 내용 |
|---|---|
| 출처 | https://figshare.com/articles/dataset/UMA_ADL_FALL_Dataset_zip/4214283 (file 43076140) |
| 버전 | figshare v8 (2025-12-01), doi:10.6084/m9.figshare.4214283.v8 |
| 이용 조건 | **CC BY 4.0**. 사용 시 아래 논문과 사이트를 인용해야 한다 |
| 파일 | CSV 746개, 약 276MB. 기록 하나가 파일 하나다 |

figshare 에는 수정 전 원본(`UMAFall_Dataset.zip`)도 있다. 무엇을 고쳤는지는 페이지 설명에 없다.

## 1. 데이터 소개

### 피험자

19명(14~68세)이다. 피험자 1·3(67·68세), 9·12(55·51세)는 **일상 행동만** 했고 낙상은 하지 않았다.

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

파일명의 활동 이름이다. 괄호 안은 CHEST 데이터가 있는 파일 수다.

| 구분 | 활동 |
|---|---|
| 낙상 | `backwardFall`(73), `forwardFall`(71), `lateralFall`(64) |
| 일상 | `Sitting_GettingUpOnAChair`(64), `Walking`(63), `Bending`(59), `LyingDown_OnABed`(57), `Hopping`(53), `MakingACall`(46), `HandsUp`(43), `OpeningDoor`(43), `Aplausing`(41), `Jogging`(28), `GoDownstairs`(20), `GoUpstairs`(20) |

### 센서와 샘플링

| Position | 기기 | 비고 |
|---|---|---|
| RIGHTPOCKET | 스마트폰(LG H815 또는 Samsung SM-G900F) | 약 200Hz |
| **CHEST** | **SensorTag (MPU-9250, ±16g)** | 약 20Hz (샘플 간격 중앙값 49ms). 745개 파일에 있음 ← 주 입력 |
| WAIST | SensorTag | 약 20Hz. **129개 파일은 헤더에만 있고 데이터가 0행** ← 보조 |
| WRIST, ANKLE | SensorTag | ANKLE 은 101개 파일에 없다 |

- 기록 길이는 대부분 약 15초다. 센서는 몸에 직접 고정했다.
- 가속도 단위는 g 다. 가슴 센서의 정지 시 크기 중앙값은 1.01g 다.
- 가슴 가속도 크기 최댓값은 낙상에서 중앙값 3.0g(최대 13.8g), 일상에서 중앙값 1.5g 다. 8g 를 넘는 파일이 낙상 13개, 일상 7개다.
- 낙상 기록 중에는 가슴 최댓값이 1g 근처인 것도 있다. 크기 최대점을 충격 시각으로 쓰면 이런 기록은 라벨이 틀릴 수 있으니 따로 검수한다.

### 파일 구조

파일명: `UMAFall_Subject_{번호}_{ADL|Fall}_{활동}_{시도}_{날짜}_{시각}.csv`

`%` 로 시작하는 헤더 줄에 피험자 정보(나이, 키, 체중, 성별), 활동, 센서 목록이 있다. 센서 목록은 `MAC; Sensor_ID; Position; 기기` 형식이다. **Sensor_ID 와 부위의 대응은 파일마다 헤더에서 읽어야 한다.**

```
%C4:BE:84:70:64:8A; 1; CHEST; SensorTag
```

데이터 줄은 세미콜론으로 구분한 7개 값이다. 열 이름 줄은 없다.

| 열 | 내용 |
|---|---|
| TimeStamp | 기록 시작 기준 ms |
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
chest = df[(df.type == 0) & (df.sid == pos["CHEST"])]   # 비어 있으면 그 파일은 건너뛴다
```

## 2. 우리 프로젝트에서의 활용

### 어떤 센서를 쓰나

환자 태그(Stella)는 **환자복 가슴 쪽에 부착**한다(프로젝트 계획서 7.1). 이 데이터에 환자복 착용 센서는 없으므로, 위치가 가장 가까운 센서를 고른다.

| 센서 | 용도 | 이유 |
|---|---|---|
| **CHEST** | **주 입력**. 745개 기록(일상 537, 낙상 208), 피험자 19명 | 위치가 환자복 가슴과 같다. 허리보다 기록도 많다 |
| WAIST | 보조. 사전학습 데이터를 늘릴 때 비교 실험 | 몸통이지만 신호 모양이 가슴과 다르다 |
| 주머니·손목·발목 | 쓰지 않음 | 팔다리·허벅지 움직임이 섞인다 |

**이 데이터의 센서는 몸에 직접 고정돼 있다. 환자복에 부착한 태그는 몸이 아니라 천에 붙어 있어 천과 함께 흔들리고 충격이 완충된다.** 이 차이는 공개 데이터만으로는 메울 수 없어서, Our_DataSet 으로 파인튜닝하는 단계가 꼭 필요하다.

### 전처리

1. 헤더에서 CHEST 의 Sensor_ID 를 찾고 `Sensor Type = 0` 인 행만 고른다. 2초(40샘플)보다 짧으면 그 파일은 버린다(피험자 7 `Aplausing` 1개가 0행이다).
2. ms 를 초로 바꾸고 **20Hz 균일 격자에 선형 보간**한다. HAR-UP 과 같은 주기다.
3. Stella 설정안(±8g)에 맞춰 **±8g 로 자른다**. MPU-9250 은 ±16g 라 8g 를 넘는 피크가 실제로 있다.

### 라벨링

**샘플별 낙상 시각 라벨이 없다.** 낙상 파일에서는 가속도 크기 최대점을 충격 시각으로 본다. 가슴 센서 기준으로 기록 시작 후 중앙값 2.9초(일반적으로 2.5~3.4초)에 있다.

| 창 (과거 2초, 0.2초 간격) | 라벨 |
|---|---|
| 충격이 창 안에 있고, 창 시작보다 0.3초 이상 뒤 | 양성(FALL_LIKE) |
| 충격 1.5초 전 ~ 3초 후에 걸치지만 양성이 아닌 창 | 학습에서 제외(애매) |
| 그 밖의 창(일상 파일 전체, 낙상 전후) | 음성(ADL) |

HAR-UP 도 같은 규칙(크기 최대점 = 충격 시각)으로 맞춘다.

### 활용 포인트

- **고령 피험자 4명(51~68세)의 일상 행동**이 있다. 낙상 데이터는 없으니 학습보다는 고령자 오경보 확인용 테스트 세트로 따로 떼어 보는 것도 방법이다.
- `LyingDown_OnABed`, `Sitting_GettingUpOnAChair` 는 시연 조건("침대에 앉았다 일어나는 동작에는 뜨지 않는다")과 직접 관련된 음성이다. 이 두 활동의 오경보는 따로 집계한다.
- `Jogging`, `Hopping` 은 요양병원 환자에게 없는 동작이다. 오경보 수치는 이 활동을 뺀 값도 함께 본다.
- **피험자 18이 가슴 기록의 25%(189/745)를 차지한다.** 피험자 단위로 나누고(GroupKFold), 결과를 피험자별로도 확인해 한 사람에게 치우치지 않았는지 본다.
- 환자복에 부착한 태그는 천이 접히거나 당겨지면 기울어진다. **방향에 영향받지 않는 입력**(가속도 크기, 중력 방향 기준 수직·수평 성분, 기울기 변화)을 쓰거나 3축 무작위 회전으로 증강한다.
- HAR-UP 과 합쳐 학습하면 피험자가 36명이 된다. 한쪽으로만 학습하고 다른 쪽으로 테스트하는 데이터셋 교차 평가는, 장비와 착용이 바뀔 때 성능이 얼마나 떨어지는지 가늠하는 데 쓴다.

초기 확인 결과(HAR-UP 목과 합친 RF)는 [HAR-UP README](../CompleteDataSet/README.md) 의 "초기 확인 결과" 절에 있다.

### 한계

- 낙상은 젊은 피험자(14~28세)만 했다. 매트 위에서 연출한 낙상이다.
- 충격 시각을 크기 최대점으로 추정하므로 감지 지연 평가는 HAR-UP 보다 거칠다.
- 기록이 15초로 짧아 오경보율을 "시간당 몇 건"으로 환산하면 실제 병동보다 크게 나온다.

## 인용

데이터를 쓴 결과물에는 아래 논문 중 하나와 figshare 페이지를 함께 인용한다.

> Casilari, E., Santoyo-Ramón, J. A., Cano-García, J. M. "UMAFall: A Multisensor Dataset for the Research on Automatic Fall Detection." Procedia Computer Science 110 (2017): 32-39.

> Santoyo-Ramón, J. A., Casilari, E., Cano-García, J. M. "Analysis of a smartphone-based architecture with multiple mobility sensors for fall detection with supervised learning." Sensors 18.4 (2018): 1155.

> Casilari, E., Santoyo-Ramón, J. A. (2018). UMAFall: Fall Detection Dataset (Universidad de Malaga). figshare. Dataset. https://doi.org/10.6084/m9.figshare.4214283.v8
