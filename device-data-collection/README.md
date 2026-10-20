# 장치 데이터 수집 방식 조사

Jira: [S15P31C101-80] [BE] 장치 데이터 수집 방식 조사 (에픽 S15P31C101-78 관제 서버)

대원 단말기 → LoRa → 지휘차 게이트웨이 → 관제 서버로 들어오는 데이터를 어떻게 받고, 어떻게 믿고, 어떻게 저장할지 조사한 내용이다. 우리 설계 기준은 dev 브랜치 `docs/개발_계획서_초안.md`(9.3~9.5, 18.4)이고, 각 문서 끝에 그 설계와 맞춰 본 결론을 적었다.

| 폴더 | 하위 작업 | 한 줄 결론 |
|---|---|---|
| [01-lora-gateway-connection](01-lora-gateway-connection/README.md) | S15P31C101-89 LoRa 게이트웨이 → 서버 연결 방식 | USB 시리얼 + 브리지 → HTTPS(B안)로 시작. 브리지는 Meshtastic Python 라이브러리로 받는다 |
| [02-iot-message-protocol](02-iot-message-protocol/README.md) | S15P31C101-90 IoT 메시지 프로토콜 비교 | 게이트웨이 1대 구성에서는 HTTP가 가장 단순. 게이트웨이가 여러 대가 되면 MQTT |
| [03-duplicate-loss-handling](03-duplicate-loss-handling/README.md) | S15P31C101-91 중복·누락 데이터 처리 사례 | 순번 + 슬라이딩 윈도(메모리) + DB 유니크 키(최종 방어)의 2단 중복 제거 |
| [04-location-timeseries-storage](04-location-timeseries-storage/README.md) | S15P31C101-92 위치·시계열 데이터 저장 방식 | 데이터량이 작아 일반 PostgreSQL로 충분. PostGIS·TimescaleDB는 필요해질 때 추가 |

## 전체 흐름

```
[대원 단말기 C33] --UART 115200, 한 줄 = 한 패킷--> [XIAO #1 Meshtastic]
        ~~~ LoRa 920MHz (메시, 최대 3홉) ~~~
[XIAO #2 게이트웨이] --USB--> [브리지 노트북] --HTTPS POST--> [관제 서버] --STOMP--> [지휘 화면]
                                                     │
                                                     └─ PostgreSQL (원시 패킷, 위치 이력, 상태)
```

## 공통으로 확인이 필요한 것

- 게이트웨이 XIAO의 USB 포트로 무엇이 나오는지(Meshtastic 클라이언트 API인지, 텍스트 줄인지) 실제 키트로 확인한다. → 01 문서
- Meshtastic MQTT의 JSON 출력이 현재 펌웨어 ESP32에서 동작하는지. 공식 문서와 일부 가이드가 서로 다르게 말한다. → 02 문서
- 8비트 순번(seq)이 5초 주기 기준 약 21분마다 한 바퀴 돈다. DB 중복 키 설계에 반영해야 한다. → 03 문서
