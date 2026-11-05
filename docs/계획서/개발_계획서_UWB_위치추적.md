# UWB 위치추적 개발 계획서 — 고정 앵커 3개 구성

범위: 구매한 Arduino Stella 2개, Portenta C33 + UWB Shield 2개, UWB 지원 Android 폰(교보재 신청서에 없음 — SSAFY 대여 확인 필요)으로 **태그 1개와 간호사 폰의 실내 위치를 cm 단위로 구하는 것**까지. 이상 패턴·낙상·차팅은 다루지 않는다. 서버 기술은 미정이라 서버 쪽은 "받는 데이터 형식"과 "위치 계산 규칙"까지만 적는다.

라이브러리 사실은 Truesense 공개 소스(PortentaUWBShield 1.0.2, StellaUWB 1.0.3)와 Truesense Android 데모(TSUwbDemo-Android)를 직접 읽고 적었다. 소스에 없는 것은 "확인 필요"로 표시했다.

---

## 1. 목적과 서비스 연결

UWB 측거에서 얻은 거리와 품질 정보를 병동 도면 좌표로 변환하고, 환자 위치·경로, 출입문 접근·이탈 판정, 간호사 근접 환자 선택에 제공한다. 장치·앱·서버·화면이 같은 좌표·시각·식별자를 사용하도록 한다.

| 프로젝트 기능 | UWB 파트가 제공할 것 | 연동 파트 책임 |
|---|---|---|
| 낙상 위치·환자 식별 보조 | 환자 좌표·구역·측정 시각·유효성 | 낙상 담당이 mmWave·충격과 결합. 같은 구역이라는 이유만으로 환자 확정 금지 |
| 이상 이동 패턴 | 유효한 환자 경로, 누락 구간·품질 | AI 담당이 기준선·변화 분석. 측정 중단을 활동 감소로 해석하지 않음 |
| 출입문 접근·이탈 | 좌표·구역·데이터 나이, 경계 설정 버전 | 판정 서버가 접근·통과·복귀·외출 허가 규칙 적용 |
| 근접 환자 선택·방문 | 폰–환자 거리 또는 같은 시각 기준 상대 위치, 선택 신뢰 상태 | 앱이 후보 확인, 1.5m·30초 방문 조건 적용. 차팅 시작·확정은 차팅 담당 |
| 관제 화면 | 환자·폰 좌표와 유효 상태 | 화면이 현재값·과거값·미상을 구분 |

좌표 기반 폰–환자 거리는 두 위치 오차의 영향을 받는다. 직접 UWB 근접 측거와 동등하다고 가정하지 않고, 근접 선택 정확도를 별도로 검증한다.

## 2. 구성: 고정 앵커 3 + 태그 1

평면 위치를 하나로 정하려면 위치를 아는 고정점 3개와의 거리가 필요하다(삼변측량). 2개면 거울상 후보가 남고, 1개면 원 위 어딘가다.

| 노드 | 보드 | 칩 | 고정/이동 | 전원 | 서버 연결 |
|---|---|---|---|---|---|
| 앵커 A | Portenta C33 + UWB Shield #1 | NXP SR150 (AoA 가능) | 고정 | 5V 어댑터 | Wi-Fi HTTPS로 서버에 직접 (공존 패치 코어, C15) |
| 앵커 B | Portenta C33 + UWB Shield #2 | SR150 | 고정 | 5V 어댑터 | 앵커 A와 같음. 앵커 C의 BLE 기록도 받아 함께 올림(중계) |
| 앵커 C | Arduino Stella #1 | SR040 (거리만) | 고정 | USB 급전(CR2032 제거) | BLE → 앵커 B(중계 C33) → 서버. 예비: BLE → 노트북 → 서버 |
| 태그 | Arduino Stella #2 | SR040 | 환자 착용 | CR2032 | 없음(앵커가 대신 올림) |
| 간호사 폰 | UWB 지원 Android 폰(대여 확인 필요) | 폰 내장 UWB | 이동 | – | 앱이 Wi-Fi/LTE로 직접 |

| 배치 규칙 | 내용 |
|---|---|
| 삼각형 | 앵커 3개를 일직선에 놓지 않는다 |
| 초기안 | A 입원실 입구, B 출입문, C 복도 반대쪽 벽 |
| 높이·방향 | 벽 1.5m, UWB 모듈 면이 복도를 향하게, 앞 20mm 안에 금속 없음 |
| 확정 시점 | 성능 테스트 후 |
| 좌표 | 줄자로 재서 서버 설정에 입력 |

---

## 3. 라이브러리와 구현 가능성

### 3.1 세션 클래스

| 클래스 | Shield | Stella | Role / Type | 모드 |
|---|---|---|---|---|
| `UWBRangingController` | ○ | 헤더만 | INITIATOR / CONTROLLER | 1:1 |
| `UWBRangingControlee` | ○ | ○ | RESPONDER / CONTROLEE | 1:1 |
| `UWBRangingOneToMany` | ○ | ○ | INITIATOR / CONTROLLER | 1:N 멀티캐스트(예제 주석 최대 8, 타입 상수 `MAX_RESPONDERS=12`) |
| `MulticastResponder` | – | ○ | RESPONDER / CONTROLEE | 멀티캐스트 참가자 |
| `UWBMultiSessionAnchor` | ○ | – | **RESPONDER / CONTROLEE** | 1:1, 세션별 preamble |
| `UWBMultiSessionTag` | – | ○ | **INITIATOR / CONTROLLER** | 1:1 |
| `UWBTracker` | – | ○ | 기본 INITIATOR, 인자로 RESPONDER 가능 | 1:1 |
| `NearbySession` / `UWBNearbySessionManager` | ○ | ○ | 보드 INITIATOR/CONTROLLER, 폰 controlee | 폰 ↔ 보드, BLE로 파라미터 교환 |

