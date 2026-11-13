# 2. 보행 속도 저하

[이상행동 판정](../README.md) · 이전: [1. 위험 구역](../1_위험구역/README.md) · 다음: [3. 이동 경로 이상](../3_이동경로이상/README.md)

코드: `backend/src/main/java/com/ssafy/nightingale/behavior`, 표시는 `pattern`

## 기능

- 환자의 하루 보행 속도를 계산해 그 환자의 직전 14일과 비교한다.
- 달라지면 대시보드 환자 카드에 "보행 속도 0.90 → 0.72 m/s, 3일째"처럼 항목·수치·지속 일수를 보여 준다.
- 수준은 주의(watch), 변화(change), 복귀(recovered) 세 가지다. 경보는 만들지 않는다.
- 환자 화면용 조회: `GET /api/patients/{emrPatientId}/mobility?days=14` (하루 지표와 판정).

## 동작 순서

| 단계 | 하는 일 | 코드 |
|---|---|---|
| 1. 수집 | 위치를 `position_log` 에 쌓는다 | `PositionLogWriter` |
| 2. 하루 집계 | 매일 02:00 에 전날 위치를 이동 구간으로 나눠 하루 지표를 만든다(`daily_mobility`) | `BehaviorDailyJob`, `MobilityAggregator` |
| 3. 기준선 비교 | 직전 14일 중 측정이 충분한 날로 평균·표준편차를 내고 규칙을 적용한다(`behavior_finding`) | `BaselineEvaluator` |
| 4. 표시 | 판정을 환자 병동의 실시간 통로로 보낸다(`pattern.detected`) | `pattern` 패키지 |

하루 집계(2단계)의 계산

- 위치가 10초 넘게 비면 끊고, 1초 간격으로 다시 맞춘 뒤 5초 중앙값으로 다듬는다.
- 5초 이상 반경 0.5 m 안에 있으면 정지, 나머지가 이동이다. 2초 미만이거나 1 m 미만인 이동은 흔들림으로 보고 정지에 넣는다.
- 보행 속도 = 길이 4 m 이상, 직진도(순변위/길이) 0.9 이상, 유효 위치 비율 0.8 이상인 이동 구간 속도의 **중앙값**. 그런 구간이 10개 미만이면 그날 속도는 없다.
- 위치가 있는 시간이 240분 미만인 날은 `insufficient` 로 표시하고 기준선과 판정에서 뺀다.

판정 규칙(3단계)

| 규칙 | 내용 | 수준 | 기준값의 출처 |
|---|---|---|---|
| R1 급변 | 당일 속도 < 14일 평균 − 2.5 × 표준편차 | 변화 | Skubic·Rantz 2015 |
| R2 누적 | 최근 7일의 첫날 − 당일 ≥ 0.05 m/s | 주의 | Phillips 2017, Perera 2006 |
| | 같은 값 ≥ 0.10 m/s | 변화 | Perera 2006 |
| R3 추세 | 하락 CUSUM(여유 0.5 × 표준편차, 한계 4 × 표준편차) | 변화 | 변화점 분석은 Bowen 2021, 매개변수는 공정관리 표준(Page 1954, Montgomery) |
| R4 절대 | 당일 속도 < 0.8 m/s (국내 0.6 m/s) | 표시만 | World Falls Guidelines 2022 |

- 기준선은 직전 14일 중 `ok` 인 날이다. 7일 미만이면 판정하지 않는다("기준선 학습 중").
- 표준편차에는 하한(0.03 m/s)을 둔다. 걸음이 아주 일정한 환자가 작은 차이로 걸리지 않게 하기 위해서다.
- 변화가 이어지는 동안은 그 시작일부터의 날을 기준선에서 뺀다. 느려진 값이 평소에 섞여 며칠 뒤 "복귀"로 잘못 닫히지 않게 하기 위해서다.
- 기준선 안으로 돌아오면 복귀(recovered)를 한 번 남긴다.

## 기술

| 항목 | 내용 |
|---|---|
| 계산 | 자바 순수 계산(중앙값, 표준편차, 누적합). 라이브러리와 학습 모델을 쓰지 않는다. DB·Spring 없이 단위 테스트한다 |
| 저장 | PostgreSQL `position_log`(30일), `daily_mobility`(하루 지표), `behavior_finding`(판정). Flyway V16 |
| 실행 | Spring 스케줄러(매일 02:00, Asia/Seoul) |
| 전달 | 스프링 이벤트(`PatternJudgedEvent`) → `pattern` 모듈 → WebSocket `pattern.detected`, 병동 스냅샷의 `patterns` |
| 시연 | 개발용 입구로 과거 날짜의 하루 지표를 넣어 14일 이력을 만든다(`/api/internal/dev/behavior`) |

## 있으면 좋은 점 (연구에서 보고된 것)

