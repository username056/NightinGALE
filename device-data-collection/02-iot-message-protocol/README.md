# IoT 메시지 프로토콜 비교 (MQTT 등)

Jira: S15P31C101-90

게이트웨이(또는 브리지) → 관제 서버 구간에 쓸 프로토콜을 비교한다. LoRa 무선 구간은 Meshtastic이 맡으므로, 여기서 고르는 것은 **인터넷 구간(지휘차 LTE → EC2)** 프로토콜이다. 서버 → 지휘 화면은 이미 WebSocket(STOMP)로 정했다.

## 1. 후보

| 항목 | HTTP(S) REST | MQTT | CoAP | WebSocket |
|---|---|---|---|---|
| 전송 계층 | TCP(+TLS) | TCP(+TLS) | UDP(+DTLS) | TCP(+TLS) |
| 모델 | 요청/응답 | 발행/구독(브로커) | 요청/응답(REST 형태) | 양방향 스트림 |
| 고정 헤더 | 수백 B(텍스트 헤더) | 2B | 4B | 2~14B(프레임) |
| 전달 보장 | 없음(응답 코드로 앱이 판단) | QoS 0/1/2 | Confirmable / Non-confirmable | 없음 |
| 끊김 감지 | 요청 실패 | Keep-alive, LWT(유언 메시지) | 재전송 타이머 | ping/pong |
| 서버 구현(Spring) | 기본 | Spring Integration MQTT(Paho) + 브로커 | 라이브러리 적음(Californium) | 기본(이미 사용) |
| 운영 부담 | 없음 | 브로커(Mosquitto 등) 운영·계정·ACL | 적음 | 없음 |

## 2. MQTT 핵심 개념

- **브로커**: 발행자와 구독자가 서로 모르고 브로커만 안다. 게이트웨이가 여러 대여도 서버는 토픽 하나만 구독하면 된다.
- **QoS**
  - 0: 최대 1회. 유실 가능.
  - 1: 최소 1회. **중복 가능** → 받는 쪽에서 중복 제거가 필요하다.
  - 2: 정확히 1회(4단계 핸드셰이크). 느리고 브로커·클라이언트 상태 관리가 무겁다.
- **Retained message**: 토픽의 마지막 값을 브로커가 보관해 새 구독자에게 바로 준다(게이트웨이 상태 표시에 유용).
- **LWT(Last Will)**: 클라이언트가 비정상 종료하면 브로커가 대신 발행. "게이트웨이 오프라인" 감지에 쓸 수 있다.
- **Persistent session**: 구독자가 잠깐 끊겨도 QoS 1·2 메시지를 브로커가 쌓아 둔다.

정리하면 MQTT를 써도 "정확히 한 번"은 실무에서 QoS 1 + 받는 쪽 중복 제거로 만든다. 결국 03 문서의 중복 처리는 어떤 프로토콜을 골라도 필요하다.

## 3. Meshtastic MQTT를 쓸 때 주의점

- 업링크 토픽: `msh/<root>/2/e/<채널>/<게이트웨이ID>`(protobuf, 채널 키로 암호화된 상태일 수 있음). 펌웨어 2.3.0 이전은 `/c/`.
- JSON: `mqtt.json_enabled`를 켜면 `.../2/json/...`으로 텍스트·위치 등이 JSON으로 나간다. 메시지에 `id`(패킷 ID), `from`, `sender`(올린 게이트웨이), `timestamp`가 있다.
  - nRF52에서는 지원하지 않는다(ESP32인 XIAO는 해당 없음).
  - JSON 패킷은 암호화되지 않는다 → 브로커 TLS·ACL이 필수.
  - 일부 최신 가이드와 Apple 앱 문서에는 JSON이 제거됐다고 적혀 있고, 공식 모듈 문서에는 아직 설정으로 남아 있다. **우리 펌웨어 버전에서 실제로 나오는지 확인 필요.**
- 게이트웨이가 여러 대면 같은 패킷이 여러 번 발행된다. 공식 문서도 패킷 ID로 중복을 거르라고 한다.
- `map_reporting_enabled`(2.3.2+)는 위치를 공개 지도로 보내는 기능이라 끈다.
- 공개 브로커(mqtt.meshtastic.org)는 쓰지 않는다.
- protobuf 토픽을 직접 해석하려면 Meshtastic 스키마(GPL)를 서버에 포함해야 하는 문제가 있다(계획서 18.1).

## 4. 우리 상황에 대입

| 조건 | 우리 프로젝트 |
|---|---|
| 게이트웨이 수 | 1대(지휘차) |
| 메시지량 | 대원 단말기 2대 × 5초 주기 → 초당 1건 이하 |
| 게이트웨이 인터넷 | 브리지 노트북의 LTE 테더링 |
| 서버 | Spring Boot 단일 인스턴스(EC2) |
| 일정 | 짧음. 운영할 컴포넌트를 줄이는 게 유리 |

- 메시지가 초당 1건 이하라 헤더 크기·연결 비용 차이는 의미가 없다. HTTP의 단점(무거운 헤더)이 문제가 되지 않는다.
- 브로커를 두면 Mosquitto 설치, TLS 인증서, 계정·ACL, 모니터링이 추가된다.
- HTTP는 인증(Bearer 토큰), 레이트 리밋, 응답 본문으로 "accepted/duplicate" 결과 반환이 Spring 기본 기능으로 된다.
- CoAP은 UDP라 LTE 테더링·방화벽 환경에서 이점이 적고 Spring 생태계 지원이 약하다.

## 5. 결론

1. **브리지 → 서버: HTTPS POST**(계획서 9.5 B안). 서버는 항상 200 + 결과 본문, 401·400·503만 오류(계획서 9.5.1 200 정책).
2. 서버 → 지휘 화면: WebSocket(STOMP) 유지. 화면 쪽 유실은 seq + 스냅샷 재동기화(계획서 13장)로 처리.
3. MQTT로 바꾸는 조건: 게이트웨이 2대 이상, 브리지 PC 제거, 서버 → 게이트웨이 다운링크(명령 전송)가 필요할 때. 이때는 자체 Mosquitto + TLS + ACL, QoS 1, 서버 쪽 중복 제거.
4. 어느 쪽이든 서버 수신부는 `IngestPort` 같은 인터페이스 뒤에 두고 HTTP 어댑터/MQTT 어댑터를 바꿔 끼울 수 있게 만든다.

## 참고

- MQTT vs CoAP (EMQX): https://emqx.com/en/blog/mqtt-vs-coap
- MQTT vs CoAP (HiveMQ): https://www.hivemq.com/blog/mqtt-vs-coap-for-iot/
- ThingsBoard MQTT 프로토콜 설명: https://thingsboard.io/docs/pe/mqtt-broker/user-guide/mqtt-protocol/
- IETF 103 CoAP·MQTT·HTTP 성능 비교 발표: https://datatracker.ietf.org/meeting/103/materials/slides-103-maprg-evaluating-the-performance-of-coap-mqtt-and-http-in-vehicular-scenarios-jaime-jimenez-00.pdf
- Meshtastic MQTT 모듈 설정: https://meshtastic.org/docs/configuration/module/mqtt/
- Meshtastic MQTT 연동: https://meshtastic.org/docs/software/integrations/mqtt/