주의: `MultiSessionAnchor`가 응답자, `MultiSessionTag`가 개시자다. 이름과 반대.

### 3.2 호출 순서 (모든 예제 공통)

| 순서 | 호출 | 내용 |
|---|---|---|
| 1 | `UWB.registerRangingCallback(handler)` | 측정 콜백 등록. `begin()` 전에 |
| 2 | `UWB.begin()` | 스택 시작, 로그는 Serial |
| 3 | `while (UWB.state() != 0) delay(10);` | 초기화 대기 |
| 4 | `UWBRangingOneToMany sess(ID, myMac, peerList);` | 세션 객체. 생성자가 기본값 세팅 |
| 5 | `UWBSessionManager.addSession(sess);` | 등록. 보드당 최대 5세션 |
| 6 | `sess.init();` | 파라미터 적용 |
| 7 | `sess.start();` | 시작 → `handler(UWBRangingData&)`로 수신 |

### 3.3 구현 가능성 — 필요한 기능마다 근거

| 필요한 기능 | 근거 | 판정 |
|---|---|---|
| Shield ↔ Stella 1:1 거리 측정 | 공식 예제 `UWB_RangingController`(Shield) ↔ `UWB_RangingControlee`(Stella)가 그대로 짝. 판매처 표기 정확도 <±10cm | **가능** (예제 그대로) |
| 앵커 1개가 여러 상대와 측정(1:N) | `UWB_OneToMany`(Shield·Stella 모두) + `UWB_MulticastResponder`(Stella) 예제 존재 | **가능** |
| Stella를 고정 앵커(개시자)로 사용 | Stella 라이브러리에 `UWBRangingOneToMany`·`UWBTracker`(INITIATOR) 포함, 예제 있음 | **가능** |
| 태그가 앵커 3개와 동시에 측정 | 세션 관리자가 보드당 5세션 지원. 그러나 "응답자 세션 3개 동시" 예제는 없음 | **확인 필요(C2)**. 안 되면 태그가 개시자로 한 세션에서 3개 측정(4.2 대안) → 어느 쪽이든 가능 |
| 동시 세션 간 간섭 회피 | preamble code 9·10·11·12로 세션 구분(MultiSession 예제가 이 방식) | **가능**, 단 4세션이 상한 |
| 측정값 읽기 | `UWBRangingData` → `twr_mesr.distance/status/nlos/rssi/aoa` 공개 구조체 | **가능** |
| 3점 삼변측량 | 수학적으로 확정. 인기척 개발 계획서 9.6.4 가우스–뉴턴 코드 재사용 | **가능** |
| 앵커 A·B → 서버 | 공식 코어의 C33 내장 Wi-Fi는 UWB Shield와 SPI를 공유해 측거 중 사용 불가(C15 실측). 패치 코어(`embedded/uwb_wifi_coex`)에서 Stella 짝과 측거를 유지한 채 서버에 HTTPS 전송 34.5분, TLS 재연결 2번, 실패 0(S15P31C101-583) | **가능**: Wi-Fi HTTPS로 직접. 공존 패치 코어 필요 |
| 앵커 C(Stella) → 서버 | Wi-Fi 없음. Stella가 개시자 측거를 유지한 채 BLE로 C33에 200ms마다 기록 전송 17분, 유실 0(S15P31C101-587). 중계 C33이 UWB 측거·HTTPS 전송·BLE 수신을 함께 약 49분, TLS 재연결 2번, 유실 0(S15P31C101-588) | **가능**: BLE → 앵커 B(중계 C33) → 서버. 예비는 BLE → 노트북 → 서버 |
| 폰 ↔ 앵커 1:1 측정 | Truesense Android 데모 + 보드 `NearbyDemo`가 공개 소스로 존재. Jetpack `androidx.core.uwb` | **가능** (대여 폰 실물 확인) |
| 폰이 앵커 3개와 동시 측정 | Android 문서: controlee는 controller 1개에만 붙음 → 세션 3개 동시 유지 필요 | **확인 필요(C10)**. 대안 3개(8.2) |
| AoA(각도) | SR150 칩·데이터시트는 지원. 라이브러리 구조체에 `aoa_azimuth` 필드 있음. 실제 값은 미확인 | **보조로만**. 없어도 3점 측위는 됨 |

종합: **태그 위치(핵심)는 공개 예제 조합으로 구현 가능하다.** 유일한 분기는 "태그 다중 세션"이고, 안 돼도 태그를 개시자로 바꾸면 된다. **폰 위치는 앵커 1개까지는 확실**하고, 3개 동시는 확인 뒤 대안으로 간다. 라이브러리 본체가 바이너리(.a)라 내부 수정은 못 하지만, 필요한 기능이 모두 공개 클래스·파라미터 안에 있다.

---

## 4. 주고받는 데이터

### 4.1 공중에서 오가는 것

