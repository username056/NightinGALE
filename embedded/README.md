# embedded

아두이노 코드 (UWB, mmWave, LoRa, BLE 센서)

## 폴더

| 폴더 | 내용 |
|---|---|
| uwb/stella_tag_phone | 스텔라를 간호사 폰(Android 16, android.ranging)과 측거시키는 최소 스케치. 채널 9, 240 ms, 슬롯 6, 정적 STS, 호핑, IDLE 시 재시작 |
| uwb/stella_two_phones | 스텔라 한 대가 폰 두 대와 동시에 측거되는지 확인하는 스케치(세션 2개, 프리앰블 10·11) |
| uwb/stella_tag_ble | **환자 태그 기본 스케치.** BLE(NUS, 이름 NG-TAG-3333)로 대기하다가 간호사 폰이 연결해 주소·세션을 보내면 그때 UWB 대답 세션을 연다. 폰 주소를 코드에 적지 않아도 되고, 폰이 없을 땐 UWB를 안 켜 전력을 아낀다 |
| uwb/positioning | 앵커 3개 2차원 위치 추정식 검증 스크립트(Python) |
| uwb_fall_3anchor | 앵커 3개(C33 A·B, Stella C) + 태그 1개로 낙상(가속도 BLE)과 UWB 거리 3개를 함께 서버로 보내는 펌웨어. 앵커 A 가 낙상 게이트웨이, 앵커 B 가 C 거리를 BLE 로 받아 중계. [README](uwb_fall_3anchor/README.md) |
| uwb_wifi_coex | C33에서 UWB 측거와 Wi-Fi를 함께 쓰기 위한 코어 패치·라이브러리·수신기와 [설치·사용법](uwb_wifi_coex/README.md) |

## UWB 개발 환경

Portenta C33 + UWB Shield(앵커 A·B)와 Arduino Stella(앵커 C, 환자 태그)의 펌웨어를 빌드하기 위한 환경이다(S15P31C101-305, [UWB 계획서](../docs/계획서/개발_계획서_UWB_위치추적.md) U1). 보드별 사양과 역할은 [부품 소개](../docs/부품/부품_소개.md)를 따른다.

설치 방법의 기준은 데이터시트가 아니라 Arduino 공식 **사용자 매뉴얼**이다. 데이터시트에는 라이브러리 이름이나 설치 방법이 없다.

