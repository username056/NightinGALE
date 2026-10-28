# 폰 UWB 연동 조사와 BLE 규격

- 작성일: 2026-10-28
- 작성자: 권영호
- Jira: S15P31C101-407 (PUB-01 S15P31C101-415, PUB-02 S15P31C101-416)
- 기준 문서: study 브랜치 `uwb-ranging/03-smartphone-uwb/README.md`, `docs/계획서/개발_계획서_UWB_위치추적.md` 8절(C10~C13), `docs/이전주제_인기척/개발_계획서_초안.md` 9.2
- 외부 출처: [androidx.core.uwb 릴리스 노트](https://developer.android.com/jetpack/androidx/releases/core-uwb), [Android UWB 가이드](https://developer.android.com/develop/connectivity/uwb), [Truesense-it/TSUwbDemo-Android](https://github.com/Truesense-it/TSUwbDemo-Android), [Truesense-it/StellaUWB](https://github.com/Truesense-it/StellaUWB) (NearbyDemo, NearbySessionManager)

간호사 폰이 환자 태그(Stella)와 UWB로 거리를 재려면 폰이 UWB를 지원해야 하고, 보드와 BLE로 세션 정보를 먼저 주고받아야 한다. 이 문서는 폰 지원 확인 절차, 쓸 라이브러리, 그리고 보드 펌웨어(NearbyDemo)가 실제로 쓰는 BLE 규격을 바이트 단위로 정리한다.

## 1. 폰 UWB 확인 절차

1. **기종**: Android 공식 목록 기준 Galaxy S21 이후 Plus·Ultra, Z Fold2 이후. 기본 모델(S24, S25)은 목록에 없다. 2026-10-28 기준 S26 Ultra(SM-S948N)와 S24+(SM-S926N)에서 확인했다.
2. **설정**: 설정 > 연결 > UWB 켜기. 개발자 옵션의 무선 설정은 건드리지 않는다.
3. **adb 확인**: `adb shell pm list features`에 `feature:android.hardware.uwb`가 나와야 한다. 삼성은 `feature:samsung.hardware.uwb`도 같이 나온다. `adb shell settings get global uwb_enabled`가 1이면 켜진 상태.
4. **앱에서 확인**: `UwbManager.isAvailable()`이 true인지, `RangingCapabilities`에서 지원 채널에 9가 있는지, 거리·각도 지원 여부, 최소 측거 간격, 백그라운드 측거 지원을 읽는다. 테스트 앱 `android/uwb-ble-test`의 "기능 확인" 탭이 이 일을 한다.
5. **보드와 측거**: Stella 또는 UWB Shield에 NearbyDemo 예제를 올리고 테스트 앱 "B 폰 역할"로 연결해 거리가 나오는지 본다. 보드가 없으면 폰 한 대를 "A 보드 역할"로 두고 폰끼리 확인한다.

## 2. 라이브러리와 SDK

### 앱 (Android)

| 항목 | 값 | 비고 |
|---|---|---|
| UWB | `androidx.core.uwb:uwb:1.0.0` | 2026-05 첫 정식 버전. 최신 1.1.0-alpha03(2026-10-07). Truesense 데모는 1.0.0-alpha08 + RxJava3 래퍼를 쓰지만 우리는 Kotlin 코루틴만 쓴다 |
| 최소 OS | Android 12 (API 31) | 팀 앱 minSdk 31과 같음 |
| 권한 | `UWB_RANGING`, `BLUETOOTH_SCAN`(neverForLocation), `BLUETOOTH_CONNECT`, `BLUETOOTH_ADVERTISE`(보드 흉내일 때만) | 모두 "근처 기기" 런타임 권한. 위치 권한 불필요 |
| feature | `android.hardware.uwb`, `android.hardware.bluetooth_le` | required=false로 두고 앱 안에서 안내 |
| BLE | Android 기본 BLE API (스캔, GATT 클라이언트) | 데모는 FastBLE 2.3.4를 쓰지만 불필요 |
| 음성인식 | Android `SpeechRecognizer`, 기기 내 인식 우선 | |
| 경보 | 전체 화면 알림, 포그라운드 서비스 | 푸시는 보류 |

Google 공식 샘플(connectivity-samples/UwbRanging)은 2025-07 보관 처리되었고 폰끼리 측거 예제라 보드 연동 참고로는 맞지 않는다.

### 보드 (임베디드 팀)

| 라이브러리 | 버전 | 폰 연동에 쓰는 부분 |
|---|---|---|
| StellaUWB | 1.0.3 | `examples/NearbyDemo` |
| PortentaUWBShield | 1.0.2 | `examples/NearbyDemo` (링크 오류 우회 필요, `embedded/README.md`) |
| ArduinoBLE | 2.1.0 | 두 라이브러리 모두 필수 |

NearbyDemo는 `UWBNearbySessionManager.begin("TS_DCU040")`로 시작하며 최대 5대 폰이 동시에 붙을 수 있다.

## 3. BLE OOB 규격 (NearbyDemo ↔ 폰)

보드가 GATT 서버(peripheral), 폰이 클라이언트(central)다. 보드는 아래 서비스 UUID를 광고하고 로컬 이름을 `TS_DCU040`(또는 TS_DCU150, NXP_SR040, NXP_SR150, NXP_SR160)으로 둔다.

| 역할 | UUID |
|---|---|
| 서비스 (NUS) | `6E400001-B5A3-F393-E0A9-E50E24DCCA9E` |
| RX 특성 (폰 → 보드, Write / WriteWithoutResponse) | `6E400002-B5A3-F393-E0A9-E50E24DCCA9E` |
| TX 특성 (보드 → 폰, Notify) | `6E400003-B5A3-F393-E0A9-E50E24DCCA9E` |
| CCCD | `00002902-0000-1000-8000-00805F9B34FB` |

보드는 iOS용 서비스 `48FE3E40-…`도 같이 올리지만 Android는 쓰지 않는다.

### 3.1 메시지

폰 → 보드 (RX에 write):

| ID | 길이 | 뜻 |
|---|---|---|
| `0xA5` | 1 | Initialize (Android) |
| `0x0B` + UwbPhoneCfg | 1 + 14 | Configure and start |
| `0x0C` | 1 | Stop |

보드 → 폰 (TX notify):

| ID | 길이 | 뜻 |
|---|---|---|
| `0x01` + UwbDevCfg | 1 + 18 | 보드 정보와 UWB 주소 |
| `0x02` | 1 | UWB 세션 시작됨 |
| `0x03` | 1 | UWB 세션 중지됨 |

### 3.2 순서

1. 폰이 연결하고 TX 알림을 구독(CCCD 0x0001)한다.
2. 폰이 `A5`를 쓴다.
3. 보드가 `01` + UwbDevCfg(18B)를 알린다. 여기에 보드의 UWB 주소 2바이트가 있다.
4. 폰이 컨트롤리 세션 스코프를 열어 자기 주소를 얻고, 세션 ID(랜덤 int)를 정한 뒤 `0B` + UwbPhoneCfg(14B)를 쓴다.
5. 쓰기 성공 후 폰은 `prepareSession`으로 측거를 시작한다(데모는 100ms 뒤). 보드는 컨트롤러·이니시에이터로 세션을 열고 `02`를 알린다.
6. 끝낼 때 폰이 `0C`를 쓰고 보드가 `03`을 알린다. BLE가 끊기면 보드가 세션을 정리한다.

### 3.3 UwbDevCfg (보드 → 폰, 18바이트, 빅엔디안)

| 오프셋 | 크기 | 필드 |
|---|---|---|
| 0 | 2 | spec major (`01 00`) |
| 2 | 2 | spec minor (`00 00`) |
| 4 | 2 | chip id |
| 6 | 2 | chip firmware |
| 8 | 3 | middleware 버전 |
| 11 | 4 | 지원 프로필 비트마스크 (bit 1 = CONFIG_UNICAST_DS_TWR) |
| 15 | 1 | 지원 역할 비트 (bit 0 = 컨트롤러) |
| 16 | 2 | **보드 UWB 주소** |

### 3.4 UwbPhoneCfg (폰 → 보드, 14바이트, 빅엔디안)

| 오프셋 | 크기 | 필드 | 값 |
|---|---|---|---|
| 0 | 2 | spec major | `01 00` (short 256) |
| 2 | 2 | spec minor | `00 00` |
| 4 | 4 | 세션 ID | 랜덤 int |
| 8 | 1 | 프리앰블 인덱스 | 10 (계획서는 12, C12 확인) |
| 9 | 1 | 채널 | 9 |
| 10 | 1 | 프로필 ID | 1 (CONFIG_UNICAST_DS_TWR) |
| 11 | 1 | 보드 역할 | `0x01` (컨트롤러) |
| 12 | 2 | **폰 UWB 주소** | 컨트롤리 스코프의 localAddress |

데모 Java 코드의 주석은 리틀엔디안이라고 적혀 있으나 실제 코드는 빅엔디안이다. 주소 2바이트는 그대로 쓴다(Android 14 이상). Android 13 이하에서는 바이트 순서가 뒤집히는 알려진 문제가 있다.

## 4. UWB 세션 파라미터 (Jetpack)

```kotlin
RangingParameters(
    uwbConfigType     = RangingParameters.CONFIG_UNICAST_DS_TWR,   // 1
    sessionId         = 세션 ID,                                     // PhoneCfg와 같은 값
    subSessionId      = 0,
    sessionKeyInfo    = byteArrayOf(0x8, 0x7, 0x1, 0x2, 0x3, 0x4, 0x5, 0x6), // 펌웨어 고정 키 (VendorID 2B + STS IV 6B)
    subSessionKeyInfo = null,
    complexChannel    = UwbComplexChannel(9, 프리앰블),
    peerDevices       = listOf(UwbDevice(UwbAddress(보드 주소))),
    updateRateType    = RangingParameters.RANGING_UPDATE_RATE_FREQUENT,
)
```

- 세션 스코프(`controleeSessionScope()`)는 주소를 얻는 데 쓴 것과 같은 객체로 `prepareSession`을 호출해야 한다. 스코프를 새로 열면 주소가 바뀐다.
- 결과는 `RangingResult.RangingResultPosition`으로 오고 `position.distance.value`가 미터(Float)다. 칩은 cm 정수로 보고하므로 0.01m 단위로만 바뀐다. 각도는 폰이 지원할 때만 온다.
- 그 밖에 `RangingResultInitialized`, `RangingResultPeerDisconnected(reason)`, `RangingResultFailure(reason)`가 온다.

## 5. 위험과 미확인 항목

| 항목 | 내용 | 계획서 |
|---|---|---|
| 폰 ↔ 환자 태그 측거 | 계획서는 폰과 고정 앵커 측거만 다룬다. Stella가 앵커 세션에 응답하면서 폰과도 세션을 열 수 있는지 미확인 | 8.1 |
| 다인실 동시 측거 | 폰 컨트롤리는 컨트롤러 하나에만 붙는다. 환자 여럿이면 세션 여러 개 또는 1초씩 순환. 폰이 CONFIG_MULTICAST_DS_TWR(2)을 지원하므로 멀티캐스트도 선택지 | C10 |
| 프리앰블 | 데모 10, 계획서 12. S26 Ultra 컨트롤러 기본값은 12 | C12 |
| Jetpack 버전 차이 | 데모 alpha08과 정식 1.0.0 사이 API 변화. 1.0.0에 RangingResultFailure, isAvailable, 가용성 콜백이 추가됨 | C13 |
| 백그라운드 측거 | S26 Ultra는 `isBackgroundRangingSupported`가 true. 실제로 화면 꺼진 상태에서 이어지는지는 측거 테스트에서 확인 | |
| Arduino 공식 매뉴얼 | Android 앱 안내 페이지를 읽어오지 못함. study 문서의 NXP·Truesense 데모 앱 안내로 대체 | |
