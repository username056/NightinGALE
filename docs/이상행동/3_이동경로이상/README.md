# 3. 이동 경로 이상(평소와 다른 경로)

[이상행동 판정](../README.md) · 이전: [2. 보행 속도 저하](../2_보행속도저하/README.md)

코드: `backend/src/main/java/com/ssafy/nightingale/route`

## 기능

- 환자 태그의 **이동 한 번**(멈춤 → 이동 → 멈춤)이 끝나면, 그 태그의 직전 14일 이동과 비교해 평소 다니던 길과 다른지 판정한다.
- 다르면 종류와 한 줄 설명을 남긴다. 예: "밤에 평소 가지 않던 비상계단 쪽으로 이동함".
- 결과는 조회 API 로 본다. 경보를 만들지 않는다. 문헌 기준이 있는 판정이 아니라 **AI 추정**이므로 보행 속도 저하(2번)의 판정과 따로 저장하고 따로 표시한다.

판정 상태

| 상태 | 뜻 | GMS 호출 |
|---|---|---|
| learning | 평소 기록이 3일 미만이라 판정하지 않음 | 안 함 |
| routine | 코드의 1차 비교에서 평소 경로와 같음 | 안 함 |
| same | GMS 가 과반으로 "다르지 않다" | 함 |
| different | GMS 가 과반으로 "다르다". AI 추정 | 함 |
| skipped | GMS 가 꺼져 있거나 하루 한도를 넘음 | 안 함 |
| failed | GMS 호출이 모두 실패 | 시도함 |

`different` 의 종류: 새 목적지(new_destination), 돌아감(detour), 왔다 갔다(back_and_forth), 평소와 다른 시간대(unusual_time), 중간에 방향 바뀜(direction_change).

## 동작 순서

| 단계 | 하는 일 | 누가 |
|---|---|---|
| 1. 이동 자르기 | 위치 사이 간격이 5초를 넘으면 끊는다. 3 m 미만, 점 4개 미만, 출발점에서 1.5 m 를 벗어나지 않은 묶음은 버린다 | 코드 |
| 2. 칸으로 바꾸기 | 좌표를 1 m 격자 칸으로 바꾼다. 지금 칸에서 0.2 m 넘게 벗어나야 다음 칸으로 넘어간다 | 코드 |
| 3. 사실 계산 | 평소 목적지, 처음 지나는 칸 수, 되돌아선 횟수, 다시 들어온 칸 수, 같은 출발·도착 이동이 있던 날 수, 평소 길이 | 코드 |
| 4. 1차 비교 | 아래 네 가지를 모두 만족하면 `routine` 으로 끝낸다 | 코드 |
| 5. 지도 그림 | 병동 지도에 평소 이동(회색)과 이번 이동(빨간색)을 그린다 | 코드 |
| 6. 판정 | 사실, 칸 순서, 비슷한 과거 이동 5개, 구역 설명, 간호사 평가, 지도 그림을 주고 "다른가, 어떤 종류인가, 어디서부터인가"를 받는다 | GMS |
| 7. 검증 | 형식이 틀린 응답과 근거가 사실 이름이 아닌 응답은 세지 않는다. 최대 3번 물어 과반으로 정한다 | 코드 |

1차 비교의 네 가지(모두 만족해야 `routine`)

1. 처음 지나는 칸이 없다. 평소 이동이 지나간 칸과 그 주변 8칸을 "지나간 곳"으로 친다.
2. 되돌아선 적이 없다. 1 m 이상 간 뒤 150도 넘게 방향을 바꾸면 되돌아선 것이다.
3. 지나간 칸을 떠났다가 다시 들어온 적이 없다.
4. 같은 시간대(주간, 야간 22~06시)에 출발·도착 지점이 같은(2칸 이내) 이동이 평소에 하루 이상 있다.

판정 시점

- 마지막 위치에서 15초가 지나야 끝난 이동으로 본다. 서버는 10초마다 새로 끝난 이동을 찾는다.
- 끝난 지 24시간 안의 이동만 판정한다. 그보다 오래된 이동은 평소 기록으로만 쓴다.
- "다름"으로 판정된 이동은 평소 기록에서 뺀다. 간호사가 "아님"이나 "원래 그럼"으로 평가하면 다시 넣는다.

