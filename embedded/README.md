# embedded

아두이노 코드 (UWB, mmWave, LoRa, BLE 센서)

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

`cm`는 스케치가 붙인 글자이고 라이브러리가 알려준 단위가 아니다. 값의 크기로는 cm일 가능성이 높지만, 단위는 S15P31C101-307에서 줄자로 확정한다(계획서 C1).

원인 후보(미확인): 공식 Controller 예제의 SET_APP_CONFIG 패킷(`UWB_RX_LEVEL` 로그)에서 상대 주소가 `0x2222` 2바이트가 아니라 8바이트(`51 07 00 …`)로 나갔다. `UWBAppParamList::destinationMacAddr`이 주소 바이트를 복사하지 않고 생성자 인자의 포인터를 저장하기 때문으로 보인다. 이 상태에서 `RANGE_START`는 성공 응답 뒤 곧바로 `SESSION_STATUS_NTF`(상태 IDLE, 이유 `0x8D`)로 끝났다. 이 측정은 상대 보드 없이 한 것이다.

### C33 UWB 측거 중 Wi-Fi 송신 시험 (계획서 C15)

2026-10-29~30, Portenta C33 + UWB Shield(Controller) ↔ Stella(`uwb_twr/stella_controlee`)로 확인했다(S15P31C101-429). 시험 스케치는 [`uwb_wifi_coexist`](uwb_wifi_coexist/uwb_wifi_coexist.ino)이고, UWB 세션은 `uwb_twr/c33_controller`와 같다. 1초마다 `[STAT]`(측거 콜백 수 `cb`, 성공 수 `ok`, `WiFi.status()`, UDP 송신 결과)을 찍고, 200ms마다 PC의 [`udp_receiver.py`](uwb_wifi_coexist/udp_receiver.py)로 UDP를 보낸다. Wi-Fi 정보는 `arduino_secrets.example.h`를 `arduino_secrets.h`로 복사해 채운다.

| 순서 | 결과 |
|---|---|
| UWB만 (C에서 Wi-Fi가 실패한 뒤 구간) | 약 100초 동안 매초 `cb=5 ok=5`. 1분에 한두 번 실패(상태 `0x21`) |
| B: UWB 세션 시작 → 10초 뒤 Wi-Fi 연결 | `WiFi.begin()` 직후 UWB 쪽에 `uwb_uwbs_tml_data_rx failed`, `uwb_bus_io_irq_wait` 오류가 이어지고 이후 `cb=0`(측거 정지). Wi-Fi는 약 52초 뒤 `status=6`(DISCONNECTED)으로 실패. 핫스팟에는 잠깐 붙었다가 끊겼다. 안테나를 끼운 상태 1회, 안테나가 빠진 상태 2회 모두 Wi-Fi 시작과 함께 측거가 멈췄다 |
| C: Wi-Fi 연결 → UWB 세션 시작 | 미검증. 시험 장소(보안 사업장)에서 C33이 붙을 수 있는 2.4GHz WPA2-Personal 네트워크를 쓰지 못했다 |

결론: **UWB 측거 중에는 C33 내장 Wi-Fi를 쓸 수 없다.** 제조사 답변([이슈 #12](https://github.com/Truesense-it/PortentaUWBShield/issues/12), UWB Shield와 Wi-Fi 모듈이 같은 SPI 버스를 공유)과 같다. Wi-Fi를 먼저 연결하는 순서(C)는 확인하지 못했으므로, 앵커 A·B의 서버 전달은 Wi-Fi를 전제로 하지 않는다.

시험 중 확인한 것:

- **W.FL 안테나가 빠져 있으면** `ScanNetworks` 예제에서 MAC 주소는 읽히지만 네트워크가 0개로 나온다. 안테나를 끼우면 15~20개가 잡힌다. 안테나 없이 Wi-Fi·BLE를 켜면 모듈이 손상될 수 있으니 먼저 확인한다.
- **C33은 2.4GHz·WPA2-Personal만 연결된다.** 캠퍼스 `SSAFY`는 5GHz(채널 36)라 스캔에 나오지 않고, `WPA2 Enterprise` 네트워크는 `WiFi.begin(ssid, pass)`로 붙을 수 없다. 아이폰 핫스팟은 「호환성 최대화」를 켜야 2.4GHz로 잡힌다.
- **`WiFi.status()` 값**: 2 = SCAN_COMPLETED(검색만 하고 연결 못 함), 4 = CONNECT_FAILED, 6 = DISCONNECTED (코어 `lwIpWrapper/src/CNetIf.h`).
- **측거 상태 `0x21`**(거리 `0xFFFF`)은 상대 응답 없음(RX timeout)이다. 콜백은 5Hz로 오는데 `ok=0`이 계속되면 Stella가 멈춘 것이다. Stella를 리셋하거나 다시 업로드하면 돌아온다.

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

### 주의

- **두 UWB 라이브러리 모두 ArduinoBLE이 있어야 컴파일된다.** BLE를 쓰지 않는 예제도 `UWBSessionManager.hpp`가 `ArduinoBLE.h`를 include한다. PortentaUWBShield의 `library.properties`에는 이 의존성이 적혀 있지 않다.
- **C33용과 Stella용 스케치를 따로 둔다.** 두 라이브러리가 같은 include guard(`ARDUWB_H`)를 쓴다(계획서 C8).
- **C33에서 UWB 측거 중 Wi-Fi를 켜면 측거가 멈추고 Wi-Fi도 연결되지 않는다.** Truesense가 SPI 버스 공유 때문이라고 답변했고([이슈 #12](https://github.com/Truesense-it/PortentaUWBShield/issues/12)), 우리 보드에서도 재현됐다(위 「C33 UWB 측거 중 Wi-Fi 송신 시험」). BLE는 측거와 함께 쓸 수 있다(위 「C33 UWB 측거 중 BLE 송신 시험」).
- **업로드 후 `UWBD IO GPIO Pin not supported 6` 로그와 세션 시작 실패가 보고되어 있다**([이슈 #5](https://github.com/Truesense-it/PortentaUWBShield/issues/5)). 우리 C33에서도 공식 1:1 예제로 재현됐고, `uwb_twr/` 스케치로 우회했다(위 「업로드와 1:1 측거 확인」).
- **공식 1:1 예제의 역할은 계획서 U2와 반대다.** 매뉴얼은 Stella가 Controller(`UWBTracker`), Shield가 Controlee(`UWBRangingControlee`)다. 세션 ID `0x11223344`, 주소 Stella `0x2222` ↔ Shield `0x1111`.
- **거리 단위**: 매뉴얼은 시리얼 모니터 거리를 mm로 설명한다. 계획서 4.4는 cm로 추정했으므로 C1에서 실측으로 정한다.
