# LoRa 모듈 비교 및 선정

Jira: S15P31C101-64

LoRa 칩 세대(SX127x·SX126x·LLCC68)와 시판 모듈을 비교하고, 이미 구매한 XIAO ESP32S3 & Wio-SX1262 키트를 그대로 쓸 수 있는지 확인했다.

## 1. 조사 배경

- 교보재로 **Seeed XIAO ESP32S3 & Wio-SX1262 키트(3D 케이스, 113110064) 2개**를 샀다. 하나는 앵커 A에 붙여 송신, 하나는 간호스테이션 게이트웨이다(계획서 7.5.1).
- 이 키트가 국내 920MHz, Meshtastic, 직접 제어(RadioLib) 세 경우에 모두 맞는지와, 중계가 필요해 하나를 더 사야 할 때 무엇을 사야 하는지를 정한다.

## 2. 칩 비교

| 항목 | SX1276 (구세대) | SX1262 (현세대) | LLCC68 (보급형) |
|---|---|---|---|
| 주파수 | 137\~1020MHz | 150\~960MHz | 150\~960MHz |
| 최대 출력 | +20dBm | +22dBm | +22dBm |
| 최고 감도(표기) | −148dBm | −148dBm | −129dBm |
| SF | 6\~12 | 5\~12 | 5\~11(BW에 따라 제한) |
| 수신 전류 | 약 10.8mA | 약 4.6mA | 약 4.6mA |
| 대표 보드 | RFM95W, TTGO LoRa32 v2 | Wio-SX1262, Heltec V3, RAK4631 | Ebyte E220 |

- "−148dBm"는 대역폭을 가장 좁게 했을 때 값이다. 우리가 쓸 125\~250kHz에서는 그보다 나쁘다(SF12·125kHz 계산값 약 −137dBm, 01 문서). 칩 간 실측 차이는 수 dB이고 모듈 기판·안테나 영향도 크다는 Semtech 포럼 보고가 있다.
- SX1262는 수신 전류가 절반 이하라 배터리 노드에 유리하고, Meshtastic·RadioLib 지원이 가장 넓다.

## 3. 모듈·보드 비교

| 제품 | 칩 + MCU | 제어 방식 | Meshtastic | 장점 | 단점 |
|---|---|---|---|---|---|
| **XIAO ESP32S3 & Wio-SX1262 (구매)** | SX1262 + ESP32-S3(Wi-Fi·BLE) | SPI 직접(RadioLib) 또는 Meshtastic | 지원(커뮤니티 지원 기기) | 작음, Wi-Fi로 게이트웨이 겸용, 862\~930MHz | 라디오 핀이 B2B 커넥터라 보드 판에 따라 핀 번호가 다름 |
| Heltec WiFi LoRa 32 V3 | SX1262 + ESP32-S3, OLED | 같음 | 지원 | 화면이 있어 현장 확인 쉬움 | 크기·전력 큼 |
| RAK4631 (WisBlock) | SX1262 + nRF52840 | 같음 | 지원 | 저전력, 배터리 노드 | Wi-Fi 없음, 베이스보드 필요 |
| Ebyte E22-900T22S | SX1262 + 내장 MCU | UART 투명 전송, 자체 중계 모드 | 미지원 | 배선·코드가 가장 쉬움, 중계 기능 내장 | 자체 프로토콜이라 SX1262 직접 제어 불가, Meshtastic과 호환 안 됨 |
| Ebyte E220 | LLCC68 + 내장 MCU | UART | 미지원 | 저렴 | 감도 낮음(−129dBm) |
| RFM95W 등 SX1276 보드 | SX1276 | SPI(arduino-LoRa, RadioLib) | 일부 지원 | 자료가 가장 많음 | 수신 전류 큼, 구세대 |
| Seeed LoRa-E5 · RAK3172 | STM32WL(칩 일체형) | AT 명령(LoRaWAN) | 미지원 | LoRaWAN 단말로 바로 사용 | 메시 중계 목적엔 안 맞음 |

## 4. 구매 키트 상세 (부품 문서와 Seeed 위키 기준)

