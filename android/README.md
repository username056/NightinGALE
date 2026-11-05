# android

스마트폰 앱 폴더. Gradle 프로젝트 세 개가 나란히 있다. Android Studio에서는 각 폴더를 따로 연다.

| 폴더 | 내용 | Android Studio에서 열 경로 |
|---|---|---|
| `staff-app/` | NightinGALE Staff 간호사 앱 (패키지 `com.nightingale.staff`). 실제 제품 코드 | `android/staff-app` |
| `uwb-ble-test/` | 폰 UWB·BLE 확인용 테스트 앱 (패키지 `com.nightingale.uwbtest`). 보드 없이 폰 두 대로 측거 확인 | `android/uwb-ble-test` |
| `speech/` | 온디바이스 STT·화자 분리. 라이브러리 `speech-core` 와 Fold5 벤치마크·Nemotron 테스트 앱. [README](speech/README.md) | `android/speech` |
- 세 프로젝트는 Gradle 래퍼와 버전 카탈로그가 같다 (AGP 9.4.1, Kotlin 2.2.10, Compose BOM 2025.12.00, minSdk 31, targetSdk 37). `speech`·`staff-app` 은 sherpa-onnx 등 음성 처리용 항목을 더한다.
- `staff-app` 은 `speech/speech-core` 를 소스로 포함한다. debug 빌드는 arm64·x86_64, release 빌드는 arm64 만 넣는다. 에뮬레이터 모델은 `push_device.py --pkg com.nightingale.staff` 로 넣는다.
- `uwb-ble-test`의 B 폰 역할 코드(`PhoneClient.kt`, `UwbRanger.kt`, `NusProtocol.kt`)는 실제 보드 규격과 같아 `staff-app`으로 옮겨 쓴다.
- 빌드: 각 폴더에서 `gradlew.bat assembleDebug`. `local.properties`(SDK 경로)는 폴더마다 Android Studio가 만든다.
- 관련 문서: `docs/안드로이드/`
