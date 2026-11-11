# uwb_fall_3anchor

앵커 3개(Portenta C33 2 + Stella 1)와 환자 태그 1개(Stella)로 **낙상 감지와 UWB 거리 3개를 동시에** 서버로 보내는 펌웨어. 2026-11-06 실측(아래 「확인 결과」), 2026-11-10 태그가 개시하는 1:N 측거로 바꿈.

## 구성

```
태그(Stella) ── BLE 가속도 50Hz ──▶ 앵커 A(C33) ── HTTPS FD-01(가속도 + A 거리) ──▶ 서버
   ▲  UWB 1:N 세션 하나(태그가 개시, A·B·C 차례로)                                    ▲
   ├── UWB ── 앵커 A                                                                 │
   ├── UWB ── 앵커 B(C33) ── HTTPS uwb-ranges(B 거리 + C 거리) ──────────────────────┘
   └── UWB ── 앵커 C(Stella) ── BLE ──▶ 앵커 B
```

| 폴더 | 보드 | 역할 |
|---|---|---|
| `anchor_a` | 앵커 A, Portenta C33 + UWB Shield | 낙상 게이트웨이(태그 가속도를 BLE 로 받아 `POST /api/internal/sensor-batches`) + UWB 앵커 A. A 거리는 FD-01 의 `uwb` 필드로 가고, 태그 BLE 가 끊겨 가속도가 1초 넘게 없으면 A 거리만 `POST /api/internal/uwb-ranges`(앵커 이름 `c33-02`)로 보낸다. mmWave C4001 을 달아 사람 있음/없음이 바뀌면 `POST /api/internal/mmwave` 로 보낸다(아래 mmWave) |
| `anchor_b` | 앵커 B, Portenta C33 + UWB Shield | UWB 앵커 B + BLE 주변기기 `NG-ANCHOR-B` 로 앵커 C 거리를 받아 함께 `POST /api/internal/uwb-ranges` |
| `anchor_c` | 앵커 C, Stella | UWB 앵커 C. 잰 거리를 BLE 로 앵커 B 에 쓴다(10바이트 기록: seq·ms·거리, 실패 0xFFFF) |
| `tag` | 환자 태그, Stella | SC7A20 가속도 50Hz 를 BLE(`NG-TAG`)로 보내고, 앵커 3개를 1:N 세션으로 잰다. 간호사 폰 UWB 세션에는 응답한다 |

## UWB 설정 (네 보드가 같아야 한다)

| 항목 | 값 |
|---|---|
| 방식 | **태그가 개시자**(`UWBRangingOneToMany`, 상대 A·B·C), 앵커가 멀티캐스트 응답자(C33 은 직접 만든 `O2mResponder`, Stella 는 `MulticastResponder`). 폰은 따로 `UWBTracker` 1개 |
| 세션 / MAC / 프리앰블 | 1:N `0x000E0001` / 앵커 `0x00A1`·`0x00B1`·`0x00C1` / 10, D(간호사 폰) `0x000D0001` / `0x00D1` / 12 |
| 태그 MAC | `0x0021` |
| 채널 | 9 (국내 허용 대역 7.2~10.2 GHz 안) |
| 측거 주기 / 슬롯 | 100 ms(10 Hz) / 10 (`UWB_INTERVAL_MS`, `UWB_SLOTS`) |

- **측거 주기는 라운드 시간(슬롯 수 × 2 ms)의 정수배여야 세션이 시작된다.** 슬롯 10 에서 111·110·150 ms 는 `start=0x2`, 100·120·200 ms 는 성공. 108/9, 112/8 도 성공.
- 1:N 은 슬롯 9 이하에서 `start=0x2`(108/9, 72·60·48/6), 10 은 100 ms·40 ms 모두 성공(태그 + B 시험: 40 ms 에서 25 Hz, 99~100%).
- **왜 1:N 인가(2026-11-10):** 앵커마다 따로 세션을 열면 앵커끼리 시각을 맞추지 않아 라운드가 겹치고 태그가 한쪽만 받는다(`0x21`). 같은 C33 인 A·B 는 같은 주기로 박자가 맞물려 성공·실패가 정확히 번갈아(각 49·50%) 났다. 태그가 한 세션에서 차례로 재면 겹칠 일이 없다. 앵커 쪽에도 거리가 나와 서버로 보내는 경로는 그대로다.
- **복구:** 태그가 세션을 다시 시작하면(재부팅) 응답자는 스스로 다시 붙지 못했다. C33 은 세션을 다시 열어도 안 되고 새로 부팅하면 붙는다. 다만 측거가 없다고 바로 재부팅하면 몸·벽에 가린 동안에도 재부팅해 오히려 끊긴다(11/10: 넘어진 뒤 복도로 나가자 A·B 가 재부팅, A 낙상 BLE 45초·B·C 13~17초 끊김, 태그는 정상). 그래서 태그가 살아 있는데 이 앵커만 못 받는 증거가 있을 때만 재부팅한다(부팅 뒤 60초 지나야).
  - 앵커 A: 태그 BLE 가 끊겼다 다시 붙은 뒤(태그 재부팅) 10초 동안 측거 없음
  - 앵커 B: 앵커 C 는 거리를 받는데 B 만 10초 동안 측거 없음
  - 공통: 10분 동안 측거 없음
  - Stella(C)는 측거 5초 없으면 세션을 다시 연다(재부팅하지 않아 가린 동안에도 무해).