조회·평가 API

| API | 내용 |
|---|---|
| `GET /api/patients/{id}/routes?days=1&onlyDifferent=false` | 이동과 판정, 최근 순 |
| `GET /api/patients/{id}/routes/{tripId}/map` | 지도 그림(PNG) |
| `POST /api/patients/{id}/routes/{tripId}/label` | 간호사 평가(correct, wrong, usual)와 메모. 같은 환자의 다음 판정에 참고로 들어간다 |

## 기술

| 기술 | 어떻게 썼나 |
|---|---|
| LLM | SSAFY GMS(OpenAI 호환), 모델 gpt-6-luna, Spring AI. 호출 방식은 음성 차팅과 같다 |
| 계산과 판단의 분리 | 숫자는 전부 코드가 세고, LLM 은 "이 차이가 의미 있는가"만 판단한다 |
| 단계적 호출 | 평소와 같은 이동은 코드가 걸러 LLM 을 부르지 않는다 |
| 검색 | 같은 출발 지점의 비슷한 과거 이동 5개를 골라 준다(도착 구역이 같은 것, 출발 시각이 가까운 것 순) |
| 이미지 입력 | 지도 그림(PNG)을 같이 보낸다. 서버가 자바로 직접 그린다. GMS 가 그림을 거절하면 그 뒤로는 글만 보낸다 |
| 구조화 출력 | 프롬프트에 JSON 형식을 적고 응답을 코드로 파싱·검증한다 |
| 다수결 | 한 이동에 최대 3번 묻고 과반으로 정한다. 두 번이 같으면 세 번째는 묻지 않는다 |
| 가드레일 | 종류는 다섯 가지만, 근거는 코드가 계산한 사실 이름만 인정, 문구에 진단명이 섞이면 버리고 종류 이름으로 대신한다 |
| 환자별 예시 | 간호사 평가와 메모를 같은 환자의 다음 판정 입력에 넣는다 |
| 개인정보 | 환자 이름·ID 를 GMS 에 보내지 않는다. 가는 것은 시각, 구역, 칸, 숫자, 지도 그림이다 |
| 실행 | 전용 스레드(10초 주기). 공용 스케줄러를 쓰지 않아 GMS 응답 대기가 위치 저장·위험 구역 감시를 막지 않는다 |
| 저장 | PostgreSQL `route_trip`(이동), `route_judgment`(판정). Flyway V18 |
| 비용 제한 | 한 바퀴에 3건, 태그 하나에 하루 20건까지 GMS 로 판정 |

## 있으면 좋은 점 (연구에서 보고된 것)

| 좋은 점 | 연구에서 보고된 내용 | 자료의 성격 |
|---|---|---|
| 흔하고 사고로 이어지는 행동을 본다 | 요양원 입소자의 최대 31 %가 한 번 이상 배회한다 | 사례 보고에 붙은 짧은 문헌 고찰. 체계적 고찰이 아니다 |
| | 배회로 길을 잃는 사건은 부상, 사망, 이른 시설 입소로 이어진다 | 실종 사건의 위험 요인 범위 고찰 |
| | 경도 치매 재가 환자의 49 %가 배회 때문에 낙상·골절·부상을 겪었다 | 전향 연구. 재가 환자이고 요양병원이 아니다 |
| 위치 기록으로 배회·활동·인지 상태를 볼 수 있다 | 시설에서 위치 추적 자료를 활동량, 배회 특성, 인지, 건강 상태 평가에 쓴 연구가 27편 있다 | Haslam-Larmer 외 2022, 범위 고찰 |
| 경로의 변화가 낙상과 함께 나타난다 | 이동 경로가 꼬일수록 낙상이 많았다(꼬임 지표 0.1 증가마다 낙상 오즈 2.55배) | Kearns 외 2012. 생활지원시설 69명. 한 연구진의 결과이고 독립 재현이 없다 |

