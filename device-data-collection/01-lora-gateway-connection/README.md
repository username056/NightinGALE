# LoRa 게이트웨이 → 서버 연결 방식 조사

Jira: S15P31C101-89

지휘차의 XIAO ESP32S3 + Wio-SX1262(Meshtastic 펌웨어)가 LoRa로 받은 패킷을 관제 서버까지 보내는 방법을 비교한다.

## 1. 선택지

| 방식 | 경로 | 게이트웨이에 필요한 것 | 서버가 받는 형태 |
|---|---|---|---|
| A. USB + Meshtastic API | XIAO --USB--> 브리지(Python `meshtastic` 라이브러리) --HTTPS--> 서버 | USB 케이블, 브리지 PC | 브리지가 만든 JSON |
| B. UART 텍스트 줄 | XIAO 시리얼 모듈(TEXTMSG/LOGTEXT) --UART--> USB-UART 어댑터 --> 브리지 --HTTPS--> 서버 | 시리얼 모듈 설정, 어댑터 | 브리지가 만든 JSON |
| C. Wi-Fi + MQTT | XIAO --Wi-Fi--> MQTT 브로커 --> 서버 구독 | Wi-Fi(LTE 핫스팟), 브로커 | Meshtastic protobuf 또는 JSON |
| D. Wi-Fi + 기기 HTTP/TCP API | 브리지가 XIAO의 HTTP API·TCP(4403)에 접속해 끌어옴 | Wi-Fi, 같은 네트워크의 브리지 | 브리지가 만든 JSON |

Meshtastic 펌웨어에는 "받은 패킷을 임의 URL로 POST"하는 기능이 없다. 그래서 HTTP로 서버에 넣으려면 중간에 브리지 프로그램이 반드시 있다.

## 2. 각 방식 정리

### A. USB + Meshtastic Python 라이브러리 (추천)

- Meshtastic 노드의 USB 포트는 기본적으로 앱·CLI가 쓰는 클라이언트 API(protobuf)를 말한다. 텍스트 줄이 바로 나오지 않는다(실기 확인 필요).
- Python 라이브러리 `meshtastic`이 이 API를 감싸 준다. 수신은 pubsub 콜백으로 받는다.

```python
import meshtastic.serial_interface
from pubsub import pub

def on_text(packet, interface):
    text = packet["decoded"]["text"]       # "IK1:..." 줄
    snr  = packet.get("rxSnr")
    rssi = packet.get("rxRssi")             # 필드명 실기 확인 필요
    node = packet["from"]
    pkt_id = packet.get("id")               # Meshtastic 패킷 ID (중복 판정 보조)
    # → POST /api/ingest/lora

pub.subscribe(on_text, "meshtastic.receive.text")
iface = meshtastic.serial_interface.SerialInterface("COM5")
```

- 장점: RSSI·SNR·홉 수·패킷 ID를 같이 얻는다. 계획서 9.5 JSON의 `rssi`, `snr`을 채울 수 있다. 배선 추가 없음.
- 단점: 브리지 PC에 Python 런타임이 필요하다. 라이브러리 버전과 펌웨어 버전을 맞춰야 한다.

### B. 시리얼 모듈 UART 텍스트 줄

