# UWB BLE Test

Galaxy 폰에서 UWB와 BLE가 되는지, 그리고 폰끼리 UWB 측거가 되는지 확인하는 테스트 앱.
보드(Arduino Stella / Portenta UWB Shield)가 없을 때 폰 한 대가 보드 역할을 대신한다.

- 라이브러리: `androidx.core.uwb:uwb:1.0.0` (Jetpack UWB), Android 기본 BLE API
- BLE OOB 규격: Truesense NearbyDemo / TSUwbDemo-Android와 동일 (NUS UUID, 0xA5 / 0x0B / 0x0C, 0x01 / 0x02 / 0x03)
- 최소 Android 12 (API 31). UWB 지원 폰: Galaxy S21+ 이후 Plus·Ultra, Z Fold2 이후. S26 Ultra 확인 대상.

## 화면

| 탭 | 역할 | 하는 일 |
|---|---|---|
| 기능 확인 | 둘 다 | 기기, 권한, BLE 어댑터, UWB `isAvailable()`, RangingCapabilities(채널, configId, 각도, 최소 간격) |
| A 보드 역할 | 폰 A | NUS GATT 서버 + 서비스 UUID 광고. 0xA5 → DevCfg(내 UWB 주소) 응답, 0x0B → 컨트롤러 측거 시작 |
| B 폰 역할 | 폰 B | 스캔 → GATT 연결 → 알림 구독 → 0xA5 → DevCfg 수신 → 컨트롤리 세션 → 0x0B → 측거. 실제 간호사 앱 흐름과 같다 |

두 역할 탭 아래에는 BLE 없이 UWB만 확인하는 **수동 모드**가 있다. 두 폰 모두 "내 주소 만들기"를 누르고 서로의 주소를 상대 주소 칸에 입력한 뒤 "측거 시작"을 누른다.

## 폰 두 대로 테스트하는 순서

1. 두 폰 모두 설정 > 연결에서 **UWB 켜기**, 블루투스 켜기.
2. 앱 설치 후 첫 실행에서 권한 4개(근처 기기 관련) 모두 허용. "기능 확인" 탭에서 `UWB isAvailable()`이 **예**인지 본다. 지원 채널에 **9**가 있어야 한다.
3. 폰 A: "A 보드 역할" 탭 → "보드 역할 시작". 광고가 "광고 중"이 되면 대기.
4. 폰 B: "B 폰 역할" 탭 → "스캔 시작". 목록에서 폰 A(`NUS` 표시)를 찾아 "연결".
5. 두 폰 모두 측거 카드에 거리(m)가 올라오면 성공. 폰을 움직여 거리가 따라오는지, 수신 속도가 몇 Hz인지 본다.
6. 폰 B에서 "중지(0x0C) + 끊기"로 정리.

### 안 될 때 바꿔 볼 것

- 폰 A의 "폰 B가 보낸 채널/프리앰블 사용"을 끄고, 폰 B의 채널/프리앰블을 폰 A 기능 확인 탭의 "컨트롤러 기본 채널/프리앰블" 값으로 맞춘다.
- 폰 B의 프리앰블을 10 ↔ 12로 바꿔 본다 (계획서 C12 항목).
- BLE가 의심되면 폰 B의 "필터 없이 모든 BLE 기기 보기"를 켜고 스캔이 되는지 본다.
- 로그는 화면 아래 패널과 Logcat 태그 `UwbBleTest`에 같이 남는다.

## 스텔라 탭: 스텔라 보드와 주소 고정 측거 (Android 16)

Android 16의 `android.ranging` API로 내 주소를 고정해 Arduino Stella와 직접 측거한다. 보드 스케치는 `embedded/uwb/stella_tag_phone`(폰 한 대), `embedded/uwb/stella_two_phones`(폰 두 대 동시).

| 항목 | 폰 1 | 폰 2 (동시 측거 확인용) |
|---|---|---|
| 내 주소 | 44:44 (기본값) | 55:55 |
| 상대 주소 | 33:33 | 33:33 |
| 세션 ID | 0x4E470002 | 0x4E470003 |
| 채널 | 9 | 9 |
| 프리앰블 | 10 | 11 |
| 역할 | 컨트롤러 | 컨트롤러 |

- 한국 폰은 채널 5가 막혀 있어(UciStatusRegulationUwbOff) 채널 9만 된다. 보드 스케치도 채널 9로 맞춘다.
- 동시 세션은 프리앰블 코드가 달라야 섞이지 않는다. 채널 9에서 쓸 수 있는 코드는 9·10·11·12.
- 방위각·고도각은 API가 라디안으로 주므로 앱이 도로 바꿔 보여 준다.
- 확인: 보드 시리얼(115200)에 `# uwb A <cm>` / `# uwb B <cm>`가 번갈아 찍히면 두 폰 동시 측거 성공.

## 빌드

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleDebug
```

APK: `app\build\outputs\apk\debug\app-debug.apk`