- 위 범위 고찰은 한계도 같이 적었다. 위치 추적으로 잰 값이 임상 결과와 일관되게 검증되지 않았고, 간호사의 판단을 바꿨는지 본 연구는 없었다.
- 그래서 "평소와 다른 경로를 알려 주면 사고가 줄어든다"는 직접 근거는 없다. 지금 말할 수 있는 것은 간호사가 확인할 계기를 준다는 것까지다.

## 필요한 근거

왜 필요한가

| 근거 | 내용 | 자료의 성격 |
|---|---|---|
| 프로젝트 계획서 5.4·7.9.1 | 환자별 평소 이동 패턴을 기준으로 달라진 점을 항목·시점과 함께 보여 준다. 진단하지 않는다 | 우리 계획 |
| NICE 섬망 지침(CG103) | 이동성·움직임의 최근 변화를 관찰하라고 권고한다 | 임상 지침. 센서 서비스의 효과를 입증한 것은 아니다 |
| Kearns 외 2012 | 이동 경로가 꼬일수록 낙상이 많았다(꼬임 지표 0.1 증가마다 낙상 오즈 2.55배) | 생활지원시설 69명. 한 연구진의 결과이고 독립 재현이 없다 |
| Andersen 외 2021 | 치매 환자의 과거 경로에서 평소를 뽑고 지금 이동이 벗어나는지 본다 | 심사 전 논문. 합성 데이터에서만 시험(AUC 최대 0.99) |

왜 이 방식인가

| 근거 | 내용 | 자료의 성격 |
|---|---|---|
| PHIA (Google, 2026) | LLM 이 숫자를 직접 계산하면 정답률 22 %, 코드로 계산하면 84 %. 그래서 계산은 코드가 한다 | 웨어러블 데이터 질문, 전문가 평가 |
| Zhou·Yu 2025 (ICLR) | LLM 은 숫자열보다 그림으로 줄 때 이상을 더 잘 알아봤다. 그래서 지도 그림을 같이 보낸다 | 합성 데이터. 단순한 이상만 알아봤다는 결과이기도 하다 |
| Zhang 외 2023 | LLM 에 개인의 과거 이동을 주고 이상 여부를 묻는 방식 | 심사 전 논문. 결과 수치는 확인하지 못했다 |
| LM-TAD (SIGSPATIAL 2024) | 경로를 학습한 전용 모델은 사람별 평소와 다른 행동을 잘 잡았다 | 가상 인물 1,000명, 경로 44만 건으로 학습. 환자당 수백 건인 우리 자료로는 학습할 수 없어 쓰지 않았다 |

**이 판정에는 문헌 기준값이 없다.** "평소 경로에서 얼마나 벗어나면 이상인가"를 정한 임상 연구를 찾지 못했다. 그래서 결과를 AI 추정으로만 남기고 주의·변화 같은 수준을 매기지 않는다. 이 기능의 실제 근거는 아래 시험 결과다.

## 시험 결과 (2026-11-13, 운영 서버, 실제 GMS)

가상 환자의 평소 14일 이동에 평소와 다른 이동을 섞은 시연 데이터

| 이동 | 판정 | GMS 응답 | GMS 가 쓴 문구 |
|---|---|---|---|
| 새벽 03:12, 221호 → 비상계단 | different (새 목적지) | 2/2 | 평소 목적지에 없던 출입 제한 비상계단까지 이동함 |
| 221호 → 옆 병실 222호 | different (새 목적지) | 2/2 | 평소 가지 않던 222호에 도착함 |
| 221호 → 화장실, 복도에서 왔다 갔다 | different (왔다 갔다) | 2/2 | 복도에서 같은 구간을 반복해 오가며 화장실로 이동함 |
| 221호 ↔ 화장실, 평소대로 | routine | 부르지 않음 | |
| 비상계단·222호에서 돌아옴 | same | 0/2 | |

실제 태그로 걸어 본 결과