- [Portenta UWB Shield User Manual](https://docs.arduino.cc/tutorials/portenta-uwb-shield/user-manual/) 「Board Libraries > Installing the Libraries」
- [Stella User Manual](https://docs.arduino.cc/tutorials/stella/user-manual/)
- [Portenta C33 User Manual](https://docs.arduino.cc/tutorials/portenta-c33/user-manual/)

### 확인한 버전

Windows 11에서 2026-10-27에 설치하고 예제 컴파일까지 확인했다. Ubuntu는 확인하지 않았다.

| 항목 | 버전 | 설치 방법 | 비고 |
|---|---|---|---|
| Arduino IDE | 2.3.10 | [arduino.cc/en/software](https://www.arduino.cc/en/software) | Stella 매뉴얼 기준 2.0 이상 |
| Arduino Renesas Portenta Boards | 1.6.0 | Boards Manager | `arduino:renesas_portenta`. Portenta C33 |
| Arduino Mbed OS Stella Boards | 4.6.0 | Boards Manager | `arduino:mbed_stella`. Arduino Stella |
| PortentaUWBShield | 1.0.2 | GitHub ZIP | [Truesense-it/PortentaUWBShield](https://github.com/Truesense-it/PortentaUWBShield) `087c689`. **수정 필요**(아래 「패키징 문제 우회」) |
| StellaUWB | 1.0.3 | GitHub ZIP | [Truesense-it/StellaUWB](https://github.com/Truesense-it/StellaUWB) `9e5792a` |
| ArduinoBLE | 2.1.0 | GitHub ZIP 또는 Library Manager | [arduino-libraries/ArduinoBLE](https://github.com/arduino-libraries/ArduinoBLE) `281377b`(태그 2.1.0) |

Truesense 두 라이브러리는 GitHub 릴리스·태그가 없어 ZIP을 받으면 그 시점의 기본 브랜치가 들어온다. 위 커밋과 다르게 받았으면 `library.properties`의 `version`과 커밋을 이 표에 갱신한다.

### 설치 순서

#### 1. Arduino IDE

[arduino.cc/en/software](https://www.arduino.cc/en/software)에서 「Windows Win 10 or newer (64-bit)」를 받아 설치한다. 「현재 사용자만」으로 설치하면 관리자 권한이 없어도 된다. 처음 실행하면 AVR 코어와 기본 라이브러리가 자동으로 설치되는데, 이 프로젝트에서는 쓰지 않는다.

#### 2. 보드 코어

Tools > Board > Boards Manager에서 설치한다.

| 검색어 | 설치할 코어 |
|---|---|
| `portenta` | Arduino Renesas Portenta Boards |
| `stella` | Arduino Mbed OS Stella Boards |

설치 중 Windows 장치 소프트웨어 설치 창이 뜨면 모두 허용한다. C33 업로드 드라이버(`renesas.inf`)와 시리얼 드라이버가 이때 설치된다. 설치 여부는 PowerShell에서 확인할 수 있다.

```powershell
pnputil /enum-drivers | Select-String renesas.inf
```

#### 3. 라이브러리

PortentaUWBShield·StellaUWB는 **Library Manager에 없다.** 매뉴얼대로 GitHub ZIP으로 설치한다.

| 라이브러리 | 저장소 |
|---|---|
| PortentaUWBShield | https://github.com/Truesense-it/PortentaUWBShield |
| StellaUWB | https://github.com/Truesense-it/StellaUWB |
| ArduinoBLE | https://github.com/arduino-libraries/ArduinoBLE |

1. 각 저장소에서 Code > Download ZIP
2. Sketch > Include Library > Add .ZIP Library... 로 ZIP 선택
3. ArduinoBLE도 같은 방법으로 설치하거나, Library Manager에서 `ArduinoBLE`(by Arduino)를 설치한다. Library Manager에서 찾을 때는 Type을 All로 둔다

설치 위치는 `Documents\Arduino\libraries\`이다. ZIP 설치는 의존 라이브러리를 자동으로 깔지 않으므로 ArduinoBLE을 빠뜨리지 않는다.

#### 4. 패키징 문제 우회 (PortentaUWBShield 1.0.2)

그대로 두면 C33 예제가 링크 단계에서 실패한다.

```
Precompiled library in ".../PortentaUWBShield/src/cortex-m33/-mfpu=fpv5-sp-d16--mfloat-abi=hard" not found
Precompiled library in ".../PortentaUWBShield/src/cortex-m33" not found
undefined reference to `UWBHAL...'
```

원인: 코어 1.6.0은 미리 컴파일된 라이브러리를 `src/cortex-m33/-mfpu=fpv5-sp-d16--mfloat-abi=hard/` 또는 `src/cortex-m33/`에서 찾는데, 라이브러리는 `src/cortex-m33/fpv5-sp-d16-hard/`에만 `.a`를 넣어 두었다. StellaUWB는 `src/cortex-m4/`에도 `.a`가 있어 문제가 없다.

해결: `.a`를 한 단계 위로 복사한다(원본은 그대로 둔다). [이슈 #13](https://github.com/Truesense-it/PortentaUWBShield/issues/13)의 방법이고, 같은 수정이 [PR #14](https://github.com/Truesense-it/PortentaUWBShield/pull/14)로 올라와 있지만 아직 병합되지 않았다.

```powershell
$lib = "$env:USERPROFILE\Documents\Arduino\libraries\PortentaUWBShield\src\cortex-m33"
Copy-Item "$lib\fpv5-sp-d16-hard\libUWBShieldApi.a" $lib
```

라이브러리를 다시 설치하면 이 복사도 다시 해야 한다. PR #14가 병합된 버전을 받았으면 필요 없다.

#### 5. 컴파일 확인

보드를 잘못 고르면 컴파일되지 않는다.

| 대상 | Tools > Board | FQBN |
|---|---|---|
| C33 + Shield | Arduino Renesas Portenta Boards > Portenta C33 | `arduino:renesas_portenta:portenta_c33` |
| Stella | Arduino Mbed OS Stella Boards > Arduino Stella | `arduino:mbed_stella:stella` |

File > Examples > PortentaUWBShield / StellaUWB의 예제를 Verify한다. IDE에 들어 있는 `arduino-cli`로도 같은 확인을 할 수 있다(PowerShell).

```powershell
$cli = "$env:LOCALAPPDATA\Programs\Arduino IDE\resources\app\lib\backend\resources\arduino-cli.exe"
$cfg = "$env:USERPROFILE\.arduinoIDE\arduino-cli.yaml"
$libs = "$env:USERPROFILE\Documents\Arduino\libraries"
& $cli --config-file $cfg compile -b arduino:renesas_portenta:portenta_c33 "$libs\PortentaUWBShield\examples\UWB_RangingControlee"
& $cli --config-file $cfg compile -b arduino:mbed_stella:stella "$libs\StellaUWB\examples\UWB_Tracker"
```

2026-10-27 결과(컴파일만 확인, 업로드 전):

| 보드 | 예제 | 플래시 사용 |
|---|---|---|
| C33 | `UWB_RangingControlee`, `UWB_RangingController`, `UWB_OneToMany` | 20% |
| C33 | `NearbyDemo` | 21% |
| Stella | `UWB_Tracker`, `UWB_RangingControlee`, `UWB_MulticastResponder`, `UWB_OneToMany` | 54% |
| Stella | `NearbyDemo` | 55% |

### 업로드와 1:1 측거 확인

2026-10-29, Windows 11에서 Portenta C33 + UWB Shield 두 대로 먼저 확인하고, 이어서 Shield ↔ Stella 짝을 확인했다(S15P31C101-306).

| 짝 | Controller (MAC 0x1111) | Controlee (MAC 0x2222) | 결과 |
|---|---|---|---|
| C33 ↔ C33 | [`uwb_twr/c33_controller`](uwb_twr/c33_controller/c33_controller.ino) | [`uwb_twr/c33_controlee`](uwb_twr/c33_controlee/c33_controlee.ino) | 양쪽 거리 출력 |
| Shield ↔ Stella (계획서 U2 구성) | [`uwb_twr/c33_controller`](uwb_twr/c33_controller/c33_controller.ino) | [`uwb_twr/stella_controlee`](uwb_twr/stella_controlee/stella_controlee.ino) | 양쪽 거리 출력 |

세션 ID는 모두 `0x11223344`이다. 아래는 C33 ↔ C33에서 원인을 좁힌 과정이다.

| 단계 | 결과 |
|---|---|
| USB 연결 | 충전 전용 USB-C 케이블이면 LED(빨·초·파 순환, 출고 시 스케치)는 켜지지만 PC에 장치가 안 잡힌다. 데이터 케이블로 바꾸면 `USB 직렬 장치(COMn)`로 잡힌다 |
| `Serial.println` 스케치 | 업로드, 115200 baud 출력 정상 |
| 공식 `UWB_RangingController`·`UWB_RangingControlee` | 업로드는 되지만 Controller 세션 시작 실패(아래 로그). 거리값 없음 |
| [`uwb_twr/c33_controller`](uwb_twr/c33_controller/c33_controller.ino)·[`uwb_twr/c33_controlee`](uwb_twr/c33_controlee/c33_controlee.ino) | `[START] Status: 0x0`, `Status: 0` 거리값이 연속 출력. 1:1 측거 성공 |

공식 예제의 Controller 로그. `init()`은 0, `start()`는 2를 돌려준다.

```
APP     :ERROR:UWBD IO GPIO Pin not supported 6
APP     :ERROR:UWBD IO GPIO Pin not supported 6
HALUCI  :INFO :FW Download done.
...
No handler for notification type: 9
UWBAPI  :ERROR:UwbApi_StartRangingSession: waitforNotification for event 162 Failed
APP     :ERROR:uwb_bus_io_irq_wait: phOsalUwb_ConsumeSemaphore_WithTimeout failed
```

`uwb_twr/`의 두 스케치는 [이슈 #5 댓글](https://github.com/Truesense-it/PortentaUWBShield/issues/5#issuecomment-6439233572)의 코드를 그대로 옮긴 것이다. 공식 예제와 다른 점은 시작 후 2초 대기, 세션 객체 `static`, `UWB_RX_LEVEL` 상세 로그, `init()` 뒤 500ms 대기, `init()`·`start()` 반환값 출력이다. 이 중 어느 것이 효과를 냈는지는 하나씩 바꿔 보지 않아 모른다. `GPIO Pin not supported 6`는 성공한 경우에도 나오는지 확인하지 않았다.

성공 시 출력 예. 두 보드를 대략 1m 떨어뜨렸고 줄자로 재지는 않았다. 이후 100·106·110·122도 나왔다.

```
[RANGING] Type: 1 | Measurement: 1
[MEASUREMENT] Status: 0 | Distance raw: 97
[OK] Distance: 97 cm
```

Shield ↔ Stella에서는 같은 시각에 Shield `72`, Stella `69`~`80`이 나왔다(거리는 재지 않음). Shield 상세 로그의 Ranging Data Notification에서 상대 주소 `2222`를 확인했다. 같은 패킷의 `C8000000`은 측거 주기 200ms로 보인다(필드 위치는 미확인).

Stella 스케치는 공식 `StellaUWB/UWB_Tracker`에서 세션 생성만 예제 주석에 적힌 RESPONDER/CONTROLEE 형태(`UWBTracker(0x11223344, dstAddr, srcAddr, uwb::DeviceRole::RESPONDER, uwb::DeviceType::CONTROLEE)`)로 바꾼 것이다. 원본 예제의 변수 이름과 주석은 Controller 기준이라 `dstAddr`(0x2222)가 이 보드의 주소가 된다. 공식 `StellaUWB/UWB_RangingControlee`로는 시험하지 않았다.

`cm`는 스케치가 붙인 글자이고 라이브러리가 알려준 단위가 아니다. 단위는 아래 「Shield ↔ Stella 거리 실측」에서 줄자로 재어 cm로 확인했다(계획서 C1).

원인(2026-11-03 라이브러리 소스로 확인, S15P31C101-580): 공식 Controller 예제의 SET_APP_CONFIG 패킷(`UWB_RX_LEVEL` 로그)에서 상대 주소가 `0x2222` 2바이트가 아니라 8바이트(`51 07 00 …`)로 나갔다. `UWBAppParamList::destinationMacAddr`이 주소 바이트를 복사하지 않고 생성자 인자의 포인터를 저장해, `init()` 때 사라진 스택 메모리를 읽는다. 우회는 [`uwb_wifi_coex`](uwb_wifi_coex/README.md#uwb-라이브러리-우회-portentauwbshield-102)에 있다. 이 상태에서 `RANGE_START`는 성공 응답 뒤 곧바로 `SESSION_STATUS_NTF`(상태 IDLE, 이유 `0x8D`)로 끝났다. 이 측정은 상대 보드 없이 한 것이다.

### C33 UWB 측거 중 Wi-Fi 송신 시험 (계획서 C15)

2026-10-29~30, Portenta C33 + UWB Shield(Controller) ↔ Stella(`uwb_twr/stella_controlee`)로 확인했다(S15P31C101-429). 시험 스케치는 [`uwb_wifi_coexist`](uwb_wifi_coexist/uwb_wifi_coexist.ino)이고, UWB 세션은 `uwb_twr/c33_controller`와 같다. 1초마다 `[STAT]`(측거 콜백 수 `cb`, 성공 수 `ok`, `WiFi.status()`, UDP 송신 결과)을 찍고, 200ms마다 PC의 [`udp_receiver.py`](uwb_wifi_coexist/udp_receiver.py)로 UDP를 보낸다. Wi-Fi 정보는 `arduino_secrets.example.h`를 `arduino_secrets.h`로 복사해 채운다.

| 순서 | 결과 |
|---|---|
| UWB만 (C에서 Wi-Fi가 실패한 뒤 구간) | 약 100초 동안 매초 `cb=5 ok=5`. 1분에 한두 번 실패(상태 `0x21`) |
| B: UWB 세션 시작 → 10초 뒤 Wi-Fi 연결 | `WiFi.begin()` 직후 UWB 쪽에 `uwb_uwbs_tml_data_rx failed`, `uwb_bus_io_irq_wait` 오류가 이어지고 이후 `cb=0`(측거 정지). Wi-Fi는 약 52초 뒤 `status=6`(DISCONNECTED)으로 실패. 핫스팟에는 잠깐 붙었다가 끊겼다. 안테나를 끼운 상태 1회, 안테나가 빠진 상태 2회 모두 Wi-Fi 시작과 함께 측거가 멈췄다 |
| C: Wi-Fi 연결 → UWB 세션 시작 | 그때는 시험 장소(보안 사업장)에서 C33이 붙을 수 있는 2.4GHz WPA2-Personal 네트워크를 쓰지 못했다. 11/03 캠퍼스 `SSAFY`로 다시 시험했고, UWB를 켠 뒤 첫 전송에서 C33이 멈췄다(아래 「C33 → 서버 HTTPS 전송 시험」) |

결론: **공식 코어에서는 UWB 측거 중에 C33 내장 Wi-Fi를 쓸 수 없다**(패치 코어는 아래 「패치 코어로 UWB + Wi-Fi 재시험」). 제조사 답변([이슈 #12](https://github.com/Truesense-it/PortentaUWBShield/issues/12), UWB Shield와 Wi-Fi 모듈이 같은 SPI 버스를 공유)과 같다. 11/03 Wi-Fi를 먼저 연결하는 순서(C)와 B를 다시 시험해 두 순서 모두 안 되는 것을 확인했다. 앵커 A·B의 서버 전달은 Wi-Fi를 전제로 하지 않는다.

시험 중 확인한 것:

- **W.FL 안테나가 빠져 있으면** `ScanNetworks` 예제에서 MAC 주소는 읽히지만 네트워크가 0개로 나온다. 안테나를 끼우면 15~20개가 잡힌다. 안테나 없이 Wi-Fi·BLE를 켜면 모듈이 손상될 수 있으니 먼저 확인한다.
- **C33은 2.4GHz·WPA2-Personal만 연결된다.** 캠퍼스 `SSAFY`는 5GHz(채널 36)라 스캔에 나오지 않고, `WPA2 Enterprise` 네트워크는 `WiFi.begin(ssid, pass)`로 붙을 수 없다. 아이폰 핫스팟은 「호환성 최대화」를 켜야 2.4GHz로 잡힌다.
- **`WiFi.status()` 값**: 2 = SCAN_COMPLETED(검색만 하고 연결 못 함), 4 = CONNECT_FAILED, 6 = DISCONNECTED (코어 `lwIpWrapper/src/CNetIf.h`).
- **측거 상태 `0x21`**(거리 `0xFFFF`)은 상대 응답 없음(RX timeout)이다. 콜백은 5Hz로 오는데 `ok=0`이 계속되면 Stella가 멈춘 것이다. Stella를 리셋하거나 다시 업로드하면 돌아온다.
- **측거 상태 `0x1B`**는 측정 성공, 거리 음수다. 보드가 아주 가까우면 나온다(5 cm 이내 275건 전부, 50 cm에서는 0건. C33 ↔ C33, S15P31C101-580).

### C33 UWB 측거 중 BLE 송신 시험 (계획서 C15 후속)

C33의 Wi-Fi와 BLE는 같은 ESP32-C3 모듈이 처리하지만 MCU와 붙는 방식이 다르다. Wi-Fi는 SPI라 UWB Shield와 버스를 공유하고, BLE는 UART(`Serial5`, 921600bps HCI, ArduinoBLE `src/utility/HCIUartTransport.cpp`)를 쓴다. 공식 `PortentaUWBShield/NearbyDemo`도 BLE 연결을 유지한 채 UWB 측거를 한다.

2026-10-30, 위 Wi-Fi 시험과 같은 구성으로 확인했다(S15P31C101-477). 시험 스케치는 [`uwb_ble_coexist`](uwb_ble_coexist/uwb_ble_coexist.ino)이다. BLE 이름은 `C33-UWB-TEST`이고, 폰 측거용 NUS(`6E400001…`)와 섞이지 않게 별도 서비스 `7c1a0001-…`을 쓴다. 연결되면 200ms마다 15바이트 Notify(순번, 보드 시각, 누적 콜백·성공 수, 마지막 거리)를 보낸다. 노트북에서는 [`ble_receiver.py`](uwb_ble_coexist/ble_receiver.py)(`pip install bleak`)로 받는다.

| 순서 | BLE 연결 구간 | UWB 측거 | BLE 수신 |
|---|---|---|---|
| B: UWB 세션 시작 → 10초 뒤 BLE 시작 | 약 115초 | 콜백 575회(초당 5.0), 성공 575회(100%) | 600/600, 누락 0, 1초 이상 끊김 없음 |
| C: BLE 시작 → UWB 세션 시작 | 약 115초 | 콜백 575회(초당 5.0), 성공 575회(100%) | 600/600, 누락 0, 1초 이상 끊김 없음 |

두 순서 모두 C33 `[STAT]`은 매초 `ble=1 cb=5 ok=5 notify_ok=5 notify_fail=0`이었다. 두 보드는 약 1m 떨어뜨렸고 거리값은 대부분 80~100이었다(줄자로 재지 않음).

결론: **C33은 UWB 측거를 유지하면서 BLE로 데이터를 보낼 수 있다.** 앵커 A·B는 BLE → 브리지 노트북 → 서버로 보내고, USB 시리얼 브리지를 예비 경로로 둔다(계획서 3.3·4.6·10절 C15 갱신).

아직 확인하지 않은 것:

- 1:1 세션 하나만 시험했다. 태그·폰과 여러 세션을 동시에 돌릴 때(U5)와 앵커 3개가 한 노트북에 동시 연결될 때는 따로 확인한다.
- 폰 측거용 BLE(NUS, `NearbySession`)와 이 데이터 서비스를 한 앵커에서 함께 열 때의 동작.
- 노트북과 앵커 사이 거리·가림에 따른 BLE 끊김과 재연결. 수신기는 아직 재연결하지 않는다.

시험 중 확인한 것:

- 업로드 직후 첫 실행에서 `[UWB] start 0x0` 뒤로 C33 시리얼 출력이 멈추고 BLE 광고도 없었다(1회). 이때도 UWB 칩은 혼자 측거를 계속해 Stella에는 거리가 찍혔다. 리셋 버튼을 한 번 누르니 정상으로 돌았다. Stella에 거리가 나온다고 C33 MCU가 살아 있다는 뜻은 아니다.
- 노트북 블루투스가 꺼져 있으면 `bleak`이 `Bluetooth radio is not powered on`으로 끝난다. 수신기 경로 인자는 cmd에서는 `%USERPROFILE%`, PowerShell에서는 `$env:USERPROFILE`을 쓴다.

### C33 → 서버 HTTPS 전송 시험

C33이 Wi-Fi로 우리 서버에 HTTPS 요청을 보낼 수 있는지 확인한다(S15P31C101-484). 낙상 가속도·위치처럼 C33이 서버로 올릴 데이터에 공통으로 필요한 경로다. 요청은 낙상 수신 API(FD-01, `POST /api/internal/sensor-batches`)로 보낸다. 스케치는 [`c33_https_test`](c33_https_test/c33_https_test.ino)다. 1초마다 가짜 묶음(50Hz 25샘플)을 HTTPS로 보내고 응답 코드와 걸린 시간을 찍는다. 태그 ID는 서버에 없는 `c33-smoke-test`라서 서버는 저장하지 않고 200 + `UNKNOWN_DEVICE`로 답한다.

- `TEST_UWB 0`: HTTPS만. `TEST_UWB 1`: Wi-Fi를 먼저 연결하고 첫 POST 뒤 UWB 측거를 시작한다(위 C15의 C 순서). `TEST_UWB 2`: UWB 측거만 10초 돌린 뒤 Wi-Fi를 연결한다(B 순서). 짝은 Stella의 `uwb_twr/stella_controlee`.
- 처음 3번의 POST는 단계마다 `[TRACE]` 한 줄을 찍는다. 멈추면 마지막 `[TRACE]`가 멈춘 단계다.
- 비밀값은 `arduino_secrets.example.h`를 `arduino_secrets.h`로 복사해 채운다. `SECRET_GATEWAY_KEY`를 비우면 401이 온다(HTTPS 연결만 확인).
- 서버 인증서 루트(ISRG Root X2·X1)는 `isrg_roots.h`에 넣었다. C33 기본 인증서 경로(`/mbedtls`)에는 아무것도 없어 `setCACert`로 준다.
- 코어의 `SSLClient`가 `SE05X.h`를 쓰므로 `Arduino_SE05X` 라이브러리(0.0.2)가 필요하다. `arduino-cli lib install Arduino_SE05X`.

2026-11-03, Portenta C33(UWB Shield 꽂은 채, UWB 끔) + 캠퍼스 `SSAFY` Wi-Fi(RSSI -43dBm)로 확인했다(`TEST_UWB 0`).

| 단계 | 결과 |
|---|---|
| 키 없이 | 매초 `status=401 SERVICE_KEY_INVALID`. Wi-Fi·인증서 검증·Nginx 경로까지 정상 |
| GATEWAY 키 | 매초 `status=200`, `UNKNOWN_DEVICE`, `ackSeq` 25씩 증가. 실패 0 |
| 첫 TLS 연결 | 약 3.1초(첫 요청 포함 3.8초). 한 번만 걸린다 |
| 이후 요청 | 같은 연결을 다시 써서(`reused=1`, `tls_connects=1`) 70~120ms |

결론: **C33은 Wi-Fi로 서버에 HTTPS로 보낼 수 있다.** 연결을 끊지 않고 다시 쓰면 0.5~1초 묶음 주기에 충분하다. 단, UWB 측거를 켜지 않았을 때만이다(아래).

- 캠퍼스 `SSAFY`에 붙었다. 위 C15 시험 메모(「`SSAFY`는 5GHz라 스캔에 나오지 않는다」)와 달리 자리에 따라 2.4GHz WPA2-Personal로 잡히는 곳이 있다.

#### UWB 측거와 함께 (계획서 C15 재시험)

같은 날 같은 구성에 Stella(`uwb_twr/stella_controlee`)를 약 80cm 떨어뜨려 두고 확인했다. UWB만 돌 때는 매초 `cb=5`, 거리 88~101이었다.

| 순서 | 회차 | 결과 |
|---|---|---|
| C: Wi-Fi 연결·첫 POST → UWB 시작 (`TEST_UWB 1`) | 3회(업로드 직후 2회, 리셋 1회) | 3회 모두 `[UWB] start 0x0` 뒤 두 번째 POST의 `client.write()`에서 C33이 멈췄다. 직전의 `client.connected()`는 지나갔다 |
| B: UWB 시작 → 10초 뒤 Wi-Fi (`TEST_UWB 2`) | 1회차 | Wi-Fi 연결과 POST는 끝까지 매초 200(55~110ms). 연결 뒤 약 10초는 측거도 됐다(`cb=50 ok=46`). 세 번째 POST 뒤로 `cb=0`이 이어졌고 `uwb_bus_io_irq_wait: ... failed`가 약 10초마다 찍혔다 |
| B (`TEST_UWB 2`) | 2회차(리셋) | Wi-Fi 연결 뒤 첫 POST의 TLS 연결(`ensureConnected`)에서 C33이 멈췄다. 핸드셰이크 제한 15초가 지나도 실패 메시지가 없었다 |

C33이 멈추거나 `cb=0`인 동안에도 Stella에는 거리가 계속 찍혔다. UWB 칩은 측거를 계속하고, 결과가 C33 MCU로 넘어오지 못한다. 위 C15 시험의 B와 같은 오류이고, 그때 Wi-Fi가 실패한 것은 핫스팟 탓이 아니라 같은 원인으로 보인다.

원인 근거:

- 제조사(Truesense, 저장소 소유자)가 [이슈 #12](https://github.com/Truesense-it/PortentaUWBShield/issues/12)에서 2026-06-05에 답했다. UWB Shield와 C33 Wi-Fi 모듈이 같은 SPI 버스를 쓰는데, Wi-Fi 드라이버는 Renesas 네이티브 SPI 드라이버를, UWB Shield는 Arduino SPI API를 써서 둘을 조율할 수 없다. C33의 TCP 스택도 멀티스레드를 고려하지 않았다. UWB 스택을 Arduino-Zephyr 코어로 옮기는 중이라고 했다. 이슈 작성자도 Wi-Fi → UWB 순서에서 UDP 전송이 멈췄다.
- 코어 1.6.0 소스로도 같은 핀임을 확인했다. Wi-Fi 드라이버(`libraries/ESPhost/src/EspChipManager.h`, `EspSpiDriver.cpp`)는 P100·P101·P102(MISO·MOSI·SCK)를 FSP SPI 채널 1로 직접 쓴다. UWB 라이브러리(`libUWBShieldApi.a`)는 Arduino `SPI1` 객체를 쓰고(`arm-none-eabi-nm`으로 확인), `SPI1`의 핀이 D45·D46·D47 = P100·P101·P102다(`variants/PORTENTA_C33/variant.cpp`).

결론: **공식 코어에서는 순서와 관계없이 C33이 UWB 측거와 Wi-Fi 전송을 함께 쓸 수 없다.** 공식 코어로 Wi-Fi를 쓰는 C33은 UWB를 켜지 않아야 한다.

### 패치 코어로 UWB + Wi-Fi 재시험 (계획서 C15)

2026-11-03~04, 위 원인을 코어 쪽에서 고쳤다(S15P31C101-572). 패치·라이브러리·설치법·사용 규칙은 [`uwb_wifi_coex`](uwb_wifi_coex/README.md)에 있다. 원인은 UWB 라이브러리의 `SPI1.begin()`이 Wi-Fi 드라이버의 같은 SPI1 설정을 덮어쓰는 것이었다.

| 시험 | 결과 |
|---|---|
| G2: C33 앵커 ↔ C33 태그, 600초, Wi-Fi UDP | 2923/2923, 공백 0회, 버스 timeout 0 |
| G3: 같은 구성, 1800초 | 8652/8653(99.99%), 버스 timeout 0, 리셋 0, 힙 감소 없음. 수신기 판정은 `stall FAIL`(공백 2회, 최대 2.58초). 근접 측정 `0x1B`로 보낼 값이 없던 구간으로 본다 |
| 수신, HTTP POST, 서버 장애 | 수신 손실 0, HTTP 326/326. 패치 0004 뒤 서버 장애 중 UDP 드롭 0 |

원본 로그는 [`data/uwb/coex/`](../data/uwb/coex/)에 있고, 전체 결과는 [`uwb_wifi_coex`](uwb_wifi_coex/README.md#시험-결과)에 있다.

결론: **패치 코어에서는 C33이 UWB 측거 중 Wi-Fi로 UDP와 평문 HTTP를 보낼 수 있다.** 다만 태그가 C33이고 세션 설정이 예제 그대로였으며, HTTPS, Stella 태그, BLE 동시 사용은 시험하지 않았다. 그래서 앵커 A·B의 기본 경로는 아직 BLE 브리지다.

#### 공존 패치 위에서 다시

위 결론은 패치 전 코어 기준이다. 유현석의 UWB·Wi-Fi 공존 패치(S15P31C101-572, `mongwan/ArduinoCore-renesas`의 `uwb-wifi-coexist` 브랜치)는 UDP와 평문 HTTP로만 검증됐다. 앵커 C33이 서버에 HTTPS로 직접 보내려면 이 경로를 따로 확인해야 한다. 스케치는 [`c33_https_coex_test`](c33_https_coex_test/c33_https_coex_test.ino)다.

- 준비: 위 브랜치의 코어 패치 0001~0004와 `PortentaUWBWiFiCoex` 라이브러리, `Arduino_SE05X` 0.0.2. 비밀값은 `c33_https_test`와 같다(`arduino_secrets.example.h` → `arduino_secrets.h`).
- 순서는 Wi-Fi 연결 → `UWBWiFiCoex.begin()` → UWB 시작 → HTTPS 태스크(우선순위 1) → 워치독(2초)이다. 보내는 곳과 본문은 `c33_https_test`와 같다. 짝은 Stella의 `uwb_twr/stella_controlee`이고, 50cm 이상 떨어뜨린다.
- 5초마다 `[STAT]`(측거 `cb`·`ok`, HTTPS `post_ok`·`post_fail`·`status`·`last_ms`·`max_ms`·`tls_connects`·`tls_fail`, 진행 단계 `step`)과 공존 통계 한 줄을 찍는다. 멈추면 `step`이 멈춘 단계다. 리셋되면 다음 부팅의 `[coex-boot]` 줄이 위치를 알려 준다.
- HTTPS 태스크 스택은 `HTTPS_TASK_STACK_WORDS`(기본 2048워드 = 8KB, FreeRTOS 힙에서 나감)다. 태스크 생성이 실패하면 줄이고, HardFault로 리셋되면 늘린다.
- 합격선: 30분 이상 `cb`가 5초마다 약 25, `post_fail` 0, 리셋 0, 공존 통계의 `timeout` 0, `heap_min`이 줄지 않음. 서버(Nginx 기본값)가 요청 1000개마다 연결을 끊으므로 1초 주기면 약 17분마다 TLS 재연결이 한 번씩 일어나고, 그때도 위 조건을 지켜야 한다.

2026-11-04, Portenta C33 + UWB Shield(패치 코어 1.6.0, 기본 스택 2048워드) ↔ Stella(`stella_controlee`)로 약 34.5분(`t_ms` 2,071,278) 돌렸다. 확인한 것은 시리얼 화면의 세 구간(약 2.7~3분, 16.5~17.8분, 33.2~34.5분)과 누적값(`tls_connects`, `tls_fail`, `max_ms`, `heap_min`, `timeout`)이다.

| 항목 | 결과 |
|---|---|
| 측거 | 5초마다 `cb` 25~26, `ok` 23~26 |
| HTTPS | 5초마다 `post_ok` 5, `post_fail` 0, `status=200`, 요청당 52~130ms |
| TLS 연결 | `tls_connects` 3(처음 + 약 17.1분·33.8분 재연결), `tls_fail` 0, `max_ms` 3821(첫 연결) |
| 재연결 구간 | 그 5초에 `post_ok`가 2~3으로 줄고(약 3초 밀림) 실패는 0. 측거는 `cb=26 ok=26`으로 그대로 |
| 버스·메모리 | `timeout` 0, `defer` 0, `heap_min` 12184로 끝까지 같음(재연결 뒤에도) |
| 리셋 | 없음(`t_ms`가 부팅부터 이어짐) |

결론: **공존 패치를 쓰면 C33은 UWB 측거를 유지하면서 서버에 HTTPS로 직접 보낼 수 있다.** 재연결도 측거를 멈추지 않는다.

- TLS 연결 중에는 공존 계층의 네트워크 처리가 최대 약 200ms 멈춘다(`loop_max_us` 200171 → 재연결 때 201174). HTTPS만 쓰면 문제없고, 같은 보드에서 UDP를 같이 쓰면 그만큼 늦어질 수 있다.
- 재연결하는 약 3초 동안은 보내지 못한다. 실제 앵커 펌웨어는 그동안의 거리를 큐에 담았다가 다음 요청에 같이 보내야 한다.
- 남은 FreeRTOS 힙은 약 12KB로, 공존 문서의 시험값(UDP만 약 20KB, HTTP 태스크 추가 시 약 16KB)보다 적다. HTTPS 태스크 스택 8KB가 이 힙에서 나가기 때문이다. BLE 수신까지 하는 중계 C33은 이보다 빠듯하다.
- 안 본 것: 위 세 구간 밖의 5초 단위 `post_fail`(누적값은 출력하지 않는다), Wi-Fi 끊김·재연결, 여러 태그·1:N, BLE를 같이 쓰는 경우.

#### 중계 C33: BLE 수신까지 같이

앵커 계획에서 Stella 앵커는 거리를 BLE로 C33 한 대에 보내고, 그 C33이 서버로 올린다. 이 중계 C33은 UWB 측거, Wi-Fi HTTPS, BLE 수신을 한 보드에서 함께 해야 한다. Wi-Fi(SPI)와 BLE(UART HCI)는 같은 ESP32-C3를 쓰므로, 공존 패치 위에서 둘을 같이 켤 수 있는지부터 확인해야 한다. 스케치는 [`c33_relay_coex_test`](c33_relay_coex_test/)다.

- 보드 세 대: C33 + UWB Shield에 `c33_relay`, Stella #1에 `uwb_twr/stella_controlee`(측거 짝, 50cm 이상), Stella #2에 `stella_ble_sender`(UWB 없이 BLE만).
- `c33_relay`는 `c33_https_coex_test`에 BLE 주변기기(`C33-RELAY-TEST`, 서비스 `7c1a0101-…`)와 중계 큐(64개, FreeRTOS 힙)만 더했다. 준비물과 비밀값은 같고, ArduinoBLE가 더 필요하다. 순서는 Wi-Fi → `UWBWiFiCoex.begin()` → UWB → BLE → HTTPS 태스크 → 워치독이다. Wi-Fi가 먼저 ESP를 리셋해 두므로 `BLE.begin()`은 리셋 없이 붙는다.
- C33은 광고하고 쓰기만 받는다. 무선을 Wi-Fi와 나눠 쓰는 C33에 스캔이 긴 중앙 역할을 두지 않으려고 Stella #2가 중앙을 맡는다. Stella #2는 200ms마다 10바이트 기록(`seq`, 보드 시각, 가짜 거리 100~149)을 응답 없는 쓰기로 보낸다. `seq`는 재연결해도 이어진다.
- 받은 기록은 큐에 쌓고, HTTPS 태스크가 200을 받으면 요청 직전까지 쌓인 만큼 꺼내 `relayed`로 센다. 실패하면 남겨 둔다. 본문은 앵커 측정 형식(S15P31C101-497)이 정해지기 전이라 앞 시험과 같은 FD-01 묶음이다.
- C33은 5초마다 `[STAT]`(앞 시험과 같음), `[BLE]`(`ble` -1 시작 실패/0 광고 중/1 연결됨, 직전 5초 `rx`·`lost`·`relayed`, 누적 `queue_max`·`queue_drop`·`lost_total`·`seq_back`·`connects`·`disconnects`), 공존 통계를 찍는다. Stella #2는 5초마다 누적 `sent`·`write_fail`·`connects`를 찍는다.
- `BLE.begin()`이 실패해도 멈추지 않는다(`ble=-1`). 그때도 측거·HTTPS가 그대로인지 보면 원인을 BLE 시작으로 좁힐 수 있다.
- 합격선: 30분 이상 앞 시험의 조건(`cb` 약 25, `post_fail` 0, 리셋 0, `timeout` 0, `heap_min` 유지)에 더해 `ble=1` 유지, `rx` 5초마다 약 25, `lost_total`·`queue_drop` 0, `relayed` 합계가 `rx` 합계를 따라감, Stella #2의 `write_fail` 0. TLS 재연결 때 `queue`가 잠깐 늘었다가 줄어야 한다.
2026-11-05, 위 구성으로 C33 기준 약 51분(`t_ms` 3,057,175) 돌렸다. BLE는 부팅 약 130초에 붙어 끝까지 유지됐다. 약 49.3분(`t_ms` 2,957,085 다음 구간)에 Stella A 전원이 꺼져(LED 꺼짐) 그 뒤로 측거는 `ok` 0이다. 그래서 셋을 함께 본 시간은 약 49분이다. 확인한 것은 시리얼 화면의 다섯 구간(C33 0~172초, 933~978초, 1028~1073초, 2952~2997초, 3012~3057초)과 누적값이다.

| 항목 | 결과 |
|---|---|
| 측거 | 5초마다 `cb` 25(가끔 26), `ok` 22~26. Stella A와 약 30cm일 때 22~24, 50cm 이상에서 25. Stella A가 꺼진 뒤로 `cb` 25, `ok` 0 |
| HTTPS | 5초마다 `post_ok` 5, `status=200`, 첫 TLS 3.3~3.4초. `tls_connects` 3(약 17분·34분 재연결 2번), `tls_fail` 0, `max_ms` 3554(재연결) |
| BLE 수신(C33) | 5초마다 `rx` 25, `lost_total` 0, `disconnects` 0, `bad_len`·`seq_back` 0 |
| BLE 송신(Stella B) | 약 16분까지 본 값: `seq` 4761까지 `write_fail` 0, `connects` 1. 첫 연결 시도는 `discover failed`(`connect_fail` 1) 뒤 두 번째에 붙음. 뒤쪽은 USB를 뽑아 보지 못했다(C33 `lost_total` 0) |
| 중계 큐 | 평소 `queue` 1~5. 첫 재연결 때 `queue_max` 23까지 쌓였다가 다음 구간 `relayed` 43으로 따라잡음. 끝까지 `queue_max` 23, `queue_drop` 0 |
| 버스·메모리 | `timeout` 0, `defer` 0, `heap_min` 11336으로 끝까지 같음(BLE·큐 없는 `c33_https_coex_test`보다 848바이트 적음) |
| 리셋 | UWB 시작을 고친 뒤로 없음(`t_ms`가 부팅부터 이어짐) |

결론: **중계 C33은 UWB 측거, 서버 HTTPS 전송, BLE 수신을 한 보드에서 함께 할 수 있다(약 49분).** TLS 재연결 2번 동안 쌓인 BLE 기록도 큐로 버텼다.

- 재연결이 일어난 5초 구간 자체는 두 번 다 보지 못했다(그 구간의 `post_fail`은 누적값이 없다). 첫 재연결 다음 구간 `post_ok` 6, `relayed` 43과 누적 `tls_fail` 0, `queue_drop` 0, `queue_max` 23으로 판단했다.
- Stella A가 꺼진 원인은 확인하지 않았다(오전 Stella 태그처럼 전원 문제로 본다). 다시 켰을 때 C33이 리셋 없이 측거를 이어 가는지는 보지 않았다.
- Stella B는 가짜 거리를 보냈고, 서버 본문은 시험용 FD-01 묶음이다. 받은 거리를 실제 본문에 실어 보내는 것은 앵커 측정 형식(S15P31C101-497)이 정해진 뒤에 한다.

**UWB 시작 실패(이 스케치에서만).** 처음 올린 `c33_relay`는 부팅마다(6/6) `[UWB] init`이 `could not set app params: 2`로 실패했다. 같은 보드·Shield·Stella에서 `c33_https_coex_test`는 정상이었다. `UWB_RX_LOG 1`로 UCI 패킷을 찍어 보니, 첫 SET_APP_CONFIG에 MAC_ADDRESS_MODE(`0x26`)가 2(8바이트), DEVICE_MAC_ADDRESS(`0x06`)가 `51 07 00 00 00 00 00 00`으로 나갔다. 칩은 2바이트 상대 주소(`0x07`)를 거절했다(`41030004 02 01 07 03`). 위 「업로드와 1:1 측거 확인」의 상대 주소 버그 때와 같은 쓰레기 값이다.

- `init()` 직전에 세션의 주소 모드·자기 주소를 찍고 다시 넣는 코드를 더하자 부팅 3번 모두 `mac_mode=0 dev=1111…`, `init 0x0`, `start 0x0`이었다. 그런데 찍은 값은 다시 넣기 **전에도** 정상이었다. 다시 넣기가 고친 것이 아니라, 코드가 바뀌어 바이너리 배치가 달라지면서 피한 것으로 본다. `libUWBShieldApi.a`(소스 없음)가 배치에 따라 엉뚱한 메모리를 읽는 것으로 의심하며, 원인 위치는 찾지 못했다.
- 그래서 코드를 바꿀 때마다 다시 나올 수 있다. 업로드 뒤 리셋을 몇 번 해 `[UWB] init 0x0`과 `mac_mode=0 dev=1111…`을 확인한다. 실제 앵커 펌웨어는 init·start 결과를 확인해 실패를 알리고 재시도해야 한다.
- 처음 실패하던 부팅에서는 설정 직후(첫 TLS 연결 중) 워치독 리셋도 났다. UWB 시작이 정상이 된 뒤로는 나지 않아 따로 원인을 찾지 않았다.

### Shield ↔ Stella 거리 실측 (계획서 U2·C1)

2026-11-02, Portenta C33 + UWB Shield(Controller) ↔ Stella(`uwb_twr/stella_controlee`)로 줄자로 잰 거리와 원시 `distance`를 비교했다(S15P31C101-307). C33에는 [`uwb_distance_log`](uwb_distance_log/uwb_distance_log.ino)를 올린다. 세션은 `uwb_twr/c33_controller`와 같고, 측정마다 `M,board_ms,seq,status,distance_raw` 한 줄을 찍는다. PC에서는 [`dist_logger.py`](uwb_distance_log/dist_logger.py)(`pip install pyserial`)로 거리마다 60초(약 300건)씩 기록한다.

```
python embedded\uwb_distance_log\dist_logger.py log --port COM4 --true-cm 100 --seconds 60 --out data\uwb\u2_shield_stella_100.csv
python embedded\uwb_distance_log\dist_logger.py summary data\uwb\u2_shield_stella_100.csv data\uwb\u2_shield_stella_200.csv data\uwb\u2_shield_stella_300.csv
```

측정 조건: 두 보드의 UWB 모듈이 서로를 향하게 놓았고, 거리는 Shield UWB 모듈 중심에서 Stella UWB 모듈 중심까지 쟀다. 사람 몸이나 장애물로 가리지 않았다. 아래 값은 `status == 0 && distance != 0xFFFF`인 측정만 쓴다.

| 실제 거리 | 장소 | 파일 | 성공률 | 평균 | 중앙값 | 표준편차 | 범위 | 편향(평균 − 실제) |
|---|---|---|---|---|---|---|---|---|
| 100cm | 실내 | [`u2_shield_stella_100.csv`](../data/uwb/u2_shield_stella_100.csv) | 100% (301/301) | 117.0 | 114 | 7.6 | 104~140 | +17.0 |
| 200cm | 실내 | [`u2_shield_stella_200.csv`](../data/uwb/u2_shield_stella_200.csv) | 99.7% (300/301) | 227.4 | 227 | 3.0 | 220~237 | +27.4 |
| 300cm | 실내 | [`u2_shield_stella_300.csv`](../data/uwb/u2_shield_stella_300.csv) | 99.0% (298/301) | 359.7 | 362 | 10.5 | 319~379 | +59.7 |
| 300cm | 장애물 없는 복도 | [`u2_shield_stella_300_v2.csv`](../data/uwb/u2_shield_stella_300_v2.csv) | 100% (301/301) | 355.6 | 358 | 8.9 | 324~375 | +55.6 |

실내 세 거리의 평균으로 맞춘 직선은 `raw = 1.214 × true_cm − 8.0`이다. 실패는 모두 상태 `0x21`(상대 응답 없음)이었다.

결론:

- **`distance` 단위는 cm다**(계획서 C1). 기울기가 1 근처이고, mm라면 10 근처여야 한다. 매뉴얼의 mm 설명은 이 구성에 맞지 않는다.
- **거리가 멀수록 실제보다 길게 나온다.** 편향이 1m +17, 2m +27, 3m +56~60cm로 일정하지 않아 오프셋 하나로는 보정되지 않는다. 3m는 실내와 복도에서 거의 같아 장소의 반사 때문이 아니다.
- 원인(거리에 비례하는 오차인지, 3m 근처에서 뛰는 것인지)은 5m 이상 측정이 없어 가르지 못했다. 5·10m는 계획서 10.1 거리 정확도 측정에서 잰다.

측정 중 확인한 것:

- **1m는 2·3m와 다른 회차다.** 1m를 잰 뒤 C33을 리셋했고, 2·3m(실내)는 리셋 뒤에 이어서 쟀다. 3m(복도)는 그 뒤 다른 장소에서 쟀다.
- **3m는 보드를 놓은 직후 흔들린다.** 복도 3m에서 처음 30초는 324~375로 흔들렸고, 이후 30초는 중앙값 357~358, 표준편차 2.5로 안정됐다.
- **같은 날 먼저 잰 1차 측정([`u2_shield_stella.csv`](../data/uwb/u2_shield_stella.csv))은 분석에서 뺐다.** 두 보드 모두 부품 면이 천장을 향하게 눕힌 자세였고, 모듈 중심을 기준점으로 정하기 전에 쟀다. 1m가 150, 3m가 227로 위 결과와 맞지 않는다. 그때 3m에서는 상태 `0x24`(36)·`0x82`(130) 실패가 섞여 성공률이 35~78%였다.
- **CSV를 Excel에서 저장하면 `pc_ms`가 `1.79E+12`로 뭉개진다**(`u2_shield_stella_100.csv`). 분석에 쓰는 `board_ms`와 거리는 그대로다. CSV는 Excel로 열어 보기만 한다. 또 Excel이 파일을 열고 있으면 `dist_logger.py log`가 `PermissionError`로 끝난다.

### twr_mesr 전 필드 확인 (계획서 U3)

2026-11-02, 위 거리 실측과 같은 짝(Shield Controller ↔ Stella `uwb_twr/stella_controlee`)으로 측정 1건(`uwb::twr_mesr`)의 모든 필드를 찍었다(S15P31C101-493). C33에는 [`uwb_twr_fields`](uwb_twr_fields/uwb_twr_fields.ino)를 올린다. 측정마다 `F,` 한 줄에 상대 주소, status, nlos, distance, rssi, AoA 각도 4개와 각 fom, slot, 측거 주기를 찍는다. AoA·RSSI 관련 앱 설정(`AoaResultReq`, `RssiReporting`)은 건드리지 않고 칩 기본값을 썼다. PC에서는 [`fields_logger.py`](uwb_twr_fields/fields_logger.py)로 조건 이름(`--label`)과 함께 기록한다.

```
python embedded\uwb_twr_fields\fields_logger.py log --port COM4 --label clear --true-cm 100 --seconds 60 --out data\uwb\u3_twr_fields.csv
python embedded\uwb_twr_fields\fields_logger.py summary data\uwb\u3_twr_fields.csv
```

측정 조건: 복도에서 두 보드의 UWB 모듈이 서로를 향하게 놓고, 가림 없이 60초(301건)씩 쟀다. 보드를 바닥에 놓은 조건(`clear`, 1·2·3m)과 두 사람이 각각 보드를 바닥에서 130cm 높이로 들고 잰 조건(`air`, 1·3m) 두 가지다. 결과는 [`u3_twr_fields.csv`](../data/uwb/u3_twr_fields.csv)에 있고, 모든 조건에서 성공률 100%였다.

| 필드 | 바닥 1m | 바닥 2m | 바닥 3m | 공중 1m | 공중 3m | 내용 |
|---|---|---|---|---|---|---|
| `distance` 중앙값 [범위] | 100 [96~105] | 216 [195~225] | 294 [288~310] | 100 [91~109] | 286 [278~294] | |
| `nlos` = 1 비율 | 0% | 4% | 81% | 9% | 92% | 가림이 없어도 3m에서는 대부분 1 |
| `aoa_azimuth` (÷128, 도) | −3.4 [−4.9~−2.3] | 0.4 [−4.2~60] | 11.1 [8.8~12.6] | 16.9 [1.3~59.3] | 59.4 [−0.7~60] | 60° 근처에서 막힌다 |
| `aoa_azimuth_fom` | 100 | 100 | 100 | 100 | 100 | 늘 100 |
| `aoa_elevation`, fom | 0, 0 | 0, 0 | 0, 0 | 0, 0 | 0, 0 | 보고되지 않는다 |
| `aoa_dest_*`, fom | 0 | 0 | 0 | 0 | 0 | 상대(Stella, SR040)는 AoA가 없다 |
| `rssi` | 0 | 0 | 0 | 0 | 0 | 기본 설정에서는 보고되지 않는 것으로 보인다 |
| `slot_index` | 5 | 5 | 5 | 5 | 5 | |
| 측거 주기(`currRangeInterval`) | 200ms | 200ms | 200ms | 200ms | 200ms | |
| 상대 주소 | `2222` | `2222` | `2222` | `2222` | `2222` | |

알게 된 것:

- **거리는 바닥과 공중이 거의 같다.** 1m는 둘 다 100, 3m는 294와 286이었다. 바닥 반사나 보드를 든 사람의 몸이 거리를 크게 바꾸지는 않았다.
- **`nlos` 플래그는 거리 오차와 맞지 않았다.** 가림이 없는데도 3m에서 81~92%가 1이었고, `nlos`가 0인 측정과 1인 측정의 거리 중앙값이 같았다(바닥 3m 294·294, 공중 3m 284·286). 몸 가림을 잡는지는 S15P31C101-494에서 가림 조건과 비교한다.
- **방위각은 아직 믿고 쓸 수 없다.** 바닥에서는 측정마다 ±1~2° 안에서 안정적이었다. 하지만 공중 3m에서는 약 2°와 약 60°를 10~30초 단위로 오갔고, 301건 중 178건이 59° 이상이었다. 원시값 최대가 7679(≈ 60.0°)라 ±60° 근처에서 값이 막히는 것으로 보인다. 공중 1m는 60초 동안 11°에서 26°로 점점 커졌다. 공중 측정은 손으로 들고 했으므로 보드가 돌아가거나 흔들렸을 수 있고, 들고 있는 사람의 몸이 모듈 가까이 있었다. 이런 값에도 fom은 100이었다. 원시값을 128로 나눈 것은 Q9.7로 본 것이고, 보드를 돌려 실제 각도와 비교하는 것은 494에서 한다.
- **`aoa_azimuth_fom`은 늘 100이라** 이 조건에서는 측정 신뢰도를 구분하는 데 쓸 수 없었다. 위치 계산은 계획대로 거리만 쓴다.
- **거리 편향이 위 「Shield ↔ Stella 거리 실측」과 다르다.** 같은 짝·같은 자세에서 이번에는 바닥 1m 0, 2m +16, 3m −6cm였다(그때는 +17, +27, +56~60). 이번 측정은 모두 복도에서 했다. 앵커별 고정 보정값을 정하기 전에 같은 자리에서 다시 재야 한다.

### AoA·RSSI 설정과 조건별 측정 (계획서 C4·C5)

`uwb_twr_fields.ino` 맨 위의 `AOA_RESULT_REQ`, `RSSI_REPORTING`으로 세션 시작 전에 앱 설정을 바꿀 수 있다(S15P31C101-494). `-1`이면 설정을 보내지 않고 칩 기본값을 쓴다. 부팅할 때 `[UWB] AOA_RESULT_REQ=… RSSI_REPORTING=…`을 찍는다.

```cpp
#define AOA_RESULT_REQ -1   // 0 끔, 1 방위각·고도각, 2 방위각만 ±90°, 3 방위각만 ±180°, 4 고도각만
#define RSSI_REPORTING 1    // 0 끔, 1 켬
```

2026-11-02, 위와 같은 복도에서 설정 3가지와 가림·방향 9가지 조건을 2m에서 쟀다([`u3_twr_conditions.csv`](../data/uwb/u3_twr_conditions.csv)). 결과와 판단은 [`docs/measurements/twr_fields.md`](../docs/measurements/twr_fields.md)에 정리했다. 요약:

- `RSSI_REPORTING 1`이면 rssi가 147~164로 나온다. 기본값에서는 0이다.
- `AOA_RESULT_REQ 1`은 기본값과 같고(고도각 0), `3`은 방위각이 −2.9°로 고정돼 쓸 수 없다.
- AoA·nlos·rssi 모두 위치 계산 가중치로 쓰지 않는다. 앵커 펌웨어는 `RSSI_REPORTING 1`로 rssi를 기록만 한다.

### Stella 앵커 C 개시자 확인 (계획서 U4·C7)

2026-11-03, 계획서 4.2 기본안의 앵커 C(Stella, 개시자) ↔ 태그(Stella, 응답자)를 확인했다(S15P31C101-495). C33은 꺼 두었다. 같은 세션 ID·주소로 측거를 시작하는 스케치가 올라가 있어 결과가 섞이기 때문이다.

| 보드 | 스케치 | MAC |
|---|---|---|
| Stella #1 (앵커 C, `UWBRangingOneToMany`) | [`uwb_onetomany/stella_onetomany`](uwb_onetomany/stella_onetomany/stella_onetomany.ino) | `0x1111`, 응답자 목록 `0x2222`·`0x3333` |
| Stella #2 (태그, `MulticastResponder`) | 공식 `StellaUWB/UWB_MulticastResponder` (수정 없음) | `0x2222` |

앵커 C는 [`uwb_twr_fields`](uwb_twr_fields/uwb_twr_fields.ino)와 같은 `F,` 형식으로 찍으므로 [`fields_logger.py`](uwb_twr_fields/fields_logger.py)로 기록한다. 요약은 응답자(peer)별로 나뉘고, 응답자가 둘 이상이면 같은 라운드(`seq`)에 모두 성공한 비율도 나온다.

```
python embedded\uwb_twr_fields\fields_logger.py log --port COM7 --label stella_tag --true-cm 200 --seconds 60 --out data\uwb\u4_onetomany.csv
python embedded\uwb_twr_fields\fields_logger.py summary data\uwb\u4_onetomany.csv
```

두 UWB 모듈이 마주 보게 하고, 거리는 모듈 중심끼리 쟀다. 각 60초(301라운드). 결과는 [`u4_onetomany.csv`](../data/uwb/u4_onetomany.csv)에 있다.

| 조건 | 실제 거리 | 성공률 | distance 중앙값 [범위] | 편향 |
|---|---|---|---|---|
| `stella_tag` | 1m | 100% | 150 [143~156] | +50 |
| `stella_tag_r2` (1m 다시 잼) | 1m | 100% | 168 [117~174] | +68 |
| `stella_tag` | 2m | 100% | 277 [242~285] | +77 |
| `stella_tag` | 3m | 100% | 376 [365~383] | +76 |
| `swap` (두 Stella 자리만 바꿈) | 1m | 100% | 155 [142~166] | +55 |
| `swap` | 2m | 100% | 274 [236~278] | +74 |

알게 된 것:

- **Stella는 앵커 C(개시자)로 동작한다.** 모든 조건에서 성공률 100%, 측거 주기 200ms였다(계획서 C7의 Stella 응답자 쪽).
- **응답자 목록에 있지만 응답하지 않는 주소는 매 라운드 status `2`로 보고된다**(`0x3333`, 거리 `0xFFFF`). Shield 쪽의 응답 없음 `0x21`과 코드가 다르다.
- **Stella 앵커 ↔ Stella 태그는 2m 이상에서 약 +75cm 길게 나온다.** 2m에서 3m로 갈 때 측정값도 99 늘어 고정 오프셋으로 보인다. 같은 2m에서 Shield 앵커 ↔ Stella 태그는 +10cm였다(`docs/measurements/twr_fields.md` `clear`). 앵커 C에는 따로 보정이 필요하다(계획서 C14).
- **편향은 놓인 자리가 아니라 보드 짝을 따라간다.** 두 Stella의 자리만 바꿔도 2m 277 → 274, 1m 150·168 → 155였다.
- **1m에서는 편향이 +50~+68로 흔들린다.** 다시 잰 1m에서는 301건 중 59건이 117~159로 짧게 나왔다. 원인은 확인하지 않았다.
- `nlos`는 늘 0, `rssi`(Stella의 `rssi_rx1`)는 늘 0이었다. Stella에서 RSSI 설정은 시도하지 않았다.

하지 않은 것:

- **Shield가 Stella 개시자의 멀티캐스트 응답자로 참가하는지는 확인하지 않았다.** 기본안에서 C33 앵커는 늘 개시자이고, 응답자가 되는 것은 태그가 앵커 3개에 동시에 응답하지 못할 때(C2 실패) 쓰는 4.2 대안뿐이다. C2는 U5에서 확인한다. 그때 필요하면 [`uwb_onetomany/c33_multicast_responder`](uwb_onetomany/c33_multicast_responder/c33_multicast_responder.ino)(MAC `0x3333`, `UWBRangingControlee`를 `MULTICAST`로 바꿈, 미검증)를 쓴다.
- 응답자 2개가 한 라운드에 함께 오는지도, 위 이유로 응답자가 하나뿐이라 확인하지 못했다. 다만 응답하지 않는 `0x3333`도 같은 `seq`로 매 라운드 보고됐다.

### Stella 앵커 C: 측거하면서 BLE로 보내기

앵커 계획에서 Stella 앵커 C는 Wi-Fi가 없어 측정을 BLE로 C33 한 대에 보내고, 그 C33이 서버로 올린다. 그러려면 Stella가 개시자로 측거를 유지하면서 BLE로 계속 보낼 수 있어야 한다. 스케치는 [`stella_uwb_ble_test`](stella_uwb_ble_test/)다.

| 보드 | 스케치 | 역할 |
|---|---|---|
| Stella #1 (앵커 C) | [`stella_anchor_ble`](stella_uwb_ble_test/stella_anchor_ble/stella_anchor_ble.ino) | 개시자 `0x1111`(위 `stella_onetomany`와 같은 세션, 응답자 `0x2222`만) + BLE 중앙 |
| Stella #2 (태그) | 공식 `StellaUWB/UWB_MulticastResponder` (수정 없음) | `0x2222` |
| C33 | [`c33_ble_receiver`](stella_uwb_ble_test/c33_ble_receiver/c33_ble_receiver.ino) | BLE 주변기기만(UWB·Wi-Fi 끔) |

- 받는 쪽 C33은 앞에서 확인된 BLE 주변기기 역할만 한다. 그래서 문제가 나면 원인을 Stella 쪽으로 좁힐 수 있다. 서비스(`7c1a0101-…`)와 기록 형식은 중계 C33 시험 스케치 `c33_relay`(S15P31C101-588)와 같아서, 받는 쪽을 중계 C33으로 바꾸면 그대로 이어진다.
- 기록은 태그 측정 하나마다 10바이트(`seq`, Stella 시각, `distance`. 실패한 측정은 `0xFFFF`)이고, 응답 없는 쓰기로 보낸다. 측거 콜백은 링 버퍼(32개)에 넣기만 하고, `loop()`가 꺼내 보낸다.
- Stella는 처음 10초 동안 측거만 한다(`ble=-1`). 이 구간의 `[STAT]`이 같은 실행 안의 기준값이다. 그 뒤 BLE를 켜고 C33을 찾아 붙는다.
- Stella는 5초마다 `[STAT]`(직전 5초 `cb`·`ok`·`sent`, 누적 `ring_drop`·`write_fail`·`connects`)을 찍는다. C33은 5초마다 `[RX]`(직전 5초 `rx`·`failed`·`lost`·`max_gap_ms`, 누적 `lost_total`·`seq_back`·`connects`·`disconnects`)를 찍는다. `max_gap_ms`는 C33에 기록이 도착한 간격이다. 200ms 근처면 바로바로 온 것이고, 크게 벌어지면 몰아서 온 것이다.
- 합격선: 30분 이상 BLE를 켠 뒤에도 `cb`·`ok`가 기준 구간과 같음(5초마다 약 25), `write_fail` 0, 연결된 뒤 `ring_drop`이 늘지 않음, C33의 `rx` 5초마다 약 25, `lost_total` 0, `disconnects` 0. 연결 전에 버린 기록은 C33의 `lost`에도 같은 수로 잡힌다. 링 버퍼가 가장 오래된 32개를 남기고 새 기록을 버리므로, 연결되면 그 32개가 먼저 가고 바로 다음에 `seq`가 버린 만큼 건너뛰기 때문이다. 그래서 `lost_total`이 Stella의 `ring_drop`과 같고 연결 뒤에 늘지 않으면 연결 중 유실은 0이다.
2026-11-05, 위 구성으로 Stella 기준 약 17분(`t_ms` 1,021,025) 돌렸다. BLE 연결은 약 55초에 붙어 약 16분 유지됐다. 확인한 것은 시리얼 화면의 두 구간(Stella 0~110초, 876~1021초. C33은 0~105초, 850~995초)과 누적값(`ring_drop`, `write_fail`, `connects`, `lost_total`)이다.

| 항목 | 결과 |
|---|---|
| 측거 | BLE 켜기 전·찾는 중·연결 뒤 모두 5초마다 `cb`=`ok` 25(가끔 26) |
| BLE 송신(Stella) | 5초마다 `sent` 25, `write_fail` 0, `ring` 0~1, `connects` 1(재연결 없음) |
| BLE 수신(C33) | 5초마다 `rx` 25, `lost` 0, `failed` 0, `max_gap_ms` 210~220 |
| 유실 | `lost_total` 157 = 연결 전 `ring_drop` 157. 연결 뒤 둘 다 늘지 않음 |

결론: **Stella 앵커는 개시자 측거를 유지하면서 측정을 BLE로 바로바로(약 200ms 간격) C33에 보낼 수 있다.** 연결 중 유실은 없었다.

- 첫 시도에서는 BLE 연결 약 20초 뒤부터 측거가 모두 실패했다(`cb` 25인데 `ok` 0, `ring_drop`·`write_fail` 0이라 BLE는 정상). 태그 Stella 전원만 보조배터리에서 노트북 USB로 바꿔 다시 돌리자 끝까지 정상이었다. 태그가 쓰는 전류가 작아 보조배터리가 저전류 자동 꺼짐으로 출력을 끊었을 가능성이 크지만 확인하지 않았다. 그때 실패 status도 보지 못했다(지금 스케치는 `fail_st`로 찍는다).
- 연결을 찾는 동안에는 스캔 때문에 `[STAT]` 간격이 약 8초로 늘었다. 측거 주기는 그대로였다(8초에 `cb` 약 40).
- 링 버퍼가 가장 오래된 기록을 남겨서, 연결되면 6초 넘게 지난 거리 32개가 먼저 갔다. 실제 앵커 펌웨어는 반대로 오래된 기록을 버려야 한다.
- 안 본 것: 두 구간 밖의 5초 단위 값, 끊긴 뒤 다시 연결, 태그 여러 개, 받는 쪽을 중계 C33(Wi-Fi·HTTPS 같이)으로 바꾼 경우.

### 주의

- **두 UWB 라이브러리 모두 ArduinoBLE이 있어야 컴파일된다.** BLE를 쓰지 않는 예제도 `UWBSessionManager.hpp`가 `ArduinoBLE.h`를 include한다. PortentaUWBShield의 `library.properties`에는 이 의존성이 적혀 있지 않다.
- **C33용과 Stella용 스케치를 따로 둔다.** 두 라이브러리가 같은 include guard(`ARDUWB_H`)를 쓴다(계획서 C8).
- **공식 코어의 C33에서 UWB 측거 중 Wi-Fi를 켜면 측거가 멈추고 Wi-Fi도 연결되지 않는다.** Truesense가 SPI 버스 공유 때문이라고 답변했고([이슈 #12](https://github.com/Truesense-it/PortentaUWBShield/issues/12)), 우리 보드에서도 재현됐다(위 「C33 UWB 측거 중 Wi-Fi 송신 시험」). 함께 쓰려면 [`uwb_wifi_coex`](uwb_wifi_coex/README.md)의 패치 코어가 필요하다. BLE는 공식 코어에서도 측거와 함께 쓸 수 있다(위 「C33 UWB 측거 중 BLE 송신 시험」).
- **업로드 후 `UWBD IO GPIO Pin not supported 6` 로그와 세션 시작 실패가 보고되어 있다**([이슈 #5](https://github.com/Truesense-it/PortentaUWBShield/issues/5)). 우리 C33에서도 공식 1:1 예제로 재현됐고, `uwb_twr/` 스케치로 우회했다(위 「업로드와 1:1 측거 확인」).
- **공식 1:1 예제의 역할은 계획서 U2와 반대다.** 매뉴얼은 Stella가 Controller(`UWBTracker`), Shield가 Controlee(`UWBRangingControlee`)다. 세션 ID `0x11223344`, 주소 Stella `0x2222` ↔ Shield `0x1111`.
- **거리 단위**: 매뉴얼은 시리얼 모니터 거리를 mm로 설명하지만, Shield ↔ Stella 실측에서는 cm였다(위 「Shield ↔ Stella 거리 실측」). 실제보다 길게 나오고 그 차이가 거리에 따라 커진다.
