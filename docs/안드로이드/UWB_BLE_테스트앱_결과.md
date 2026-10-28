# UWB·BLE 테스트 앱과 실제 폰 확인 결과

- 작성일: 2026-10-28
- 작성자: 권영호
- Jira: S15P31C101-408 (UBT-01~06 S15P31C101-417~422)
- 앱 위치: `android/uwb-ble-test/` (팀 앱 `android/staff-app`과 별도의 Gradle 프로젝트)

보드가 아직 없어서, 폰 한 대가 보드(NearbyDemo) 역할을 대신하고 다른 폰이 간호사 폰 역할을 하는 테스트 앱을 만들었다. "B 폰 역할" 코드(`PhoneClient.kt`, `UwbRanger.kt`, `NusProtocol.kt`)는 실제 보드 규격 그대로라 팀 앱에 옮겨 쓸 수 있다.

## 1. 테스트 앱 구성

| 탭 | 역할 | 하는 일 |
|---|---|---|
| 기능 확인 | 둘 다 | 기기, 권한 4개, BLE 어댑터, `UwbManager.isAvailable()`, RangingCapabilities |
| A 보드 역할 | 폰 A | NUS GATT 서버 + 서비스 UUID 광고. `0xA5` → `0x01`+DevCfg, `0x0B` → 컨트롤러 측거 시작 + `0x02`, `0x0C` → 중지 + `0x03` |
| B 폰 역할 | 폰 B | 스캔 → GATT 연결 → 알림 구독 → `0xA5` → DevCfg 수신 → 컨트롤리 세션 → `0x0B` → 측거 |
| 수동 모드 | 둘 다 | BLE 없이 주소를 손으로 입력해 UWB만 확인 |

소스: `AppController`(전역 상태), `Capabilities`(기능 확인), `BoardEmulator`(A), `PhoneClient`(B), `UwbRanger`(Jetpack UWB 세션), `NusProtocol`(규격·바이트 변환), `AppLog`, `MainActivity`(Compose 화면, @Preview 7개).

빌드: `android/uwb-ble-test`에서 `gradlew.bat assembleDebug`. APK는 `app/build/outputs/apk/debug/app-debug.apk`. 사용 순서는 같은 폴더의 `README.md`.

## 2. Galaxy S26 Ultra (SM-S948N) 확인 결과

- Android 17 (API 37), One UI 9, Google Play 서비스 26.40
- 권한 4개 허용, UWB 켜짐, `feature:android.hardware.uwb` 있음 (+ `feature:samsung.hardware.uwb`, `bluetooth_le.channel_sounding`)

| 항목 | 값 | 의미 |
|---|---|---|
| UWB isAvailable() | 예 | Jetpack UWB로 측거 가능 |
| 지원 채널 | 9 | 계획서 채널 9와 일치. 5는 없음 |
| 지원 configId | 1, 2, 4, 5 | 유니캐스트·멀티캐스트 DS-TWR 모두 가능. 다인실(C10)에 멀티캐스트 선택지 |
| 지원 NTF config | 0, 1, 2, 3 | 근접 범위 알림 설정 가능 |
| 지원 slot (ms) | 1, 2 | |
| 지원 update rate | 1, 2, 3 | AUTOMATIC, INFREQUENT, FREQUENT |
| 최소 측거 간격 (ms) | 1 | |
| 거리 지원 | 예 | |
| 방위각 / 고도각 | 아니오 / 아니오 | **거리만 잰다. 방향은 못 구한다** |
| 백그라운드 측거 | 예 | 화면 꺼진 상태 측거 가능성 있음. 실측 필요 |
| 간격 재설정 | 예 | |
| 컨트롤러 기본 채널 / 프리앰블 | 9 / 12 | 계획서가 폰 세션에 정한 12와 일치 |
| 로컬 주소 예 | 81:44 (컨트롤리), A4:63 (컨트롤러) | 세션 열 때마다 바뀜 |

BLE: 광고·스캔·확장 광고·2M PHY·Coded PHY 모두 지원. "A 보드 역할" 시작 시 GATT 서버가 열리고 NUS 서비스 UUID 광고가 정상 시작됨(로그 `GATT 서버 열림`, `BLE 광고 시작`).

## 3. Galaxy S24+ (SM-S926N) 확인 결과

- Android 16, UWB 기능 있음, UWB 켜짐
- 앱 설치 후 실행 즉시 `UWB isAvailable() = 예`

세부 RangingCapabilities는 기능 확인 탭에서 확인 가능 (문서에는 미기록).

## 4. 두 폰 사이 측거 (UBT-06)

- 절차: S26 Ultra에서 "A 보드 역할 시작", S24+에서 "스캔 시작" → NUS 기기 "연결" → 두 폰 측거 카드에 거리 표시.
- 측정 결과 수치(거리, 갱신 속도 Hz, 오차)는 담당자가 직접 측정했으며 이 문서에는 아직 적지 않았다. 측정값을 채울 자리:

| 실제 거리 | 표시값 (S26 Ultra) | 표시값 (S24+) | 갱신 속도 |
|---|---|---|---|
| 1 m | | | |
| 3 m | | | |

## 5. 프로젝트에 미치는 영향

- **각도 미지원**: 간호사 폰은 환자까지의 거리만 안다. "어느 방향의 환자인지"는 폰으로 못 구하고 서버의 앵커 삼변측량이 맡는다. 현재 설계와 맞다.
- **채널 9만 지원**: 보드 세션도 채널 9로 고정하면 된다.
- **멀티캐스트 지원**: 다인실에서 환자 여럿을 한 세션으로 재는 선택지가 생겼다. 보드 쪽 지원 여부는 임베디드 팀 확인 필요.
- **거리 정밀도**: 칩은 cm 정수로 보고하고 실제 오차는 ±10cm 안팎. 방문 시작 판정(1.5m)은 몇 개 평균 또는 유지 시간으로 흔들림을 걸러야 한다.
- **에뮬레이터**: Android 17 에뮬레이터는 가상 UWB 스택이 있어 `isAvailable()`이 true로 나오지만 실제 전파는 없다. 앱이 터지지 않는지 확인하는 용도로만 쓴다.