DS-TWR은 **거리를 전송하지 않는다.** 3회 교환의 **송수신 시각**만 오가고, 거리는 각 칩이 계산해 **양쪽 보드 콜백**에 통지한다. SP3 프레임은 페이로드가 없어 우리 데이터를 실을 수 없다.

| 순서 | 송신 | 수신 | 내용 |
|---|---|---|---|
| 1 | 개시자(앵커) | 응답자(태그) | poll |
| 2 | 응답자 | 개시자 | response |
| 3 | 개시자 | 응답자 | final |
| 4 | – | – | 양쪽 칩이 ToF 계산 → `distance` |

### 4.2 세션 배치 (앵커 3 + 태그 1 + 폰)

기본안: **앵커가 개시자, 태그·폰이 응답자.** 거리가 앵커에 모이고 앵커가 서버로 올린다.

| 세션 | 개시자 | 응답자 | 클래스(개시자 / 응답자) | 세션 ID | preamble |
|---|---|---|---|---|---|
| S_A | 앵커 A (0x00A1) | 태그 (0x0021) | `UWBRangingOneToMany` / `MulticastResponder` | 0x000A0001 | 9 |
| S_B | 앵커 B (0x00B1) | 태그 | 같음 | 0x000B0001 | 10 |
| S_C | 앵커 C (0x00C1, Stella) | 태그 | Stella `UWBRangingOneToMany` / `MulticastResponder` | 0x000C0001 | 11 |
| S_P | 앵커 A·B·C | 폰(controlee) | `NearbySession` / Jetpack UWB | 폰이 생성 | 12 (앱에서 지정) |

대안(C2가 안 될 때): **태그가 개시자.**

| 항목 | 내용 |
|---|---|
| 태그 | `UWBRangingOneToMany`, 응답자 목록 = 앵커 A·B·C → 한 콜백에 거리 3개 |
| 앵커 A·B | `UWBRangingControlee` |
| 앵커 C | `MulticastResponder` |
| 서버 전달 | 태그가 거리 3개를 BLE 광고에 실음 → 앵커 A(C33 BLE 스캔)가 받아 서버로 |
| 장점 | 세션 1개라 preamble 충돌 없음, 세 거리의 시각이 같음 |

### 4.3 보드 콜백 — `UWBRangingData`

| 메서드 | 내용 |
|---|---|
| `measureType()` | 1 = TWO_WAY |
| `available()` | 측정 개수. OneToMany면 응답자 수 |
| `twoWayRangingMeasure()` | `twr_mesr*` 배열 |
| `sessionHandle()` | 세션 구분 |
| `seqCtr()` | 알림 순번, 유실 감지 |
| `currRangeInterval()` | 현재 주기(ms) |

### 4.4 측정 1건 — `uwb::twr_mesr`

| 필드 | 타입 | 내용 | 단위·범위 |
|---|---|---|---|
| `peer_addr[8]` | uint8[8] | 상대 MAC (SHORT는 앞 2B) | |
| `status` | uint8 | **0 = 성공** | |
| `nlos` | uint8 | 비가시선 플래그 | 0/1. 몸 가림뿐 아니라 모듈 방향만 바뀌어도 1이 되고 거리 오차와 맞지 않음. 쓰지 않음(C5) |
| `distance` | uint16 | 거리. **0xFFFF = 실패** | cm (U2 실측). 편향은 회차마다 다름: U2 1·2·3m +17·+27·+56~60, U3 0·+16·−6 |
| `rssi` | uint8 | 수신 세기 | 기본 설정에서는 0, `RssiReporting`=1이면 147~164(음수 dBm × 2로 추정). 기록만 함(C5) |
| `aoa_azimuth`, `aoa_elevation` | int16 | 상대 방향 (SR150 앵커만) | Q9.7 도로 추정. 방위각만 나오고 ±60°에서 막히며, C33을 돌려도 실제 각도를 따라가지 않음. 쓰지 않음(C4) |
| `aoa_*_fom` | uint8 | 각도 신뢰도 | 방위각 fom은 모든 조건에서 늘 100 |
| `slot_index` | uint8 | 슬롯 번호 | |

유효 규칙: `status == 0 && distance != 0xFFFF`.

### 4.5 폰 ↔ 앵커 BLE 교환 (Truesense 데모 기준)

BLE 서비스 `6E400001-B5A3-F393-E0A9-E50E24DCCA9E`, 쓰기 `6E400002…`, 알림 `6E400003…`.

| 방향 | 메시지 | 필드 |
|---|---|---|
| 앵커 → 폰 | `UwbDevCfg` | spec 버전 2+2B, chipId 2B, FW 2B, MW 3B, 지원 프로파일 비트 4B, 지원 역할 1B, **앵커 UWB MAC 2B** |
| 폰 → 앵커 | `0x0B` + `UwbPhoneCfg` | spec 버전 2+2B, **sessionId 4B**, preambleIndex 1B, channel 1B, profileId 1B, 역할 비트 1B, **폰 UWB MAC 2B** |
| 앵커 내부 | `NearbySession::startAndroid()` | 받은 값으로 세션 생성·시작 |

### 4.6 앵커 → 서버 (예시)

```json
{ "anchor": "A", "session": 655361, "seq": 1234, "t_boot_ms": 88123, "interval_ms": 200,
  "meas": [ {"peer": "0021", "kind": "tag",   "d_cm": 312, "status": 0, "nlos": 0, "rssi": 0, "aoa_az": null, "aoa_fom": 0},
            {"peer": "1A2B", "kind": "phone", "d_cm": 540, "status": 0, "nlos": 1, "rssi": 0, "aoa_az": null, "aoa_fom": 0} ] }
```

