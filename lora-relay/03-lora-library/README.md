# LoRa 라이브러리 조사

Jira: S15P31C101-66

XIAO ESP32S3 + Wio-SX1262(SX1262)에서 쓸 수 있는 라이브러리·펌웨어를 비교하고, 기본안(Meshtastic)과 대안(RadioLib 직접 제어)의 사용법을 정리했다. 버전은 2026-10-30에 GitHub 릴리스로 확인했다.

## 1. 조사 배경

- 계획서는 Meshtastic을 기본으로 하고, 조건이 맞으면 RadioLib 커스텀으로 바꾼다(인기척 계획서 D-10의 전환 조건을 그대로 가져옴).
- 라이브러리마다 지원하는 칩이 달라, SX1262에서 실제로 쓸 수 있는 것만 골라야 한다.

## 2. 비교

| 이름 | 최신 버전 | 지원 칩 | 할 수 있는 것 | SX1262 | 비고 |
|---|---|---|---|---|---|
| **Meshtastic 펌웨어** | v2.7.26 (2026-06-24) | SX126x, SX127x 등 | 메시 중계, 암호화 채널, 시리얼 모듈, 앱 | ○ | 내부 라디오 제어에 RadioLib를 씀. GPL-3.0 |
| **Meshtastic Python** | 2.7.11 (2026-07-17) | – | PC에서 노드 설정·수신(USB/TCP) | – | 게이트웨이 브리지용(device-data-collection/01) |
| **RadioLib** | 7.8.1 (2026-09-28) | SX126x, SX127x, LLCC68, STM32WL, SX128x, LR11x0 등 | LoRa P2P, LoRaWAN 1.0.4/1.1(KR920 대역 포함) | ○ | Seeed 위키 예제도 RadioLib |
| MCCI arduino-lmic | v6.0.1 (2026-03-21) | SX1272, SX1276, SX1261/1262 | LoRaWAN만 | ○ | P2P·메시 없음 |
| arduino-LoRa (sandeepmistry) | 0.8.0, 마지막 커밋 2024-06 | **SX1276/77/78/79만** | LoRa P2P | × | 우리 칩에서 못 씀 |
| ClusterDuck Protocol | 5.0.0 (2026-01-12) | – | 자체 메시 | 확인 필요 | 재난 메시 사례(02 문서) |

## 3. 기본안: Meshtastic

```
meshtastic --set lora.region KR --set lora.tx_power 12 --set bluetooth.enabled false
meshtastic --ch-set psk random --ch-index 0        # 공개 기본 키 AQ== 교체
```

- 지역 KR은 920.0\~923.0MHz, 기본 프리셋은 LONG_FAST(SF11·250kHz). 펌웨어 출력 상한이 23dBm이라 출력을 꼭 12로 고정한다(01 문서).
- 앵커(C33) → XIAO는 시리얼 모듈 TEXTMSG로 한 줄을 보낸다. 게이트웨이 XIAO → 서버는 USB + Python 라이브러리 브리지가 추천안이다(device-data-collection/01).
- 장점: 중계·재전송·암호화·RSSI/SNR 수집을 코드 없이 쓴다. 단점: 공중 패킷 길이·주기를 우리가 세밀하게 정하기 어렵다.

## 4. 대안: RadioLib 직접 제어

```cpp
#include <RadioLib.h>

// Wio-SX1262 for XIAO ESP32S3: NSS, DIO1, RESET, BUSY (보드 판에 따라 D4, D1, D2, D3일 수 있음)
SX1262 radio = new Module(41, 39, 42, 40);

void setup() {
  Serial.begin(115200);
  // 922.1MHz, BW 125kHz, SF9, CR 4/5, 사설 동기 워드, 12dBm, 프리앰블 8
  int state = radio.begin(922.1, 125.0, 9, 5, RADIOLIB_SX126X_SYNC_WORD_PRIVATE, 12, 8);
  if (state != RADIOLIB_ERR_NONE) { Serial.println(state); while (true) {} }
}

void loop() {
  uint8_t pkt[23] = { /* 계획서 패킷 */ };
  radio.transmit(pkt, sizeof(pkt));             // 수신 쪽은 radio.receive(), getRSSI(), getSNR()
  delay(5000);
}
```