| 이동 | 판정 | GMS 응답 | GMS 가 쓴 문구 |
|---|---|---|---|
| 관계자 구역 → 221호, 17.1 m (평소 11.4 m) | different (돌아감) | 2/2 | 평소보다 길게 관계자 외 출입 금지 구역을 돌아 221호로 이동함 |
| 221호 → 복도 → 221호, 43.1 m (평소 21.6 m) | different (왔다 갔다) | 2/2 | 복도에서 여러 번 되돌아 움직여 평소보다 길게 이동함 |
| 221호 안에서 34.8 m | different (돌아감) | 2/2 | 221호 안에서 평소보다 길게 돌아 이동함 |
| 221호 → 관계자 구역, 9.3 m | routine | 부르지 않음 | |

- 멈춘 뒤 판정이 저장되기까지 16~45초 걸렸다.
- GMS 가 지도 그림을 받는 것과 서버에서 그림이 그려지는 것을 확인했다.
- 이동 수가 적다(시연 5종, 실제 태그 4건). 맞힌 비율과 잘못 짚은 비율을 재는 시험은 아직 하지 않았다.

## 한계

- 1차 비교는 장소의 의미를 보지 않는다. 위 표의 마지막 줄처럼, 위험 구역이라도 전에 같은 길로 간 기록이 하루 있으면 `routine` 이 된다. 위험 구역 경보(1번)는 이와 별개로 뜬다.
- 평소 기록에는 그 태그가 한 모든 이동이 들어간다. 시험하며 걸은 이동도 평소가 된다.
- 이동이 끝난 뒤에 판정한다. 이동 중에는 알리지 못한다.
- 평소와 다른 길이 전부 문제는 아니다(면회, 산책). 간호사 평가로 줄여 간다.
- 좌표가 정확한 범위에서만 의미가 있다. 지금 앵커 배치로는 221호 밖의 좌표가 부정확하다.
- 결과를 보여 주는 웹·앱 화면은 아직 없다. 조회 API 만 있다.

설계 전문: [경로_판정_GMS.md](경로_판정_GMS.md). 시연 데이터 넣는 법: [backend/tools/route_demo/README.md](../../../backend/tools/route_demo/README.md)

## 참고 문헌

- [Haslam-Larmer 외 2022, Real-time location systems technology in the care of older adults with cognitive impairment living in residential care: A scoping review (Frontiers in Psychiatry)](https://www.ncbi.nlm.nih.gov/pmc/articles/PMC9685159/)
- [Wandering and Elopement in Nursing Homes (Annals of Long-Term Care, 사례 보고와 문헌 고찰)](https://www.hmpgloballearningnetwork.com/site/altc/articles/wandering-and-elopement-nursing-homes)
- [Risk factors associated with missing incidents among persons living with dementia: a scoping review (Canadian Journal on Aging)](https://resolve.cambridge.org/core/services/aop-cambridge-core/content/view/3567A24B60793883978ED7317CC6933C/S0714980823000776a.pdf/risk-factors-associated-with-missing-incidents-among-persons-living-with-dementia-a-scoping-review.pdf)
- [경도 치매 재가 환자의 배회 위험 전향 연구 (Int J Geriatr Psychiatry, gps.4336)](https://zendy.io/title/10.1002/gps.4336)
- [NICE CG103, Delirium: prevention, diagnosis and management](https://www.nice.org.uk/guidance/cg103/chapter/1-Guidance)
- [Kearns 외 2012, JAMDA](https://pure.lib.usf.edu/ws/portalfiles/portal/40559263/fulltext.pdf)
- [Andersen 외 2021, Detecting Wandering Behavior of People with Dementia (arXiv)](https://arxiv.org/abs/2110.13128)
- [PHIA, Transforming Wearable Data into Health Insights using LLM Agents](https://arxiv.org/abs/2406.06464v3)
- [Zhou·Yu 2025, Can LLMs Understand Time Series Anomalies? (ICLR)](https://www.iclr.cc/virtual/2025/poster/30008)
- [Zhang 외 2023, Large Language Models for Spatial Trajectory Patterns Mining (arXiv)](https://arxiv.org/abs/2310.04942v1)
- [Mbuya 외 2024, Trajectory Anomaly Detection with Language Models, LM-TAD (arXiv)](https://arxiv.org/html/2409.15366v1)