| 앵커 | 경로 |
|---|---|
| A·B | C33 Wi-Fi HTTPS → `POST /api/ingest/anchor`(예시, 실제 경로·형식은 S15P31C101-497에서 확정) |
| C | Stella BLE 쓰기 → 앵커 B 큐 → 앵커 B의 HTTPS 요청에 함께 실어 같은 API |
| C 예비 | Stella BLE → 노트북 → 같은 API |

실패(`status != 0`)도 보내 서버가 유실률을 센다. TLS 재연결 중(약 3초) 보내지 못한 기록은 앵커 큐에 담았다가 다음 요청에 함께 보낸다(시험에서 큐 최대 23개).

### 4.7 폰 → 서버 (예시)

```json
{ "phone": "nurse1", "t_ms": 1730000000123,
  "meas": [ {"anchor": "A", "d_m": 3.12, "az_deg": null}, {"anchor": "B", "d_m": 5.40}, {"anchor": "C", "d_m": 2.05} ] }
```

Jetpack UWB는 거리를 **m(float)**로 준다(`RangingPosition.getDistance().getValue()`). 서버가 cm로 바꿔 앵커 데이터와 같은 계산에 넣는다.

---

## 5. 위치 계산 (서버, 예시)

| 유효 거리 수 | 계산 | 표시 |
|---|---|---|
| 3 | 최소제곱 삼변측량(가우스–뉴턴, 인기척 9.6.4). 초기값은 선형 해 | **확정**, 잔차로 반경 |
| 2 | 두 원 교점 2개 → 벽 밖 제외 → 직전 위치에 가까운 쪽 | 확정(복도) / 추정(방) |
| 1 | 원 위 → 직전 위치 투영(AoA는 쓰지 않음, C4) | 추정 |
| 0 | 마지막 구역 유지 | 미상 |

| 전처리 | 내용 |
|---|---|
| 필터 | 5샘플 이동 중앙값, 변화율 > 3 m/s 샘플 제외 |
| NLoS | 잔차가 크게 양수면 가중치 1/4. `nlos` 플래그는 쓰지 않음(C5) |
| 시각 정렬 | 앵커마다 콜백 시각이 달라 200 ms 창으로 묶음(`seq`·수신 시각) |
| 출력 | 좌표(cm), 구역, 확정/추정, 반경, 시각 |

## 6. 데이터 계약 초안

서버 스택은 프로젝트 초안대로 미정이다. API 경로·세부 스키마는 연동 시작 전에 공동 확정한다. 거리 계산과 앱 내부 위치 계산을 중복 구현하지 않고 서버 계산을 기본으로 한다. 단독 시험은 같은 계산 규칙의 수집 PC 도구를 사용한다.

### 6.1 측정 입력

기존 `/api/ingest/anchor`, `/api/ranges/phone` 예시를 출발점으로 사용한다. 아래 필드는 제안 계약이며 구현 완료 스키마가 아니다.

```json
{
  "schema_version": 1,
  "producer_id": "anchor-A",
  "boot_id": "run-001",
  "session_id": "session-01",
  "sequence": 42,
  "target_id": "patient-tag-01",
  "target_kind": "patient_tag",
  "anchor_id": "A",
  "measured_monotonic_ms": 12000,
  "measured_at_ms": null,
  "time_uncertainty_ms": null,
  "distance_m": 3.12,
  "status": "ok",
  "raw_status": 0,
  "config_version": "sim-layout-01"
}
```

- 정규 단위는 거리·좌표 m, 시간 차이 ms로 통일한다.
- 원시 `distance`의 단위·실패값을 실측 확인하고 시험 로그에 원시값을 보존한다.
- `target_kind`는 `patient_tag` / `nurse_phone`이다. 논리 ID와 재접속 시 바뀔 수 있는 UWB 주소를 분리한다.
- `boot_id`는 재부팅마다 바꾼다. 중복 식별키는 producer·boot·session·sequence·anchor·target 조합으로 정의한다.
- NLOS·RSSI·AoA는 형식·유효성 확인 후 선택 필드로 추가한다. 미확인 값을 품질 판정에 쓰지 않는다.
- 수신자가 `received_at_ms`를 추가한다. 수신 시각과 측정 시각을 동일시하지 않는다.
- 측정 실패 결과와 일정 시간 콜백이 오지 않는 상태를 별도 이벤트로 통지한다.

### 6.2 위치 출력

| 필드 | 내용 |
|---|---|
| target_id / target_kind | 대상 식별. 환자·간호사를 혼동하지 않음 |
| x_m / y_m / zone_id | 병동 공통 좌표. 위치 미상은 null |
| measured_at_ms / age_ms | 근거 측정 시각과 경과 시간 |
| state | valid / degraded / stale / unknown |
| anchor_ids / max_measurement_skew_ms | 사용한 기준점과 최대 측정 시각 차이 |
| method / residual_m | 계산법·잔차. 잔차를 보장 오차로 부르지 않음 |
| config_version | 배치·좌표 변환·보정 설정의 버전 |

위치 API·WebSocket은 프로젝트의 `/ws/wards/{id}`와 스냅샷에 연결한다. 마지막 위치를 표시하면 현재값과 구분하고 최종 측정 시각을 필수로 제공한다.

## 7. 좌표·시각·위치 계산

