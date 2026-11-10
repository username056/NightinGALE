# C33 UWB + Wi-Fi 공존

Portenta C33 한 대에서 UWB Shield 측거와 Wi-Fi 전송(UDP·TCP)을 함께 쓰기 위한 코어 패치와 라이브러리다(S15P31C101-572). 공식 코어에서는 함께 쓸 수 없다([`embedded/README.md`](../README.md)의 C15 시험 기록).

이 패치 위에서 Stella 짝과 측거하며 서버에 HTTPS로 보내는 것(34.5분, S15P31C101-583)과, UWB 측거·HTTPS 전송·BLE 수신을 한 보드에서 함께 하는 것(약 49분, S15P31C101-588)을 확인했다([`embedded/README.md`](../README.md) 「공존 패치 위에서 다시」, 「중계 C33: BLE 수신까지 같이」). 그래서 계획서의 앵커 A·B 기본 경로는 Wi-Fi HTTPS 직접 전송이다(계획서 C15, S15P31C101-591).

## 원인

- UWB 라이브러리가 `SPI1.begin()`을 부르면 Wi-Fi 칩(ESP32-C3) 드라이버가 쓰던 같은 SPI1 설정이 덮어써진다. 이후 Wi-Fi 전송은 조용히 버려지고 `endPacket()`은 계속 성공을 돌려준다. 그래서 판정은 보드 카운터가 아니라 PC 수신기로 한다.
- `WiFiUDP.endPacket()`이 전송 버퍼를 해제하지 않아 약 110개 뒤 송신이 멈춘다.
- `malloc` 잠금이 빈 함수이고, lwIP를 여러 태스크가 잠금 없이 쓴다.

## 구성

| 경로 | 내용 |
|---|---|
| `patches/0001` | ESPhost가 공용 `SPI1` 객체로 전송, SPI 보조 기능, lwIP 잠금 훅, FreeRTOS 힙 48 KB |
| `patches/0002`, `0003` | `WiFiUDP` 버퍼 누수, 생성자 초기화 |
| `patches/0004` | TCP 연결·쓰기와 DNS를 기다리는 동안 lwIP 잠금을 놓음 |
| `tools/apply_core_patch.sh` | 설치된 코어에 패치 적용·되돌리기(백업 생성) |
| `libraries/PortentaUWBWiFiCoex/` | 네트워크 태스크, 버스 중재, 송수신 큐, `malloc` 잠금, 멈춤 진단·워치독. 예제 `CoexAnchorUdp` |
| `tools/udp_rx_stats.py` | PC 수신기. 전달률과 공백(stall) 판정 |

