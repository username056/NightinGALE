# LoRa 중계 통신 자료조사

Jira: [S15P31C101-53] [통신] LoRa 중계 통신 자료조사 (에픽 S15P31C101-50 통신 센서 모듈)

LoRa가 멀리 보내는 원리와 국내 대역 규칙, 칩·모듈 비교와 구매 키트 선정, 중계 방식과 실내 측정 사례, SX1262에서 쓸 라이브러리를 조사했다. 현재 계획에서 LoRa는 **필요성 확인** 항목(앵커 A LoRa / 앵커 B Wi-Fi 비교, dev 프로젝트 계획서 6.4·7.5)이라, 그 비교를 준비하는 데 초점을 맞췄다. 게이트웨이 → 서버 연결은 [device-data-collection/01](../device-data-collection/01-lora-gateway-connection/README.md)에 이미 정리되어 있다.

| 폴더 | 하위 작업 | 한 줄 정리 |
|---|---|---|
| [01-lora-principle](01-lora-principle/README.md) | S15P31C101-63 LoRa 동작 원리 조사 | chirp 변조로 잡음보다 약한 신호도 받음. SF 한 단계마다 거리↑·전송 시간 2배. 국내는 920MHz·LBT·EIRP 14dBm |
| [02-lora-module](02-lora-module/README.md) | S15P31C101-64 LoRa 모듈 비교 및 선정 | 구매한 XIAO ESP32S3 + Wio-SX1262(SX1262) 그대로 사용. 중계가 필요하면 같은 키트 1개 추가 |
| [03-lora-relay-cases](03-lora-relay-cases/README.md) | S15P31C101-65 LoRa 중계 통신 사례 조사 | Meshtastic 관리형 플러딩(기본 3홉), ClusterDuck, LoRaWAN Relay. 실내는 같은 동 70m 이내면 중계 없이 거의 수신 |
| [04-lora-library](04-lora-library/README.md) | S15P31C101-66 LoRa 라이브러리 조사 | 기본 Meshtastic 2.7.x + Python 브리지, 대안 RadioLib 7.8.x. arduino-LoRa는 SX127x 전용이라 제외 |

## 핵심 결론

- **실시간 거리값(200ms마다)은 LoRa로 못 올린다.** SF9·125kHz에서 23바이트 한 번이 약 206ms라 채널이 넘친다. LoRa는 경보·상태값·묶음 요약만 싣고, 거리 스트림은 Wi-Fi나 시리얼로 보낸다. 이것을 LoRa 채택 비교의 판단 근거에 넣는다.
- 모사 병동 규모(복도 12m)는 중계 없이 1홉이 기본이다. 수신률이 부족하면 SF → 중계 노드 순서로 대응한다.
- 출력은 `lora.tx_power 12`로 고정한다. Meshtastic KR 지역의 펌웨어 상한은 23dBm이라 자동으로 두면 안 된다.

## 키트 수령 후 먼저 확인할 것

- Wio-SX1262 보드 판(RadioLib 핀 41/39/42/40인지), 출고 펌웨어, 920MHz 표기 → 02 문서
- Meshtastic `region KR`, `tx_power 12`, PSK 교체 후 두 키트 문자 송수신 → 04 문서
- 앵커 A 자리 ↔ 간호스테이션에서 SF7·9·11별 100패킷 수신률·RSSI·SNR → 01, 03 문서
- 같은 구간 Wi-Fi(앵커 B)와 지연·수신률 비교 → 03 문서