### 7.1 좌표

병동 도면 원점·x/y 방향·축척·기준점 높이를 공통 설정으로 관리한다. 화면 픽셀과 실좌표 변환을 공유하고 설정 변경 시 버전을 올린다.

UWB는 3차원 직선거리를 측정한다. 초기 평면 시험은 대상 높이를 고정하고 알려진 높이 차이를 반영해 수평거리로 변환한다. 높이가 불명확한 착용 시험은 그 영향을 별도로 평가한다. 높이 차이보다 짧은 측정 거리는 보정 후 0으로 덮지 않고 불일치로 처리한다.

### 7.2 시각

- TWR 자체의 거리 계산과 여러 장치의 거리를 묶는 시각 정렬은 별개다.
- 서로 다른 부팅 시각·sequence를 공통 시계로 취급하지 않는다.
- 단조 시각과 공통 시각의 대응·불확실성을 추정하고 재부팅·재접속 후 갱신한다.
- 200ms 정렬 창은 후보값이다. 불확실성·이동 속도·허용 위치 오차를 기준으로 U5에서 태그 기준을 결정하고 U10에서 폰 기준을 확인한다.
- 오래된 측정으로 출력만 반복해도 유효한 갱신으로 세지 않는다.

### 7.3 추정

초기 구현은 높이 보정한 세 거리의 최소제곱 추정이다. 비일직선 배치, 거리 유효성, 측정 시각 차이를 확인한다. AoA를 채택하면 별도 검증 결과와 계산 경로를 기록한다.

| 관측 상태 | 처리 |
|---|---|
| 유효한 기준점 3개 | 최소제곱 추정. 배치·잔차·시각 차이를 평가해 품질 부여 |
| 기준점 2개 | 후보·모호성을 유지. 검증된 조건 외에는 현재 2D 위치를 valid로 처리하지 않음 |
| 기준점 1개 | 거리 정보만 제공. 과거 위치 투영을 신규 측정 좌표로 배포하지 않음 |
| 기준점 0개 | unknown 또는 stale. 현재 좌표 없음 |

중앙값 필터·속도 제한·NLOS 가중치는 무보정 기준 시험 후 하나씩 평가한다. 고정 3m/s 제외나 가중치 1/4를 근거 없이 적용하지 않는다. 필터 지연과 결측 제외로 좋아 보이는 정확도도 함께 보고한다.

---

## 8. 안드로이드 앱 — 위치 추적

### 8.1 폰 측거 흐름 (Truesense 데모와 동일, 앵커 3개에 반복)

| 순서 | 동작 | API / 값 |
|---|---|---|
| 1 | UWB 지원 확인 | `hasSystemFeature("android.hardware.uwb")` → `UwbManager` |
| 2 | 앵커 발견 | BLE 스캔(서비스 UUID `6E400001…`) → 앵커 A·B·C |
| 3 | BLE 연결·설정 수신 | 앵커가 보낸 `UwbDevCfg`에서 앵커 MAC 추출 |
| 4 | 세션 스코프 | `controleeSessionScope()` → `localAddress` |
| 5 | 파라미터 | `RangingParameters(CONFIG_UNICAST_DS_TWR, sessionId, 0, sessionKey 8B, null, UwbComplexChannel(9, 12), [앵커 UwbDevice], RANGING_UPDATE_RATE_FREQUENT)` |
| 6 | 앵커에 전송 | `0x0B` + `UwbPhoneCfg`를 BLE 쓰기 |
| 7 | 측거 시작 | `prepareSession(params)` Flow 수집 |
| 8 | 결과 | `RangingResultPosition.position.distance / azimuth / elevation`, `RangingResultPeerDisconnected` 처리 |

### 8.2 앵커 3개 동시 측거 — 기본안과 대안

| 안 | 폰 역할 | 세션 | 조건 |
|---|---|---|---|
| 기본 | controlee ×3 | 앵커마다 1개, 동시 3개 | Jetpack가 controlee 세션 3개 동시 허용(C10) |
| 대안 1 | controller | 1개, `peerDevices`=앵커 3, `CONFIG_MULTICAST_DS_TWR` | 앵커 `NearbySession`이 controlee 역할을 받는지(C11) |
| 대안 2 | controlee | 앵커를 순서대로 1초씩 | 항상 가능, 갱신 1 Hz |
| 대안 3 | 앵커의 응답자 | 앵커 OneToMany 목록에 폰 MAC 추가. 폰은 BLE로 MAC만 전달 | 폰이 보드가 정한 세션 ID·키로 controlee 세션을 열 수 있어야 함 |

### 8.3 앱 기능

| 번호 | 기능 | 설명 |
|---|---|---|
| P1 | 권한·지원 | `UWB_RANGING`, `BLUETOOTH_SCAN/CONNECT`, `ACCESS_FINE_LOCATION`. UWB 없으면 안내 |
| P2 | 앵커 연결 | BLE 스캔 → 앵커 3개 연결 유지, 끊기면 재연결 |
| P3 | 측거 | 8.1 흐름. 거리·각도 저장 |
| P4 | 폰 위치 | 서버 전송 기본. 서버 없으면 앱 안에서 5절과 같은 삼변측량(폴백) |
| P5 | 서버 전송 | 4.7 JSON을 200 ms마다, 오프라인 큐 |
| P6 | 화면 | 도면 위 **태그 위치(서버 수신)**·**내 위치**, 앵커 3개, 거리 3개 숫자, 세션 상태 |
| P7 | 로그 | `IKLOG` 형식, `adb logcat` 수집 |

