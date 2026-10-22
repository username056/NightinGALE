# mmWave 센서 데이터시트 확인

Jira: S15P31C101-61

DFRobot mmWave 센서 두 종의 공식 위키와 라이브러리를 확인했다. C4001은 사람 존재 감지용, C1001은 호흡과 심박까지 재는 생체신호용이다.

## 1. 사양 비교

| 항목 | C4001 (SEN0609) | C1001 (SEN0623) |
|---|---|---|
| 용도 | 사람 존재, 이동 감지 | 호흡, 심박, 수면, 낙상 감지 |
| 주파수 | 24GHz FMCW | 61\~61.5GHz |
| 감지 각도 | 100° × 40° | 100° × 100° |
| 감지 거리 | 존재 16m, 이동과 거리 25m | 최대 11m |
| 호흡, 심박 거리 | 없음 | 가슴 기준 0.4\~1.5m (수면 감지 0.4\~2.5m) |
| 측정 범위 | 없음 | 호흡 분당 10\~25회, 심박 분당 60\~100회 |
| 전원 | 3.3V 또는 5V | 5V, 100mA 이하 |
| 송신 출력 | 위키에 없음 | 6dBm |
| 통신 | UART 9600bps | UART 115200bps (공식 예제) |
| 핀 | VIN, GND, RX, TX, OUT | VIN, GND, RX, TX, IO1(낙상), IO2(사람 있음) |
| 동작 온도 | −40\~85℃ | −20\~60℃ |
| 라이브러리 | DFRobot_C4001 | DFRobot_HumanDetection |

- C1001 정확도는 중국어 위키에 호흡 약 90%, 심박 약 80%로 적혀 있다. 의료기기가 아니라고 명시되어 있다.
- 비슷한 이름의 C4001 12m 모델(SEN0610)은 I2C도 지원한다. 25m 모델(SEN0609) 위키 핀아웃에는 UART와 OUT만 있다.

## 2. C4001 사용 방법

- 사람이 있는지만 필요하면 OUT 핀 하나로 충분하다. 사람이 있으면 출력이 바뀐다.
- 거리, 속도까지 필요하면 UART(9600bps)로 라이브러리를 쓴다.
- 정지한 사람(앉아 있거나 자는 사람)도 감지한다고 되어 있다. 하지만 호흡 횟수는 주지 않는다.
- 설치 방향(천장, 벽, 기울기)에 따라 성능이 크게 달라진다고 위키가 경고한다.

## 3. C1001 사용 방법

- 작업 모드가 두 가지다.
  - 수면 모드: 사람 있음, 호흡, 심박, 수면 상태
  - 낙상 모드: 낙상, 사람 있음, 위치 추적점, 오래 움직이지 않음 경보
- 모드나 설정을 바꾼 뒤에는 `sensorRet()`으로 센서를 재시작해야 적용된다(예제 주석).

```cpp
DFRobot_HumanDetection hu(&Serial1);

Serial1.begin(115200);
while (hu.begin() != 0) delay(1000);                    // 초기화
while (hu.configWorkMode(hu.eSleepMode) != 0) delay(1000); // 수면 모드 = 호흡, 심박
hu.sensorRet();                                          // 설정 후 재시작

// loop
uint8_t breath = hu.getBreatheValue();   // 분당 호흡 수
uint8_t heart  = hu.getHeartRate();      // 분당 심박 수
uint8_t state  = hu.getBreatheState();   // 1 정상, 2 너무 빠름, 3 너무 느림, 4 없음
```

- 측정 결과는 센서가 계산해서 준다. 라이브러리에는 원시 레이더 신호(위상)를 받는 함수가 없다.
- 수면 모드에서 `smHumanData()`로 사람 있음, 움직임, 거리도 조회할 수 있다.
- 가슴을 향해 1.5m 이내에 두어야 호흡과 심박이 나온다.

## 4. 정리

- 사람이 "있다/없다"와 거리는 C4001, 호흡과 심박 숫자는 C1001이 맡는다.
- C4001은 멀리(16m)까지 보지만 호흡 횟수가 없고, C1001은 호흡을 재지만 1.5m 안쪽에서만 된다.
- 두 센서 모두 UART를 쓰므로 보드에 UART가 두 개 필요하다. 속도도 9600과 115200으로 다르다.

## 확인 필요

- [ ] C4001 OUT 핀 출력 전압(3.3V 급전, 5V 급전 각각)
- [ ] C1001 TX 출력 전압이 3.3V 보드에 바로 연결 가능한 수준인지
- [ ] C1001이 측정 범위(호흡 10\~25회, 심박 60\~100회) 밖의 값을 어떻게 내보내는지
- [ ] C4001 라이브러리의 존재 모드와 거리, 속도 모드 함수와 출력 형식

## 참고

- C4001 (SEN0609) 위키: https://wiki.dfrobot.com/SKU_SEN0609_C4001_mmWave_Presence_Sensor_25m
- C4001 12m 모델 (SEN0610) 위키: https://wiki.dfrobot.com/SKU_SEN0610_Gravity_C4001_mmWave_Presence_Sensor_12m_I2C_UART
- C1001 (SEN0623) 위키: https://wiki.dfrobot.com/SEN0623
- C1001 중국어 위키: https://wiki.dfrobot.com.cn/SKU_SEN0623_C1001_mmWave_Human_Detection_Sensor
- DFRobot_HumanDetection 라이브러리: https://github.com/DFRobot/DFRobot_HumanDetection