- `begin()`의 TCXO 전압과 RF 스위치(DIO2·GPIO38) 설정은 Seeed 예제 값을 그대로 쓴다. 틀리면 초기화가 실패한다(확인 필요).
- CR 인자는 RadioLib 표기로 5 = 4/5다.
- 중계·재전송·LBT·암호화를 직접 만들어야 한다. 대신 패킷 길이·SF·주기를 마음대로 정하고, 공중 점유 시간을 정확히 계산할 수 있다.
- RadioLib는 LoRaWAN KR920 대역 정의(920.9\~923.3MHz, 기본 922.1·922.3·922.5MHz, 최대 14dBm)를 갖고 있어 나중에 LoRaWAN으로 가도 같은 라이브러리를 쓴다.

## 5. 전환 조건 (인기척 D-10에서 가져옴)

Meshtastic에서 RadioLib로 바꾸는 경우:

- 앵커와 XIAO를 UART로 연결할 수 없어 I2C 등 다른 연결이 필요할 때
- SF를 올려도 수신률 90%에 못 미칠 때(공중 길이를 줄여야 함)
- 시리얼 줄 손실이 3회 이상 재현될 때

## 6. 결론

1. **Meshtastic 펌웨어 + Python 브리지**로 시작한다. 설정은 위 명령, PSK는 저장소에 올리지 않는다.
2. 비교 실험에서 공중 점유가 문제되면 **RadioLib 7.8.x**로 같은 보드에서 바로 P2P로 바꾼다. SX1262를 지원하는 P2P 라이브러리 중 가장 활발하고 Meshtastic도 내부에서 쓴다.
3. arduino-LoRa는 SX127x 전용이라 쓰지 않는다. LMIC는 LoRaWAN 전용이라 지금 구조에 필요 없다.

## 확인 필요

- [ ] 받은 키트의 Wio-SX1262 판(RadioLib 핀 41/39/42/40인지 D4/D1/D2/D3인지)
- [ ] Seeed 예제의 `begin()` TCXO 전압, RF 스위치 설정값
- [ ] Meshtastic 2.7.x에서 이 키트 변형(variant) 이름과 시리얼 모듈 핀(GPIO43/44)
- [ ] 시리얼 모듈 TEXTMSG 송신 → 게이트웨이 수신이 2.7.x에서 되는지(2.5.x 버그 #5191)
- [ ] ClusterDuck Protocol 5.0이 SX1262·ESP32-S3를 지원하는지(대안으로만)

## 참고

- RadioLib: https://github.com/jgromes/RadioLib
- RadioLib LoRaWAN 지역 대역: https://github.com/jgromes/RadioLib/blob/master/src/protocols/LoRaWAN/LoRaWANBands.cpp
- TTN 포럼, RadioLib LoRaWAN 스택: https://www.thethingsnetwork.org/forum/t/radiolib-open-beta-a-new-lorawan-v1-1-stack/65534
- Meshtastic 펌웨어: https://github.com/meshtastic/firmware
- Meshtastic Python: https://python.meshtastic.org/
- Meshtastic 시리얼 모듈: https://meshtastic.org/docs/configuration/module/serial/
- Meshtastic LoRa 설정: https://meshtastic.org/docs/configuration/radio/lora/
- MCCI arduino-lmic: https://github.com/mcci-catena/arduino-lmic
- arduino-LoRa: https://github.com/sandeepmistry/arduino-LoRa
- ClusterDuck Protocol: https://github.com/ClusterDuck-Protocol/ClusterDuck-Protocol
- Seeed 포럼, Wio-SX1262 RadioLib 예제: https://forum.seeedstudio.com/t/using-the-wio-sx1262-for-xiao-to-easily-build-lora-point-to-point-communication-with-various-xiaos/291605?page=3