- 시리얼 모듈 모드: SIMPLE(바이트 그대로, `serial` 채널), PROTO(클라이언트 API), TEXTMSG(들어온 문자열을 기본 채널 문자로 송신), LOG/LOGTEXT(송수신 패킷을 로그 한 줄로 출력) 등. 기본 보레이트 38400.
- TEXTMSG 수신 출력 형식은 `<ShortName>: <text>`. 보낸 노드는 짧은 이름으로만 구분되고 RSSI·SNR이 없다.
- 대원 단말기 쪽(C33 → XIAO #1) **송신**에는 TEXTMSG가 맞다. 게이트웨이 **수신**에는 정보가 적어 A보다 불리하다.
- 시리얼 모듈 핀은 보드마다 다르다. XIAO는 GPS 핀(43/44)을 쓰는 변형이라 GPS를 Not Present로 둬야 한다(계획서 8.3, 확인 필요).
- 펌웨어 2.5.x 일부에서 "메시로 받은 메시지가 시리얼로 안 나오는" 버그 보고가 있었다(firmware issue #5191). 쓰는 버전에서 확인한다.

### C. Wi-Fi + MQTT

- 게이트웨이 노드가 직접 브로커에 붙어 메시 패킷을 올린다(uplink). 토픽: `msh/<지역>/2/e/<채널>/<노드ID>`(protobuf), JSON을 켜면 `msh/<지역>/2/json/<채널>/<노드ID>`.
- 브리지 PC가 필요 없지만 지휘차에 Wi-Fi(LTE 핫스팟)가 있어야 하고, 브로커를 우리가 운영해야 한다. 자세한 비교는 02 문서.

### D. Wi-Fi 기기 API

- ESP32 Meshtastic 노드는 Wi-Fi에 붙으면 HTTP API와 TCP API(포트 4403)를 연다. Python 라이브러리 `TCPInterface`로 A와 같은 코드로 받을 수 있다.
- USB 케이블이 없어도 되지만, 결국 브리지 PC가 같은 네트워크에 있어야 하므로 A보다 나은 점이 적다.

## 3. 비교

| 기준 | A. USB+API | B. UART 줄 | C. MQTT | D. Wi-Fi API |
|---|---|---|---|---|
| 추가 하드웨어 | 없음 | USB-UART 어댑터 | 없음 | 없음 |
| 인터넷 필요 위치 | 브리지 PC | 브리지 PC | 게이트웨이 | 브리지 PC |
| RSSI·SNR·패킷 ID | 있음 | 없음 | 있음 | 있음 |
| 연결 끊김 대응 | 브리지 큐·재시도 | 브리지 큐·재시도 | 펌웨어에 맡김(확인 필요) | 브리지 큐·재시도 |
| 모의 게이트웨이 대체 | 쉬움(`--mock`) | 쉬움 | 브로커에 직접 발행 | 쉬움 |
| 구현량 | 작음 | 작음 | 브로커 운영 + 구독 | 작음 |

## 4. 결론 (계획서 D-10 B안과 맞춤)

1. 기본은 **A**: 게이트웨이 USB → 브리지(Python `meshtastic`) → `POST /api/ingest/lora`.
   - 계획서 9.5 B안은 "USB 시리얼로 줄을 넘긴다"고 적혀 있다. USB에는 텍스트 줄이 아니라 API가 나올 가능성이 높으므로, 브리지가 라이브러리로 받는 것으로 문구를 고치는 것을 제안한다.
2. 브리지는 503·네트워크 오류에만 지수 백오프 재시도, 메모리 큐 1000줄(계획서 9.5.1). 서버가 중복에 안전하므로 재전송해도 된다(03 문서).
3. 브리지 `--record`로 받은 원본을 JSONL로 남겨 리플레이 테스트에 쓴다.
4. 게이트웨이가 2대 이상 필요해지거나 브리지 PC를 없애야 하면 C(MQTT)로 옮긴다.

## 확인 필요

- [ ] 게이트웨이 XIAO USB를 PC에 꽂고 `meshtastic --info`가 되는지(= USB가 API 모드인지)
- [ ] 수신 패킷 딕셔너리의 RSSI 필드명(`rxRssi`) 실제 출력
- [ ] 사용 펌웨어 버전에서 TEXTMSG 송신 → 게이트웨이 수신이 되는지(issue #5191)

## 참고

- Meshtastic Serial Module: https://meshtastic.org/docs/configuration/module/serial/
- Meshtastic Python API: https://python.meshtastic.org/
- Meshtastic MQTT 연동: https://meshtastic.org/docs/software/integrations/mqtt/
- 시리얼 출력 버그 보고: https://github.com/meshtastic/firmware/issues/5191