| 좋은 점 | 연구에서 보고된 내용 | 자료의 성격 |
|---|---|---|
| 진료실 검사로 안 보이는 변화가 먼저 보인다 | 집 안 센서로 잰 보행 속도는 낙상 전 3개월 동안 서서히 줄었다(주당 약 0.1 cm/s). 같은 사람들의 임상 기능 검사는 처음에 차이가 없었다 | Piau 외 2019. 재가 노인, 낙상한 55명과 대조 70명 |
| 낙상 위험이 커진 때를 앞서 안다 | 7일 동안 누적 5.1 cm/s 줄면 3주 안에 낙상할 확률이 86.3 %(변화 없으면 19.5 %) | Phillips 외 2017. 독립 거주 노인 23명 |
| 센서 알림을 간호사가 확인하는 체계가 있으면 더 오래 지낸다 | 센서가 있는 입주자는 평균 4.3년, 없는 입주자는 2.6년 머물렀다 | Rantz 외 2015. 고령자 주택 한 곳, 무작위 배정이 아니다. 연구진도 센서만의 효과가 아니라 간호사의 관리와 합친 효과로 본다 |

- 세 연구 모두 "변화를 알려 주면 간호사가 먼저 확인할 수 있다"는 쪽의 근거다.
- 요양병원에서 보행 속도를 상시로 재면 낙상이 줄어든다는 직접 근거는 찾지 못했다.

## 필요한 근거

수치는 [보행속도_활동반경_자료조사.md](보행속도_활동반경_자료조사.md)에 정리한 값이다.

| 근거 | 내용 | 자료의 성격 |
|---|---|---|
| Studenski 외 2011 (JAMA) | 보행 속도가 0.1 m/s 빠를수록 사망 위험이 낮았다(위험비 0.88) | 지역사회 65세 이상 34,485명, 코호트 9개 통합. 요양병원 환자가 아니다 |
| World Falls Guidelines 2022 | 보행 속도 0.8 m/s 이하를 낙상 고위험 기준으로 쓴다 | 국제 지침 |
| Phillips 외 2017 | 7일 동안 보행 속도가 누적 5.1 cm/s 줄면 3주 안에 낙상할 확률이 86.3 %(변화 없으면 19.5 %) | 독립 거주 노인 23명, 낙상 69건. 표본이 작다 |
| Perera 외 2006 | 보행 속도의 작은 변화 0.05 m/s, 큰 변화 0.10 m/s | 임상적으로 의미 있는 변화량 연구 |
| Skubic·Rantz 2015 | 직전 2주의 평균·표준편차에서 2.5~4 표준편차 벗어나면 알림. 간호사가 알림을 평가 | 노인 21명, 9개월. 재가 센서 |

- 그래서 판정 기준값(14일, 2.5 표준편차, 0.05·0.10 m/s, 0.8 m/s)은 모두 선행 연구의 값이다. 우리가 정한 값이 아니다.
- 구간을 자르는 값(정지 반경 0.5 m, 직진도 0.9 등)은 문헌에 없는 측정 처리 설정이다. 직선 최소 길이 4 m 만 임상 4 m 보행 검사(SPPB)에 맞췄다.

## 한계

- 선행 연구는 대부분 지역사회·독립 거주 노인이다. 요양병원 입원 환자만의 기준값은 찾지 못했다.
- 요양시설에서는 보행 속도가 사건 전 변화를 거의 잡지 못했다는 보고가 있다(Bowen 2021, 학회 초록, 낙상 22건·섬망 10건·폐렴 8건을 거꾸로 짚어 본 결과).
- 2026-11-10 실측에서는 경로가 꺾여 4 m 직선 구간이 0개였고 속도가 계산되지 않았다. 측정 범위(앵커 3개가 덮는 병실)와 동선에 따라 속도가 안 나오는 날이 있다.
- 총 이동 거리·활동 반경은 집계만 하고 판정은 꺼 두었다.

설계 전문: [이상행동_설계_보행속도_활동반경.md](이상행동_설계_보행속도_활동반경.md)

## 참고 문헌

- Studenski 외 2011, Gait Speed and Survival in Older Adults (JAMA)
- Montero-Odasso 외 2022, World Guidelines for Falls Prevention and Management for Older Adults (Age and Ageing)
- [Phillips 외 2017, West J Nurs Res](https://pmc.ncbi.nlm.nih.gov/articles/PMC5272917/)
- [Perera 외 2006, JAGS](https://pubmed.ncbi.nlm.nih.gov/16696738/)
- [Skubic·Guevara·Rantz 2015, IEEE JTEHM](https://pmc.ncbi.nlm.nih.gov/articles/PMC4848095/)
- [Bowen 외 2021, Motor Behavior Changes Are Predictive of Acute Events in Skilled Nursing (학회 초록)](https://eld.bl.uk/catalog/100183555109_0x000001)
- [Piau 외 2019, When Will My Patient Fall? Sensor-Based In-Home Walking Speed Identifies Future Falls in Older Adults (J Gerontol A)](https://pmc.ncbi.nlm.nih.gov/articles/PMC7164533)
- [Rantz 외 2015, Enhanced registered nurse care coordination with sensor technology (Nursing Outlook), 연구 소개](https://www.eurekalert.org/news-releases/693600)
