# UWB 모듈 공식 문서 확인

Jira: S15P31C101-57

Arduino Portenta UWB Shield와 Arduino Stella의 공식 문서, 라이브러리, 예제를 확인했다.

## 1. 하드웨어 사양

| 항목 | Portenta UWB Shield (ASX00074) | Arduino Stella (ABX00131) |
|---|---|---|
| UWB 모듈 | Truesense DCU150 (NXP Trimension SR150) | Truesense DCU040 (NXP Trimension SR040) |
| 안테나 | PCB 안테나 3개 | 1개(확인 필요) |
| 지원 기능 | TWR, TDoA, AoA(2D/3D) | TWR, UL-TDoA 태그 |
| 채널 | 5, 9 (6.0\~8.5GHz) | 확인 필요 |
| 프로세서 | 단독 동작 불가. Portenta C33 위에 꽂아 사용 | nRF52840 (Cortex-M4 64MHz, BLE 내장) |
| 전원 | C33의 HD 커넥터 3.3V로만 받음 | CR2032 코인전지 |
| 기타 | 디버그용 UART 핀 3개 | 3축 가속도계(SC7A20), 부저 |
| BLE | C33 내장 Wi-Fi/BLE 모듈 사용, 외부 안테나 연결 필요 | nRF52840 내장 |
| 역할 | 기준점(앵커), 기지국 | 이동 태그 |

## 2. 개발 환경

| 대상 | 보드 코어 | 라이브러리 |
|---|---|---|
| Portenta C33 + UWB Shield | Arduino Renesas Portenta Boards | PortentaUWBShield, ArduinoBLE |
| Arduino Stella | Arduino Mbed OS Stella Boards | StellaUWB, ArduinoBLE |

- 라이브러리는 GitHub(Truesense-it)에서 ZIP으로 받아 Arduino IDE의 "Add .ZIP Library"로 설치한다.
- 두 보드는 코어와 라이브러리가 다르다. 업로드 전에 보드 선택을 꼭 확인한다.

## 3. 예제 목록

| 예제 | Shield | Stella | 용도 |
|---|---|---|---|
| NearbyDemo | O | O | 스마트폰(iOS, Android)과 BLE로 연결한 뒤 UWB 거리 측정 |
| UWB_RangingController | O | – | 레인징을 시작하는 쪽 |
| UWB_RangingControlee | O | O | 레인징에 응답하는 쪽 |
| UWB_Tracker | – | O | Stella를 Controller로 쓰는 간단한 1:1 레인징 |
| UWB_OneToMany | O | O | 한 대가 여러 대와 레인징 |
| UWB_MultiSessionAnchor | O | – | 여러 세션을 동시에 여는 앵커 |
| UWB_MultiSessionTag1 | O | O | 멀티 세션 앵커에 붙는 태그 |
| UWB_MulticastResponder | – | O | 멀티캐스트 레인징 응답 |
| UWB_Ultdoatag | – | O | UL-TDoA 태그 |

## 4. 코드 흐름

공식 Two-Way Ranging 예제는 Stella가 Controller, Shield가 Controlee다.

```cpp
UWB.registerRangingCallback(rangingHandler);  // 거리 결과 콜백 등록
UWB.begin();                                   // UWB 시작
while (UWB.state() != 0) delay(10);            // 초기화 대기

// 세션 ID와 양쪽 짧은 주소(2바이트)를 맞춰야 연결된다
UWBRangingControlee s(0x11223344, srcAddr, dstAddr);  // Stella 쪽은 UWBTracker
UWBSessionManager.addSession(s);
s.init();
s.start();
```

```cpp
void rangingHandler(UWBRangingData &d) {
  if (d.measureType() == (uint8_t)uwb::MeasurementType::TWO_WAY) {
    RangingMeasures twr = d.twoWayRangingMeasure();
    for (int j = 0; j < d.available(); j++) {
      if (twr[j].status == 0 && twr[j].distance != 0xFFFF) {
        // twr[j].distance 사용
      }
    }
  }
}
```

- 양쪽의 세션 ID가 같고, 내 주소와 상대 주소가 서로 엇갈려 맞아야 레인징이 시작된다. 예제는 Controller 0x2222, Controlee 0x1111, 세션 ID 0x11223344를 쓴다.
- 결과는 콜백으로 비동기로 들어온다. status가 0이고 distance가 0xFFFF가 아닌 값만 유효하다.
- 스마트폰 연동(NearbyDemo)은 `UWBNearbySessionManager.begin("이름")`으로 BLE 광고를 시작하고, `loop()`에서 `poll()`을 불러 준다. BLE 연결이 생길 때 `UWB.begin()`을 호출한다.

## 5. 정리

- Shield는 C33 없이는 동작하지 않는다. 전원과 통신 모두 HD 커넥터로 받는다.
- 1:1 거리 측정은 공식 예제 그대로 Stella(Controller) ↔ Shield(Controlee)로 바로 해볼 수 있다.
- 여러 태그를 동시에 재려면 MultiSession, OneToMany 예제가 출발점이다.
- 방향(AoA)은 안테나 3개인 Shield 쪽에서만 나온다.

## 확인 필요

- [ ] 거리 단위: NearbyDemo 설명은 mm, Two-Way Ranging 예제 주석은 cm로 적혀 있음. 실제 출력으로 확인
- [ ] Shield를 Controller, Stella를 Controlee로 바꿔도 동작하는지
- [ ] 라이브러리에서 채널, 프리앰블, STS 키, 레인징 주기를 바꿀 수 있는지
- [ ] AoA 각도 값이 콜백 데이터에 어떤 필드로 들어오는지
- [ ] Stella CR2032 사용 시간

## 참고

- Portenta UWB Shield User Manual: https://docs.arduino.cc/tutorials/portenta-uwb-shield/user-manual/
- Portenta UWB Shield 데이터시트: https://docs.arduino.cc/resources/datasheets/ASX00074-datasheet.pdf
- Arduino Stella 문서: https://docs.arduino.cc/hardware/stella/
- Arduino Stella 데이터시트: https://docs.arduino.cc/resources/datasheets/ABX00131-datasheet.pdf
- PortentaUWBShield 라이브러리: https://github.com/Truesense-it/PortentaUWBShield
- StellaUWB 라이브러리: https://github.com/Truesense-it/StellaUWB