- **세션 D(간호사 폰, 2026-11-09):** 폰이 컨트롤러, 태그가 1:1 컨트롤리(`UWBTracker`). 폰이 정하는 값에 맞춘다: 240 ms, 슬롯 6, 정적 STS(벤더 `0x0708`, IV `01~06`), 라운드 호핑 1(`../uwb/stella_tag_phone` 과 같음). 폰 앱(`android/uwb-ble-test` 고정 측거): 역할 컨트롤러, 내 주소 `00:D1`, 상대 `00:21`, 세션 `0x000D0001`, 채널 9, 프리앰블 12.
- **폰 없을 때 D 쉬기:** 응답 없는 세션을 열어 두면 태그가 그 세션을 기다리느라 A·B·C 가 1.7 Hz 로 떨어진다(1:N 이전 실측). 그래서 D 성공이 2.5초 없으면 D 를 멈추고(`# phone D idle`), 15초마다 다시 열어 폰을 찾는다(`# phone D probe`). 폰이 붙어 있을 때 A·B·C 8.4~8.8 Hz·D 약 3 Hz, 폰이 없을 때 A·B·C 약 9.3 Hz(15초 중 2.5초만 느려짐).
- 폰을 쓰지 않으면 `--build-property "build.extra_flags=-DSESSIONS=3"` 으로 빌드한다.

## 빌드·업로드

- 개발 환경과 C33 공존 패치는 [../README.md](../README.md), [../uwb_wifi_coex](../uwb_wifi_coex/README.md). C33 은 공존 패치 코어 + `PortentaUWBWiFiCoex` 가 필요하다.
- 앵커 A·B 는 `arduino_secrets.example.h` 를 `arduino_secrets.h` 로 복사해 Wi-Fi 와 `GATEWAY_SERVICE_KEY` 를 채운다(커밋 금지, `.gitignore`).
- 보드: 앵커 A·B `arduino:renesas_portenta:portenta_c33`, 앵커 C·태그 `arduino:mbed_stella:stella`. 예) `arduino-cli compile -b arduino:renesas_portenta:portenta_c33 anchor_b`
- **C33 두 개를 동시에 USB 에 꽂으면 업로드가 실패한다**(dfu-util: More than one DFU capable USB device). 하나만 꽂거나, 올릴 보드만 1200 bps 로 열어 업로드 모드(2341:0368)로 만든 뒤 `dfu-util --device ,2341:0368 -D <빌드>.bin -a0 -Q` 로 올린다.
- Stella 는 리셋 버튼을 두 번 눌러 부트로더(2341:005a)에서 올린다. 두 개를 동시에 올리면 실패하므로 하나씩.
- 태그 진단 빌드 `--build-property "build.extra_flags=-DUWB_DEBUG=1"`: 부팅 때 시리얼을 최대 30초 기다리고, 3초 동안 `cfg <주기ms> <슬롯> <ble> <set> <accel>` 을 받아 설정을 바꿔 볼 수 있다. 시리얼로 `!` 를 보내면 재부팅.

## 서버 쪽

| 앵커 | 경로 | 처리 |
|---|---|---|
| A | `POST /api/internal/sensor-batches` (GATEWAY 키) | 가속도 저장·낙상 판정. `uwb` 필드는 `UwbDebugRelay` |
| B·C | `POST /api/internal/uwb-ranges` (GATEWAY 키, 시험용) | `UwbDebugRelay` |
| A (mmWave) | `POST /api/internal/mmwave` (GATEWAY 키) | `MmwaveGate`. 저장하지 않고 낙상 확인에만 쓴다 |

`UwbDebugRelay` 는 `NIGHTINGALE_FALL_UWB_DEBUG=true` 일 때만 로그(`uwb anchor=… cm=[…]`)와 병동 WebSocket `uwb.range` 로 내보낸다. 거리는 저장하지 않는다. 정식 앵커 입력은 S15P31C101-497 에서 정한다.

```bash
# 서버에서 거리 보기
docker logs -f --since 1m $(docker ps -qf name=backend) 2>&1 | grep --line-buffered "uwb anchor="
```

## mmWave 낙상 확인 (2026-11-11, 앵커 A)

C4001(DFRobot SEN0609, 24GHz FMCW)을 앵커 A 에 달고, 가속도 낙상 판정 뒤 mmWave 가 사람 있음 → 없음으로 바뀌어야(넘어져 움직임이 멈춤) 경보를 만든다.