| 제약 | 내용 |
|---|---|
| 전면 앱 | 측거 결과는 앱이 전면일 때만 온다(Android 문서). 라운딩 중 앱을 켜 둔다 |
| 라이브러리 | `androidx.core.uwb:uwb`. 데모는 1.0.0-alpha08(RxJava3 래퍼). 최신 버전 API 변동 확인(C13) |
| 폰 | UWB 지원 기종 필요(Galaxy S/Fold 플러스·울트라급). 교보재 신청서에 없으므로 대여 확인. 설정에서 UWB 켜기 |

---

## 9. 개발 단계

| 단계 | 영역 | 내용 | 산출물 | 완료 기준 | 선행 |
|---|---|---|---|---|---|
| U1 | embedded | 코어·라이브러리 설치, Shield·Stella 예제 컴파일 | `embedded/README.md` | 예제 업로드·시리얼 로그 | – |
| U2 | embedded | 1:1 측거: Shield `RangingController` ↔ Stella `RangingControlee` | CSV | 1·2·3m 거리 출력, 단위 확정. 5·10m는 10.1 거리 정확도 측정으로 넘김 | U1 |
| U3 | embedded | `twr_mesr` 전 필드 출력, nlos·rssi·aoa 범위 | `docs/measurements/twr_fields.md` | 4.4의 확인 필요 해소 | U2 |
| U4 | embedded | 앵커 C: Stella `OneToMany`(응답자=태그) + BLE 송신 | 로그 | Stella 개시자 동작, 측거 중 BLE 송신(S15P31C101-587) | U2 |
| U5 | embedded | 앵커 A·B·C 동시 개시, 태그 `MulticastResponder` ×3 | 로그, 충돌 기록 | 거리 3개가 200 ms 창 안에 모임. 안 되면 4.2 대안 | U4 |
| U6 | embedded | 앵커 펌웨어: 콜백 → 앵커 A·B Wi-Fi HTTPS / 앵커 C BLE → 앵커 B 중계 → 서버, UWB init 결과 확인·재시도, 하트비트 30 s | `embedded/anchor_c33/`, `embedded/anchor_stella/` | 서버(목)에서 초당 5회 수신 | U5 |
| U7 | embedded | 태그 펌웨어: 응답자 세션 ×3 + BLE 광고(익명 ID·배터리) | `embedded/tag/` | 세션·광고 동시 동작, 전지 수명 측정 | U5 |
| U8 | backend | 위치 계산(5절), 3앵커 시각 정렬, `simwalk` 시뮬레이션 | `backend/positioning/` | 시뮬레이션 RMSE ≤ 30 cm | U3 |
| U9 | android | Truesense 데모 앱으로 대여 폰 ↔ 앵커 A 확인 → 우리 앱 P1~P3(앵커 1개) | `android/` | 거리 수신 | U2 |
| U10 | android | 앵커 3개 동시(C10). 안 되면 대안 1→2→3 | 로그 | 거리 3개 동시(또는 순환 1 Hz) | U9 |
| U11 | android | P4~P6 폰 위치·화면 | 앱 | 도면 위 내 위치·태그 위치 | U10, U8 |
| U12 | 통합 | 모사 병동 10지점, 태그·폰 각각 | `docs/measurements/position.md` | 태그 MAE ≤ 30 cm, 폰 ≤ 50 cm, 구역 95% | U6, U7, U8, U11 |

---

## 10. 확인 항목

