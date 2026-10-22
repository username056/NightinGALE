# 장애물 환경 UWB 정확도 사례 조사

Jira: S15P31C101-59

벽이나 사람 몸처럼 직선 경로를 가리는 장애물이 있을 때 UWB 거리 측정이 얼마나 틀어지는지, 어떻게 줄이는지 사례를 정리한다.

## 1. 왜 틀어지나 (LOS와 NLOS)

| 구분 | 상황 | 결과 |
|---|---|---|
| LOS (Line of Sight) | 두 기기 사이가 트여 있음 | 약 10cm 수준 |
| NLOS (Non-Line of Sight) | 벽, 사람, 가구가 직선 경로를 가림 | 거리가 실제보다 **길게** 나오는 경향 |

- **첫 경로 약화**: 직선 경로 신호가 약해지거나 사라지면, 수신기가 벽에 반사되어 늦게 온 신호를 첫 신호로 잡는다. 그만큼 거리가 길어진다.
- **통과 지연**: 벽이나 몸을 통과한 신호는 공기보다 느리게 진행해서 역시 거리가 늘어난다.
- **신호 소실**: 장애물이 두껍거나 여러 겹이면 레인징 자체가 끊긴다.
- 오차가 대부분 양수(+)라서, 측정값이 "실제보다 길면 NLOS 의심"으로 판단할 수 있다.

## 2. 사례

| 출처 | 환경 | 내용 |
|---|---|---|
| Qorvo 포럼 (DW1000 사용자 보고) | 사람 몸, 벽이 가림 | 1\~2m 수준의 거리 오차 보고. 공식 측정은 아님 |
| Yang et al., Sensors 2024 | 사람, 벽, 유리 3종 장애물, 실내 2곳 | CIR(채널 응답) 특징으로 NLOS를 95.05% 식별. 보정 후 NLOS 거리 오차 69.85% 감소, 위치 정확도 54.46% 향상 |
| Kolakowski & Modelski (arXiv 2403.19706) | 가구가 있는 실제 아파트 | 첫 경로 신호 세기로 LOS / NLOS / 심한 NLOS를 나누고, 종류별 평균 오차를 빼거나 위치 계산에서 가중치를 낮춤 |
| Nam et al., ICACT 2021 | 사람 몸 통과 | 몸에 가린 거리 오차를 CNN으로 보정 |

## 3. 줄이는 방법

| 단계 | 방법 | 설명 |
|---|---|---|
| 식별 | 신호 세기 비교 | 첫 경로 세기와 전체 수신 세기 차이가 크면 NLOS. Qorvo(Decawave) 자료는 차이 6dB 미만이면 LOS, 10dB 이상이면 NLOS 가능성이 높다고 안내 |
| 식별 | CIR 특징 + 머신러닝 | 채널 응답 모양(첫 경로 위치, 퍼짐 정도)으로 분류. 정확하지만 CIR 데이터가 필요 |
| 식별 | 잔차 검사 | 위치 계산 후 다른 측정과 맞지 않게 긴 값을 이상치로 판단 |
| 보정 | 바이어스 빼기 | 장애물 종류별 평균 오차를 미리 재 두고 측정값에서 뺌 |
| 보정 | 가중치 낮추기, 제외 | 최소제곱, 칼만 필터에서 NLOS 측정의 비중을 줄이거나 뺌 |
| 보정 | 필터링 | 이동평균, 칼만 필터로 튀는 값 완화 |
| 배치 | 기준점 늘리기 | 기준점이 많고 여러 방향에 있으면 일부가 가려져도 나머지로 계산 가능 |

## 4. 정리

- 장애물이 있으면 UWB 거리는 대체로 길게, 수십 cm에서 m 단위까지 틀어진다.
- 대응은 "NLOS인지 알아내기 → 빼거나 덜 믿기" 두 단계가 기본이다.
- 가장 쉬운 식별 지표는 첫 경로 신호 세기다. 다만 이 값을 모듈 라이브러리가 제공해야 쓸 수 있다.

## 확인 필요

- [ ] PortentaUWBShield, StellaUWB 라이브러리가 첫 경로 세기, CIR 같은 진단 값을 주는지
- [ ] 사람 몸, 벽, 문을 사이에 두었을 때 실제 오차 측정(줄자 비교)
- [ ] 콘크리트 벽 1장, 2장에서 레인징이 유지되는지

## 참고

- Yang et al., "UWB ranging errors mitigation with novel CIR feature parameters and two-step NLOS identification", Sensors 24(5), 2024: https://eprints.gla.ac.uk/320503/
- Kolakowski, Modelski, "First path component power based NLOS mitigation in UWB positioning system": https://arxiv.org/abs/2403.19706
- Qorvo 포럼 "DW1000 range bias": https://forum.qorvo.com/t/dw1000-range-bias/1070
- Nam et al., 사람 몸 통과 NLOS 오차 CNN 보정(ICACT 2021): https://aurora.ajou.ac.kr/handle/2018.oak/36722
- Decawave(Qorvo) APS006 Part 3, "DW1000 Diagnostics for NLOS Channels"