- XIAO ESP32S3: 240MHz 듀얼코어, 8MB PSRAM·Flash, Wi-Fi, BLE 5.0
- Wio-SX1262: 862\~930MHz, 최대 +22dBm, ESP32-S3와 B2B 커넥터·SPI로 연결
- RadioLib 핀(가장 많이 쓰는 판): `Module(NSS=41, DIO1=39, RESET=42, BUSY=40)`, RF 스위치 GPIO38. 다른 판은 `D4, D1, D2, D3`이라는 포럼 보고가 있다.
- Meshtastic 문서 주의: 이 키트의 Wio-SX1262는 XIAO nRF52840 키트의 것과 배선이 달라, 다른 키트의 모듈을 섞어 쓰면 핀을 바꾼 펌웨어가 필요하다.
- 3D 케이스판은 출고 펌웨어가 단일 채널 LoRaWAN 게이트웨이 또는 Meshtastic으로 안내가 엇갈린다. 받으면 실물로 확인하고 Meshtastic을 다시 굽는다.

## 5. 선정

1. **구매한 XIAO ESP32S3 & Wio-SX1262를 그대로 쓴다.** SX1262라 현세대이고, 920MHz를 포함하며, Meshtastic(계획서 기본안)과 RadioLib(대안) 둘 다 된다. 게이트웨이는 Wi-Fi까지 있어 USB 브리지 외에 Wi-Fi 경로도 고를 수 있다(device-data-collection/01 문서).
2. **중계 노드가 필요해지면 같은 키트를 1개 더 산다**(약 35,750원, 인기척 D-02와 같은 판단). 같은 보드라 펌웨어·설정·핀이 그대로다.
3. Ebyte E22처럼 중계가 내장된 UART 모듈은 쉽지만 Meshtastic과 섞을 수 없고 RSSI·SNR 같은 진단값을 얻기 어려워 택하지 않는다.
4. LoRaWAN 전용 모듈(STM32WL)은 우리 규모(노드 2\~3개, 게이트웨이 1개)에 네트워크 서버까지 두는 셈이라 택하지 않는다.

## 확인 필요

- [ ] 받은 키트의 Wio-SX1262 판(B2B 핀 41/39/42/40인지 D4/D1/D2/D3인지)
- [ ] 출고 펌웨어 종류, 라벨의 920MHz 대응 표기
- [ ] 동봉 안테나가 920MHz용인지, 2dBi 기준 EIRP 계산
- [ ] Meshtastic 웹 플래셔에서 이 키트가 선택되는 이름

## 참고

- Seeed 위키, XIAO ESP32S3 & Wio-SX1262 키트: https://wiki.seeedstudio.com/wio_sx1262_with_xiao_esp32s3_kit/
- Seeed 위키, Meshtastic 설정: https://wiki.seeedstudio.com/wio_sx1262_xiao_esp32s3_for_meshtastic/
- Meshtastic 기기 문서(Wio-SX1262): https://meshtastic.org/docs/hardware/devices/community-supported/seeed-studio/wio-series/wio-sx1262s/
- ESPboards 핀 정리: https://www.espboards.dev/esp32/seeed-xiao-esp32s3-wio-sx1262-kit/
- Seeed 포럼, 보드 판별 핀 차이: https://forum.seeedstudio.com/t/using-the-wio-sx1262-for-xiao-to-easily-build-lora-point-to-point-communication-with-various-xiaos/291605?page=3
- Semtech LLCC68: https://www.semtech.com/products/wireless-rf/lora-transceivers/llcc68
- Semtech 포럼, LLCC68·SX126x 감도 비교: https://forum.lora-developers.semtech.com/t/llcc68-poor-sensitivity/1480
- Ebyte E22-900T22S 매뉴얼(Repeater Networking Mode): https://wirenboard.com/wiki/images/3/39/Rf-e22-900t22s-datasheet.pdf
- Meshtastic 포럼, E22 계열과 Meshtastic 호환: https://meshtastic.discourse.group/t/ebyte-e22-900mm22s-the-same-as-sx1262/11041