| 번호 | 항목 | 방법 | 안 되면 |
|---|---|---|---|
| C1 | `distance` 단위(cm?). **2026-11-02 확인**: cm. 줄자 1·2·3m에서 편향 +17·+27·+56~60cm로 거리가 멀수록 길게 나옴. 5m 이상은 미측정이라 비례 오차인지 가르지 못함(`embedded/README.md`, S15P31C101-307) | 줄자 1·3·5m | 환산. 편향은 10.1에서 5·10m까지 재고 앵커별로 보정 |
| C2 | 태그가 개시자 3개의 세션에 동시 응답 | U5 | 태그 개시자 대안(4.2) |
| C3 | preamble 9·10·11·12 세션 4개 동시 간섭 없음 | U5 + 폰 | 시분할 |
| C4 | Shield AoA 유효값(FoM>0), `AoaResultReq` 설정. **2026-11-02 확인**: 방위각만 나오고 ±60°에서 막힘. C33을 ±30°로 돌리면 둘 다 +20·+59°로 나와 실제 각도를 따라가지 않음. fom은 늘 100, `AoaResultReq`=3은 값 고정 → **거리만 쓴다**(`docs/measurements/twr_fields.md`, S15P31C101-494) | U3 | 거리만 |
| C5 | `nlos`·`rssi` 의미. **2026-11-02 확인**: `nlos`는 몸 가림 외에 모듈 방향만 바뀌어도 1이 되고 거리 오차와 무관. `rssi`는 `RssiReporting`=1로 켜지지만 조건 간 차이가 약 3dB뿐 → **둘 다 가중치 제외**, rssi는 기록만(`docs/measurements/twr_fields.md`, S15P31C101-494) | U3, 몸 가림 | 가중치 제외 |
| C6 | 200 ms·세션 3개 갱신 주기·드롭률 | `seqCtr` | 500 ms |
| C7 | Stella 개시자(OneToMany)가 Shield·Stella 응답자와 동작. **2026-11-03 확인**: Stella 앵커 C ↔ Stella 태그(`MulticastResponder`)는 1·2·3m에서 성공률 100%, 200ms. Shield 응답자는 4.2 대안(C2 실패 시)에만 필요해 미확인(`embedded/README.md`, S15P31C101-495) | U4 | 앵커 C를 `UWBTracker` 1:1로 |
| C8 | 두 라이브러리 include guard 동일(`ARDUWB_H`) | 보드별 스케치 분리 | – |
| C9 | CR2032로 세션 3개·200 ms 지속 시간 | 전압 로그 | 주기↑, 충전식 |
| C10 | 폰 controlee 세션 3개 동시 | U10 | 대안 1~3 |
| C11 | 폰 controller + 앵커 controlee를 `NearbySession`이 받는가 | U10 대안 1 | 대안 2·3 |
| C12 | 폰 `UwbComplexChannel(9,12)` 지정 허용 | U9 | 앵커 preamble 재배치 |
| C13 | Jetpack 최신 버전 API 변동 | 빌드 | 데모 버전 고정 |
| C14 | Shield·Stella 혼용 앵커의 정확도·성공률·갱신 속도 차이. **2026-11-03 첫 비교**: 2m에서 Shield 앵커 +10cm, Stella 앵커 +75cm(Stella 태그 기준, 자리를 바꿔도 같음). 앵커 C 보정 필요 | 10.1 비교 실험 후 U5·U12 통합 검증 | 보정·배치·주기 조정 후 재측정, 앵커 구성 재검토 |
| C15 | C33에서 UWB 측거 중 Wi-Fi 송신 유지. Truesense가 SPI 버스 공유로 동시 사용 불가라고 답변([이슈 #12](https://github.com/Truesense-it/PortentaUWBShield/issues/12)). **2026-10-30·11-03 확인**: 공식 코어에서는 어느 순서로 켜도 함께 쓸 수 없음. BLE Notify는 두 순서 모두 측거·송신 유지(`embedded/README.md`, S15P31C101-429·477·484). **2026-11-04 확인**: 패치 코어(`embedded/uwb_wifi_coex`, S15P31C101-572)에서 C33 앵커 ↔ C33 태그 30분 UDP 전달률 99.99%, 버스 timeout·리셋 0, 평문 HTTP 통과. 수신기 판정은 공백 2회로 `stall FAIL`(근접 `0x1B`로 추정). **2026-11-04·05 확인**: 패치 코어에서 Stella 짝과 측거하며 서버 HTTPS 34.5분(S15P31C101-583), 중계 C33의 UWB + HTTPS + BLE 수신 약 49분(S15P31C101-588) 모두 실패·유실 0. 기본 경로를 Wi-Fi 직접·BLE 중계로 바꿈. 단 UWB 라이브러리(`.a`)가 빌드에 따라 자기 주소를 잘못 보내 init이 실패할 수 있어 업로드마다 확인 | U2 직후, Shield 200 ms 측거와 Wi-Fi 송신을 동시에 돌려 송신 성공률·측거 유지 확인. 경로 전환 전 패치 코어로 HTTPS·Stella 태그·BLE 동시 사용 시험 | Stella → BLE → 노트북 → 서버. 앵커 A·B는 BLE 브리지(10/30 확인) |

---

### 10.1 혼용 앵커 성능 비교 — 실측 필요(C14)

Portenta C33 + UWB Shield와 Arduino Stella는 거리 기반 앵커로 혼용하는 구성이지만, **동일한 성능으로 동작한다고 가정하지 않는다.** Shield의 SR150과 Stella의 SR040은 하드웨어가 다르며, Shield의 AoA 기능과 C33의 Wi-Fi 연결도 Stella와 차이가 있다. 본 계획의 기본 위치 계산은 AoA 없이 거리만 사용한다. 데이터시트의 거리 정확도는 최종 실내 좌표 정확도를 보장하지 않는다.

**측정 방법:** 동일한 Stella 태그를 사용하고 앵커만 교체한다. 앵커 설치 위치·높이·방향, 태그 위치·방향, 전원 조건과 채널·측거 방식·측거 주기 등 공통 설정을 맞춘다. 각 조건에서 동일 시간 동안 반복 측정하고 보드별 원시 로그를 남긴다.

| 측정 조건·항목 | 방법 및 기록 |
|---|---|
| 거리 정확도 | 줄자로 확인한 1·3·5·10m에서 평균 편향, MAE, 절대 오차 95백분위 기록 |
| 측정 성공률 | 성공·실패 콜백 수, 순번 누락, 무응답 구간을 구분하여 기록 |
| 실제 갱신 속도 | 콜백 간격의 중앙값·95백분위와 최대 중단 시간 기록. 200ms 설정값과 실제 결과 비교 |
| 몸 가림·방향 영향 | 가림 없는 조건과 사람 몸으로 태그를 가린 조건을 나누고, 태그 방향을 바꿔 동일 항목 비교 |
| 서버 전달 | UWB 측정 주기와 서버 수신 간격·누락을 분리 기록. C33 Wi-Fi 직접 경로와 Stella BLE 중계 경로의 영향 구분 |
| 세 앵커 동시 동작 | 단독 측거 결과와 A·B·C 동시 측거 결과 비교. 거리 3개가 200ms 창 안에 모이는 비율 기록(U5·C6 연계) |
| 최종 위치 정확도 | 실제 좌표를 아는 지점에서 혼용 구성의 위치 MAE·구역 판정률 측정(U12 연계). 태그 높이 차이가 있으면 앵커 높이와 함께 기록·반영 |

**판정:** 현재의 200ms 갱신, 태그 위치 MAE ≤ 30cm, 폰 위치 MAE ≤ 50cm, 구역 판정률 95%는 검증 목표이며 달성된 성능이 아니다. 단독 비교로 두 앵커의 차이를 확인한 뒤, 혼용 구성에서 U5·U12의 목표를 만족하는지 판단한다. 차이가 크면 앵커별 거리 편향 보정, 배치·주기 조정 후 재측정하고, 계속 목표를 만족하지 못하면 앵커 구성 변경을 검토한다. 폰과의 성능은 태그 측정 결과로 대신 판단하지 않고 U9·U10·U12에서 별도로 검증한다.

---

## 11. 세션 설정값 (참고)

생성자가 넣는 기본값. 바꾸려면 `init()` 전에 `sess.appParams.xxx(...)` / `sess.rangingParams.xxx(...)`.

| 파라미터 | 함수 | 라이브러리 기본 | 우리 값 |
|---|---|---|---|
| 측거 방식 | `rangingParams.rangingRoundUsage` | `DS_TWR` | 그대로 |
| 스케줄 | `rangingParams.scheduledMode` | `TIME_SCHEDULED` | 그대로 |
| 채널 | `appParams.channel` | 9 (허용 5·9) | 9 |
| preamble code | `appParams.preambleCodeIndex` | 10 (허용 9·10·11·12) | 세션별(4.2) |
| SFD | `appParams.sfdId` | 2 | 그대로 |
| 프레임 | `appParams.frameConfig` | `SP3` | 그대로 |
| STS | `appParams.stsConfig`, `stsSegments` | `StaticSts`, 1 | 공통 키. 폰 세션은 데모 형식 8B(Vendor ID 2B + STS IV 6B) |
| 측거 주기 | `appParams.rangingDuration` | 200 ms | 200 ms, 전력 문제면 500 |
| 슬롯 | `slotPerRR` / `slotDuration` | 25 / 2400 RSTU(=2 ms) | 그대로 |
| 재시도 | `appParams.maxRetries` | 0 | 그대로 |
| 출력 | `appParams.powerId` | 0 = 최대 14 dB | 기본 |
| 알림 | `enableRangingDataNtf(1)` | 항상 | 1 |
| MAC | `UWBMacAddress::Size::SHORT` | 2바이트 | 2바이트 |

---

## 12. 장애 처리와 진단

| 상황 | 구현 방침 | 시험 |
|---|---|---|
| UWB 초기화·세션 실패 | 유한 타임아웃, 오류 이유, 지원 API로 재생성 | 초기화 실패·상대 전원 차단 |
| 거리 보고 중단 | 마지막 성공 시각 감시, 단절·stale 통지 | 실패 콜백 없이 멈추는 경우도 확인 |
| 기준점 하나 단절 | 오래된 거리 제외, 품질 저하·위치 불가 통지 | A/B/C 개별 전원 차단 |
| Wi-Fi·서버 단절 | 측거·송신 분리, 유한 큐, 재전송 한도·손실 수 | 측거 지속·송신 복구 별도 측정 |
| BLE 중계 단절 | 중계 C33 재연결, seq·boot_id로 빠진 기록과 재부팅 구분, 오래된 기록부터 버리는 유한 큐 | 분리·재연결·중복·Stella 재부팅 |
| 폰 권한·UWB 해제·백그라운드 | 상태 명시, 필요 시 OOB 재교환 | 잠금·백그라운드·취소·복귀 |
| 반복 재접속 | 세션 해제·중복 방지 | 단절/복구 10회, 메모리·지연 비교 |

콜백 안에 블로킹 HTTP를 넣지 않는다. 무선 측거 실패·큐 폐기·송신 실패·계산 불가를 별도 집계한다. 재전송은 원래 측정 시각을 유지하고 오래된 좌표를 신규 현재값으로 처리하지 않는다.

## 13. 참고

- [PortentaUWBShield](https://github.com/Truesense-it/PortentaUWBShield) · [StellaUWB](https://github.com/Truesense-it/StellaUWB) — `src/uwbapps/*.hpp`, `src/hal/uwb_types.hpp`, examples, `UWB Primer.md`
- [TSUwbDemo-Android](https://github.com/Truesense-it/TSUwbDemo-Android) — `MainActivity.java`, `model/UwbDevCfg.java`, `model/UwbPhoneCfg.java`, `AndroidManifest.xml`
- [Android UWB 개요](https://developer.android.com/develop/connectivity/uwb) · [androidx.core.uwb 릴리스](https://developer.android.com/jetpack/androidx/releases/core-uwb)
- 데이터시트: [Portenta UWB Shield ASX00074](https://docs.arduino.cc/resources/datasheets/ASX00074-datasheet.pdf) · [Stella ABX00131](https://docs.arduino.cc/resources/datasheets/ABX00131-datasheet.pdf)
- 재사용: 인기척 개발 계획서(docs/이전주제_인기척/) 3.2 식별자, 8.4 하드웨어, 9.3 시리얼, 9.5 브리지, 9.6.4 삼변측량, 14.4 로그·CSV