원본은 포크 [`mongwan/arduinocore-renesas`](https://github.com/mongwan/arduinocore-renesas/tree/a5d3faf3d4a54dd2317e03cc017c8b7ad3e3fdd3/extras/uwb-wifi-coex) `uwb-wifi-coexist` 브랜치의 `a5d3faf` `extras/uwb-wifi-coex/`다. 재현 스케치(`SpiClobberRepro`, `ReproIssue12`), C33 태그(`CoexTag`), 다른 시험 도구, 시험 절차(`HARDWARE_TEST.md`), 바이너리 분석은 거기에 있다. 고칠 때는 포크를 먼저 고치고 이 폴더로 옮긴다. 포크와 다른 점은 둘이다.

- 패치 메시지에서 `Claude-Session` 줄을 뺐다. 패치 내용은 같다.
- `arduino_secrets.h`를 `arduino_secrets.example.h`로 바꿨다.

## 설치

[UWB 개발 환경](../README.md#uwb-개발-환경)을 먼저 마친다. 코어 1.6.0, PortentaUWBShield(GitHub ZIP과 `.a` 복사), ArduinoBLE이 있어야 한다. 아래는 이 펌웨어를 빌드하는 PC마다 한 번 한다. IDE를 닫고 Git Bash(macOS는 터미널)에서 리포 루트 기준으로 실행한다.

```bash
bash embedded/uwb_wifi_coex/tools/apply_core_patch.sh
```

`applied 0001`~`0004`가 나오면 된다. 다시 실행하면 `already applied`로 건너뛴다. 못 찾으면 `platform.txt`가 있는 코어 폴더를 인자로 준다. 되돌리기는 `--revert`다.

```bash
rm -rf ~/Documents/Arduino/libraries/PortentaUWBWiFiCoex
cp -R embedded/uwb_wifi_coex/libraries/PortentaUWBWiFiCoex ~/Documents/Arduino/libraries/
```

- 스케치북 위치는 IDE의 파일 > 기본 설정에서 확인한다. PowerShell `Copy-Item`은 대상이 있으면 그 안에 폴더를 하나 더 만들어 새 코드가 빌드에 안 들어간다.
- 패치는 설치된 코어를 바꾸므로 그 PC의 다른 C33 스케치도 패치된 코어로 빌드된다. 코어 본체(`cores/arduino`)와 `.a`는 건드리지 않고 동봉 라이브러리(ESPhost, SPI, lwIpWrapper, Arduino_FreeRTOS)만 고친다.
- 보드 패키지를 업데이트하면 새 폴더에 설치되므로 패치를 다시 적용한다. 1.6.0 이후 버전은 확인하지 않았다.
- 예제는 `arduino_secrets.example.h`를 `arduino_secrets.h`로 복사해 채운다. 커밋하지 않는다.
- 패치 후 첫 빌드는 IDE를 다시 열고 한다. arduino-cli는 `compile --clean`을 붙인다.

2026-11-04, 원본 코어 1.6.0에 적용·재실행·일부 적용 뒤 이어서 적용·되돌리기를 확인했고, 되돌린 결과는 원본과 같았다. 이 폴더의 라이브러리로 `CoexAnchorUdp`를 공식 툴체인에서 빌드했다(플래시 24%, RAM 24%).

## 쓰는 법

초기화 순서는 **Wi-Fi 연결 → `UWBWiFiCoex.begin()` → UWB 시작**이다. 전체 예는 [`CoexAnchorUdp`](libraries/PortentaUWBWiFiCoex/examples/CoexAnchorUdp/CoexAnchorUdp.ino)에 있다.

```cpp
void setup() {
  UWBWiFiCoex.printBootReport(Serial);   // 직전 실행이 어디서 멈췄는지 출력
  while (WiFi.begin(SSID, PASS) != WL_CONNECTED) delay(1000);
  UWBWiFiCoex.begin();
  UWB.registerRangingCallback(rangingHandler);
  UWB.begin();
  // 세션 생성, init(), start()
  UWBWiFiCoex.startWatchdog(2000);       // 멈추면 2초 뒤 자동 리셋
}

void rangingHandler(UWBRangingData& d) {
  UWBWiFiCoex.sendUdp(serverIp, 9000, line);   // 큐에 넣기만 한다. 128바이트 이하
}

void loop() {
  UWBWiFiCoex.loopTick();
  delay(50);                             // 반드시 주기적으로 쉰다
}
```

| 주제 | 규칙 |
|---|---|
| UWB 콜백 안 | `sendUdp()`만 쓴다. `WiFi.*`, `WiFiClient`, 직접 만든 `WiFiUDP`는 부르지 않는다 |
| `loop()` | UWB 메인 태스크와 같은 우선순위 4이고 시분할이 없다. 쉬지 않으면 UWB와 네트워크가 멈춘다 |
| TCP(HTTP) | UWB보다 낮은 우선순위 1의 별도 태스크에서 한다. `loop()`에서 연결하면 제한 시간(기본 10초) 동안 멈춰 워치독이 리셋한다. `WiFiClient`는 하나를 재사용하고 응답은 끝까지 읽는다 |
| UDP 소켓 | 별도 `WiFiUDP`는 되도록 만들지 않는다. lwIP UDP 소켓은 총 3개이고 DHCP·DNS·공존 라이브러리가 하나씩 쓴다 |
| 큐 | 송신 8칸, 128바이트. `sendUdp()`가 `false`면 큐가 찬 것이다. 수신은 `udpLocalPort`, `udpRxQueueDepth` 설정 후 `receiveUdp()` |
| 워치독 | 최대 약 2600 ms. 다음 부팅의 `[coex-boot]` 줄이 멈춘 위치를 알려 준다 |
| 상태 | `printStats()`의 `err`, `drop`, `timeout`이 0이고 `heap_min`이 줄지 않으면 정상이다 |
| SPI1 | 다른 장치를 붙이지 않는다. 중재는 UWB 실드 CS(D48)만 본다 |
| 안테나 | Wi-Fi를 켜기 전에 W.FL 안테나를 끼운다 |
| 업로드 | `loopTick()`을 부르는 스케치는 그냥 올리면 된다. 멈춰서 USB가 응답하지 않을 때만 리셋 버튼을 두 번 누른다 |

컴파일 때 나오는 「라이브러리 WDT가 renesas 아키텍처에서 실행되며」 경고는 무시한다.

## 시험 결과

2026-11-04, 사무실 Windows PC와 공식 툴체인, C33 + UWB Shield 1~2대, 패치 코어로 확인했다. 태그는 C33(`CoexTag`)이고 세션 설정은 예제 그대로다. 원본 로그 중 G2·G3는 [`data/uwb/coex/`](../../data/uwb/coex/)에 있다.

| 시험 | 구성 | 결과 |
|---|---|---|
| 원인 단독 증명 | 1대, UWB 없이 `SPI1.begin()`만, 60초. 빌드 옵션 하나로 비교 | 수정 끔: 23개 수신 뒤 끊김, 보드는 계속 성공으로 보고. 수정 켬: 299/300 |
| G2 | 2대, 600초 | UDP 2923/2923, 공백 0회, 버스 timeout 0, 드롭 0 |
| G3 | 2대, 1800초 | UDP 8652/8653(99.99%), 버스 timeout 0, 드롭 0, 리셋 0, `heap_min` 20328 고정. **수신기 판정은 `stall FAIL`**(2초 넘는 공백 2회, 최대 2.58초). 아래 설명 참고 |
| 측거 영향 | 2대, Wi-Fi 끔 약 2분 / 켬(G2) 약 11분 | 성공 598/654(91.4%) / 3216/3329(96.6%). 측거 주기는 켠 쪽에서 초당 5회. 저하는 보이지 않았지만 기준선이 짧고 보드 거리를 통제하지 않았다 |
| 수신(PC → 보드) | 1대, 초당 10개 300초 / 초당 50개 120초 | 3000/3000, 6000/6000 |
| TCP, 패치 0004 전 | 1대, 1초마다 새 연결로 HTTP POST, 300초 | 수신 326/326. 보드 `conn_fail=20`. 연결 실패 때 네트워크 태스크가 최대 3.0초 멈춰 UDP 드롭 159 |
| TCP, 패치 0004 후 | 1대, 시험 중 서버를 꺼 둔 구간 포함, 300초 | UDP 1501/1501, 드롭 0, 네트워크 태스크 최대 정지 11.3 ms. 보드 `ok=262 conn_fail=46 resp_fail=1` |
| 1:N | 앵커 1, 멀티캐스트 태그 1, 60초 | 305/305 |

G3의 공백 2회는 수신기 시각 약 920초와 1760초 이전에 생겼다. 예제 앵커는 status 0만 보내는데, 태그 기록에서 실패 365건 중 356건이 `0x1B`(보드가 아주 가까움)이고 5초에 15건씩 몰린 구간도 있다. 약 2.6초 공백은 측정 13번(200 ms 간격)이 연달아 `0x1B`일 때와 맞아, 전송 문제가 아니라 보낼 측정이 없었던 것으로 본다. 두 로그의 시각을 1:1로 맞춰 확인하지는 않았고, 보드를 멀리 두고 다시 돌리지도 않았다.

## UWB 라이브러리 우회 (PortentaUWBShield 1.0.2)

Wi-Fi와 상관없이 C33에서 필요하다. 태그가 Stella이면 StellaUWB를 쓰므로 같은 조치가 필요한지 따로 확인한다.

**상대 주소.** `UWBRangingController`·`UWBRangingControlee` 생성자는 주소 복사본의 포인터를 저장해, `init()` 때 사라진 스택 메모리를 읽는다. 세션이 거부되거나(reason `0x8D`, `0x35`) 상대가 응답하지 않는다. 생성자에는 지역 주소를 주고, 그다음 정적 객체로 다시 등록한다. 정적 객체를 생성자에 바로 넘기면 실패했는데 원인은 모른다.

```cpp
UWBMacAddress peerArg(UWBMacAddress::Size::SHORT, dst);
static UWBMacAddress peerKeep(UWBMacAddress::Size::SHORT, dst);
static UWBRangingController session(0x11223344, srcAddr, peerArg);
session.appParams.destinationMacAddr(peerKeep);
```

**1:N.** `UWBRangingOneToMany`는 앵커를 멀티캐스트로 두지만 `UWBRangingControlee`는 늘 유니캐스트다. C33 태그는 `init()` 전에 `session.rangingParams.multiNodeMode(uwb::MultiNodeMode::MULTICAST);`를 부른다.

**`0x1B`.** 측정은 성공했고 거리가 음수라는 뜻이다. 5 cm 이내에서 275건 전부 `0x1B`, 50 cm에서 275건 전부 정상이었다. 시험할 때는 보드를 50 cm 이상 떨어뜨린다. 응용에서 「아주 가까움」으로 처리할지는 정해야 한다.

## 아직 확인하지 않은 것

2026-11-04·05에 확인한 것은 아래 항목에서 뺐다. 자세한 결과는 [`embedded/README.md`](../README.md)에 있다.

| 항목 | 확인한 것 | 남은 것 |
|---|---|---|
| HTTPS | Stella 짝과 측거하며 서버(FD-01)에 1초마다 POST, 34.5분 실패 0, Nginx 재연결(약 17분마다) 2번도 실패 0. 남은 힙 약 12 KB(HTTPS 태스크 스택 8 KB) (S15P31C101-583) | 실제 앵커 측정 형식으로 보내기(S15P31C101-497) |
| UWB + Wi-Fi + BLE | 중계 C33이 측거·HTTPS 전송·BLE 수신(200 ms마다 10바이트)을 약 49분 함께 함. 재연결 2번, BLE 유실 0, 버스 timeout 0, 남은 힙 11336 (S15P31C101-588) | BLE 끊긴 뒤 재연결, 폰 측거용 BLE(NUS)와 함께 열기 |

- **Stella 태그와 실제 세션 설정.** 위 시험은 Stella 짝 하나와 예제 세션 설정(1:1)이었다. C33 앵커와 Stella 태그 여러 대, 실제 채널·주기·슬롯·STS로 30분 이상은 아직이다.
- **UWB 시작 실패.** 588에서 처음 빌드는 부팅마다 `could not set app params: 2`로 UWB 시작에 실패했다. 칩에 자기 주소가 `51 07 00…`(8바이트 모드)으로 나갔다. 소스 없는 `libUWBShieldApi.a` 내부 문제로 의심하며 원인은 확정하지 못했다. 코드를 바꿀 때마다 `[UWB] init 0x0`을 확인한다.
- **Wi-Fi 재연결.** 라이브러리와 예제에 없다. 공유기를 껐다 켜는 시험도 하지 않았다.
- **업스트림 이슈.** 초안은 포크 `analysis/`에 있고 등록하지 않았다.