| C4001 | C33 |
|---|---|
| VIN | 5V |
| GND | GND |
| TX | D13 (Serial1 RX) |
| RX | D14 (Serial1 TX) |
| OUT | 연결 안 함 |

- 9600bps. 센서 설정은 센서에 저장해 둔 값을 쓴다(펌웨어는 보내지 않는다): 거리·속도 모드 `setRunApp 1`, `setThrFactor 85`, `setRange 0.6 4`. `$DFDMD,1,...` 이면 대상 있음, `$DFDMD,0,...` 이면 없음
- 있음 → 없음은 0 이 1초(`MMW_ABSENT_MS`) 이어질 때, 시각은 0 이 시작된 때. 처음 상태(모름 → 있음/없음)는 바뀜으로 치지 않는다
- 바뀌면 바로, 아니면 3초마다 `{"gatewayId","sensorId":"a-c4001","present","changes":[{"ageMs","present"}]}` 를 보낸다. 서버가 수신 시각에서 `ageMs` 를 빼 시각을 잡는다
- 시리얼: `M,rx_ms,0|1`(바뀐 순간), `# mmw state=… lines=… changes=… post_ok=…`(5초마다)
- 서버: `nightingale.fall.mmwave.gate`(compose `NIGHTINGALE_FALL_MMWAVE_GATE`, 기본 true). 첫 경보 창 끝 앞 5초 ~ 뒤 10초 안의 있음 → 없음만 인정, 없으면 경보 없음(센서 꺼짐·방 밖 낙상 포함). 경보 payload `radar` 에 근거가 남는다
- 센서 단독 시험(설정 바꾸기·값 보기)은 `USE_MMWAVE 0` 대신 별도 시험 스케치로 한다(이 펌웨어는 센서에 명령을 보내지 않는다)

## 확인 결과 (2026-11-06)

| 항목 | 결과 |
|---|---|
| 낙상 경로 | 30분 동안 BLE 연결 유지, 가속도 손실 0(재부팅 직후 10개 제외), 서버 재시작(502, 30초) 동안 쌓았다가 손실 없이 재전송, 낙상 알림 수신 |
| 거리 3개 | 30분 동안 서버에 계속 들어옴. 한 앵커는 9.2 Hz, 나머지 둘은 4.6 Hz(아래 제약 1) |
| A 의 Wi-Fi | 한 번(11:28) 서버 연결이 끊기고 재연결 실패. USB 전원을 뺐다 꽂아야 복구됐다(원인 미확인) |

## 확인 결과 (2026-11-10, 1:N)

배포 서버 병동 WebSocket 기록(같은 방식, 앵커 제자리·태그 정지). 성공률 = 상태 0 인 측거 / 전체.

| | 앵커별 세션(108 ms) | B 만 112 ms | **1:N(100 ms)** |
|---|---|---|---|
| A | 49% (4.5/s) | 75% (7.0/s) | **92% (9.1/s)** |
| B | 50% (4.6/s) | 68% (6.1/s) | **92% (9.1/s)** |
| C | 92% (8.5/s) | 78% (7.3/s) | **92% (9.1/s)** |
| 성공 측거 합 | 17.6/s | 20.4/s | **27.3/s** |

- 위치(위치 서버): 1분 동안 0.5초마다 120건 모두 valid(앵커별 세션일 때 19% degraded).
- 남은 8% 는 세 앵커가 같은 라운드에서 함께 실패한다(앵커끼리 겹침이 아니라 태그 쪽: 폰 세션 D·BLE 와 겹친 것으로 추정).
- 태그 리셋 뒤 다시 붙음(앵커 A 는 재부팅, 수 초).
- 넘어진 뒤 복도로 나갔다 돌아오기(재부팅 조건 수정 뒤): 가린 동안 성공률만 50%대로 떨어지고 A·B 재부팅·태그 오프라인 없음, 위치 0.5초마다 이어짐, 낙상 경보 정상.
- C 는 B 가 재부팅하면 B 를 몇 분씩 다시 못 찾았다 → B 와 30초 끊기면 C 를 재부팅한다(12초 만에 다시 붙음).

## 알려진 제약

1. ~~앵커 둘의 측거 시점이 겹치면 둘 다 절반이 된다~~ → 1:N 으로 해결(2026-11-10).
2. ~~앵커 하나라도 꺼지면 나머지도 느려진다~~ → 1:N 에서는 응답 없는 앵커만 빠진다(시험에서 A·C 없이 B 100%).
3. **C → B BLE 는 7 m 넘게 떨어지면 연결이 안 됐다.** C 는 B 가까이 둔다.
4. 앵커가 태그에 12~20 cm 로 붙으면 태그가 멈춘 적이 있다. 50 cm 이상 띄운다.
5. 거리는 실제보다 길게 나온다. 같은 높이·낮은 배치에서 7개 지점 실측: `측정 ≈ 1.155 × 실제 + 0.07 m`, 가까우면(1 m 안) ±10 cm. 원인 미확인(가림·반사 추정). 설치 후 다시 재야 한다.
