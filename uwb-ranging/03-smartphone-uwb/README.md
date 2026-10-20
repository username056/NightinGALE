# 스마트폰 UWB 연동 방법 조사

Jira: S15P31C101-58

스마트폰의 UWB를 외부 UWB 기기(Arduino 보드 등)와 연결해 거리를 재는 방법을 정리한다.

## 1. 연동 구조

스마트폰 UWB는 혼자서 상대를 찾지 못한다. BLE 같은 다른 통신으로 먼저 상대를 찾고 설정값을 주고받은 뒤에 UWB 레인징을 시작한다. 이 사전 교환을 OOB(Out-of-Band)라고 한다.

```
1. BLE 스캔으로 상대 기기 발견
2. BLE(GATT) 연결로 UWB 설정값 교환  ← OOB
   (내 주소, 채널과 프리앰블, 세션 ID, 세션 키)
3. 양쪽이 같은 설정으로 UWB 세션 시작
4. 거리(와 각도) 결과를 주기적으로 받음
5. 세션 종료. 다시 시작할 때는 설정값을 새로 교환
```

## 2. Android (Jetpack UWB)

| 항목 | 내용 |
|---|---|
| API | Jetpack 라이브러리 `androidx.core.uwb`로만 사용 가능 |
| 조건 | Android 12 이상, `PackageManager.hasSystemFeature("android.hardware.uwb")`가 true |
| 상대 기기 | IoT 기기와 레인징하려면 상대가 FiRa MAC 1.3을 따라야 함 |
| 역할 | Controller(채널 결정, 여러 상대 가능) / Controlee(Controller 하나에만 붙음) |
| 교환 값 | 로컬 주소, UwbComplexChannel(채널 + 프리앰블), 세션 ID, 세션 키 |
| 설정 | `RangingParameters`의 `uwbConfigType`(예: CONFIG_ID_1 = 1:1 DS-TWR), 갱신 주기 |
| 보안 | 정적 STS(8바이트 키) 또는 프로비저닝 STS(16바이트 키, Android 14 이상) |
| 결과 | Flow로 `RangingResultPosition`(거리, 방위각, 고도각) 수신 |

### 지원 기기 (Android 문서, 2025년 1월 기준)

| 제조사 | 기종 |
|---|---|
| Samsung | Galaxy Note20, S21 이후 Plus와 Ultra, Z Fold2 이후 |
| Google | Pixel 6 Pro 이후 Pro, Pixel Fold, Pixel Tablet |
| Motorola | Edge 50 Ultra |

### 제약

- 레인징을 시작하는 앱은 포그라운드 상태여야 한다. 기기가 백그라운드 레인징을 지원하면 예외다(`RangingCapabilities`로 확인).
- 앱이 백그라운드로 가면 세션은 유지되지만 결과를 받지 못한다. 다시 포그라운드로 오면 받는다.
- 백그라운드 레인징 미지원: Pixel 6 Pro, 7 Pro, Fold, Android 13 이하 Samsung.
- Android 13 이하에서는 MAC 주소와 정적 STS Vendor ID의 바이트 순서가 뒤집혀 처리되는 알려진 문제가 있다. 상대 기기 구현에서 순서를 맞춰야 한다.
- 개발자 옵션의 무선 관련 설정을 바꾸면 UWB가 불안정할 수 있다(Arduino 문서 권고).

### 코드 흐름 (Controlee 예)

```kotlin
val scope = uwbManager.clientSessionScope()          // 세션 준비, localAddress 생성
broadcastMyParameters(scope.localAddress)           // BLE로 내 주소 전달
val params = RangingParameters(
    uwbConfigType = RangingParameters.CONFIG_UNICAST_DS_TWR,
    sessionId = sessionId,
    sessionKeyInfo = key,
    complexChannel = partnerChannel,                 // Controller에게 받은 값
    peerDevices = listOf(UwbDevice.createForAddress(partnerAddress)),
    updateRateType = RangingParameters.RANGING_UPDATE_RATE_AUTOMATIC
)
scope.prepareSession(params).collect { result ->
    if (result is RangingResult.RangingResultPosition) {
        val meters = result.position.distance?.value
    }
}
```

## 3. iPhone (Nearby Interaction)

- iPhone 11 이후 기종(U1, U2 칩)이 UWB를 지원한다.
- Apple Nearby Interaction 프레임워크를 쓰고, 외부 액세서리와 연동하려면 Apple의 액세서리 프로토콜을 따라야 한다.
- Arduino Shield, Stella의 NearbyDemo 예제는 iOS 앱(NXP Trimensions AR, Qorvo Nearby Interaction)과 연결된다.

## 4. Arduino 보드와 연결하는 방법

| 방법 | 내용 | 난이도 |
|---|---|---|
| 데모 앱 사용 | Shield, Stella에 NearbyDemo를 올리고 NXP 또는 Truesense Android 데모 앱으로 연결 | 쉬움. 앱 수정 불가 |
| 직접 앱 개발 | Jetpack UWB 앱 + BLE GATT로 Arduino와 설정값 교환 규격을 직접 정의 | 어려움. 양쪽 값 형식을 맞춰야 함 |

- Arduino 문서 기준 NearbyDemo 호환 앱: iOS는 NXP Trimensions AR, Qorvo Nearby Interaction / Android는 NXP Android demo, Truesense Android demo.
- 직접 개발할 때는 Arduino 쪽 세션 ID, 주소(2바이트), 채널, 프리앰블, STS 키를 앱의 `RangingParameters`와 똑같이 맞춰야 한다.

## 5. 정리

- 스마트폰 UWB 연동은 "BLE로 찾고 설정 교환 → UWB로 거리 측정" 구조가 공통이다.
- Android는 Jetpack UWB만 쓸 수 있고, 앱이 화면에 떠 있어야 결과를 받는다.
- 먼저 데모 앱으로 폰과 보드 사이 거리 측정이 되는지 확인하고, 그다음 직접 앱을 만드는 순서가 안전하다.

## 확인 필요

- [ ] 사용할 갤럭시 기종에서 `android.hardware.uwb` 지원과 백그라운드 레인징 지원 값
- [ ] NearbyDemo의 BLE 설정 교환 형식이 공개되어 있는지(직접 앱에서 재사용 가능 여부)
- [ ] Jetpack 앱이 Controller일 때와 Controlee일 때 Arduino 쪽에서 모두 동작하는지

## 참고

- Android UWB 개발 문서: https://developer.android.com/develop/connectivity/uwb
- Jetpack UWB 샘플 앱: https://github.com/android/connectivity-samples (UwbRanging)
- Apple Nearby Interaction: https://developer.apple.com/documentation/nearbyinteraction
- Portenta UWB Shield User Manual(NearbyDemo): https://docs.arduino.cc/tutorials/portenta-uwb-shield/user-manual/
