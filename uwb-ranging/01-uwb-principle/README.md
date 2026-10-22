# UWB 동작 원리 조사

Jira: S15P31C101-56

UWB가 무엇이고, 거리와 방향을 어떤 방식으로 재는지 정리한다.

## 1. UWB란

- 500MHz 이상(또는 중심 주파수의 20% 이상)의 아주 넓은 대역에 수 ns 길이의 짧은 펄스를 보내는 무선 기술이다.
- 펄스가 짧아서 신호가 도착한 시각을 정밀하게 잡을 수 있다. 전파는 1ns에 약 30cm를 가므로, 시간을 정확히 재면 거리를 cm 단위로 알 수 있다.
- 출력 밀도가 낮아 다른 무선(Wi-Fi, BLE)과 같이 써도 간섭이 적다.

| 항목 | 내용 |
|---|---|
| 표준 | IEEE 802.15.4 HRP UWB, 보안 기능을 더한 IEEE 802.15.4z |
| 상호운용 규격 | FiRa 컨소시엄(기기 간 세션 설정 방식, MAC, UCI 정의) |
| 주요 채널 | 채널 5(6489.6MHz), 채널 9(7987.2MHz), 대역폭 약 500MHz |
| 정확도 | 가시선(LOS) 기준 약 10cm |
| 거리 | 실내 기준 보통 10\~30m |

## 2. 거리 측정 방식

### ToF (Time of Flight)

신호가 날아간 시간 × 빛의 속도 = 거리. 두 기기의 시계가 맞지 않기 때문에, 실제로는 메시지를 주고받아 시계 차이를 없애는 TWR을 쓴다.

### SS-TWR (Single-Sided Two-Way Ranging)

```
A ──Poll──────────────▶ B
A ◀──────────Response── B   (B는 T_reply 뒤에 응답)

ToF = (T_round − T_reply) / 2
```

- 메시지 2개로 끝나 빠르다.
- B가 응답하기까지 걸린 시간(T_reply) 동안 두 시계의 속도 차이가 그대로 오차가 된다. T_reply가 길수록 오차가 커진다.

### DS-TWR (Double-Sided Two-Way Ranging)

```
A ──Poll──────────────▶ B
A ◀──────────Response── B
A ──Final─────────────▶ B

ToF = (T_round1 × T_round2 − T_reply1 × T_reply2)
      / (T_round1 + T_round2 + T_reply1 + T_reply2)
```

- 왕복을 양쪽에서 한 번씩 재서 시계 속도 차이가 서로 상쇄된다.
- 메시지가 3개로 늘지만 정확도가 높다. Arduino UWB 예제와 스마트폰 레인징(Nearby Interaction, Android Jetpack)이 이 방식을 쓴다.

### TDoA (Time Difference of Arrival)

- 시간이 맞춰진 기준점(앵커) 여러 개가 같은 신호를 받은 시각 차이로 위치를 구한다.
- 태그는 신호를 한 번 보내기만 하면 되어(UL-TDoA) 전력이 적고 태그 수가 많아도 된다.
- 대신 앵커끼리 시간 동기화가 필요하고, 위치 계산은 서버나 앵커 쪽에서 한다.

### AoA (Angle of Arrival)

- 안테나가 여러 개인 수신기가 안테나 사이 위상 차이(PDoA)로 신호가 들어온 각도를 구한다.
- 거리(TWR) + 각도(AoA)를 합치면 기기 한 대로도 상대 위치를 알 수 있다.
- 수신 측에 안테나가 2개 이상 있어야 한다. Portenta UWB Shield는 안테나 3개로 AoA를 지원한다.

## 3. 방식 비교

| 방식 | 필요한 것 | 장점 | 단점 |
|---|---|---|---|
| SS-TWR | 기기 2대 | 빠름, 단순 | 시계 오차 영향 큼 |
| DS-TWR | 기기 2대 | 정확, 시계 오차 상쇄 | 메시지 3개, 전력 조금 더 씀 |
| TDoA | 동기화된 앵커 3개 이상 | 태그 저전력, 다수 태그 | 앵커 동기화, 인프라 필요 |
| AoA | 다중 안테나 수신기 | 한 대로 방향까지 | 각도 오차가 거리에 따라 커짐 |

## 4. 위치 계산

- 기준점 3개 이상과의 거리를 알면 원 세 개가 만나는 점으로 2D 위치를 구한다(삼변측량). 3D는 4개 이상이 필요하다.
- 측정에는 오차가 있으므로 보통 최소제곱법이나 칼만 필터로 가장 그럴듯한 점을 찾는다.

## 5. 역할과 보안

- **Controller / Controlee**: 세션 설정(채널, 주소, 주기)을 정하는 쪽과 따르는 쪽.
- **Initiator / Responder**: 레인징 메시지를 먼저 보내는 쪽과 응답하는 쪽. Arduino 문서는 두 쌍을 같은 뜻으로 쓴다.
- **STS (Scrambled Timestamp Sequence)**: 802.15.4z에서 추가된 암호화된 타임스탬프. 제3자가 신호를 중계하거나 조작해 거리를 속이는 공격을 막는다. 고정 키(정적 STS)와 세션마다 바뀌는 키(프로비저닝 STS)가 있다.

## 6. 정리

- UWB 거리 측정의 기본은 DS-TWR이다. 1:1 거리가 필요하면 DS-TWR, 태그가 많고 앵커를 고정 설치할 수 있으면 TDoA가 맞다.
- 방향까지 필요하면 다중 안테나 수신기에서 AoA를 쓴다.
- 정확도 약 10cm는 가시선 기준이다. 장애물이 있으면 오차가 커진다(04 문서).

## 확인 필요

- [ ] 우리 모듈(SR150, SR040)의 기본 레인징 방식이 DS-TWR인지 라이브러리 설정값으로 확인
- [ ] 레인징 주기를 바꿀 수 있는 범위

## 참고

- Arduino Portenta UWB Shield User Manual: https://docs.arduino.cc/tutorials/portenta-uwb-shield/user-manual/
- Android UWB 개발 문서: https://developer.android.com/develop/connectivity/uwb
- FiRa Consortium: https://www.firaconsortium.org/
- Neirynck et al., "An alternative double-sided two-way ranging method", WPNC 2016 (DS-TWR 비대칭 공식)
