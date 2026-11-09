# uwb_fall_3anchor

앵커 3개(Portenta C33 2 + Stella 1)와 환자 태그 1개(Stella)로 **낙상 감지와 UWB 거리 3개를 동시에** 서버로 보내는 펌웨어. 2026-11-06 실측(아래 「확인 결과」).

## 구성

```
태그(Stella) ── BLE 가속도 50Hz ──▶ 앵커 A(C33) ── HTTPS FD-01(가속도 + A 거리) ──▶ 서버
   ▲  UWB 응답 세션 3개                                                              ▲
   ├── UWB ── 앵커 A                                                                 │
   ├── UWB ── 앵커 B(C33) ── HTTPS uwb-ranges(B 거리 + C 거리) ──────────────────────┘
   └── UWB ── 앵커 C(Stella) ── BLE ──▶ 앵커 B
```

| 폴더 | 보드 | 역할 |
|---|---|---|
| `anchor_a` | 앵커 A, Portenta C33 + UWB Shield | 낙상 게이트웨이(태그 가속도를 BLE 로 받아 `POST /api/internal/sensor-batches`) + UWB 앵커 A. A 거리는 FD-01 의 `uwb` 필드로 간다 |
| `anchor_b` | 앵커 B, Portenta C33 + UWB Shield | UWB 앵커 B + BLE 주변기기 `NG-ANCHOR-B` 로 앵커 C 거리를 받아 함께 `POST /api/internal/uwb-ranges` |
| `anchor_c` | 앵커 C, Stella | UWB 앵커 C. 잰 거리를 BLE 로 앵커 B 에 쓴다(10바이트 기록: seq·ms·거리, 실패 0xFFFF) |
| `tag` | 환자 태그, Stella | SC7A20 가속도 50Hz 를 BLE(`NG-TAG`)로 보내고, 앵커 3개와 간호사 폰의 UWB 세션에 응답한다 |

## UWB 설정 (네 보드가 같아야 한다)

| 항목 | 값 |
|---|---|
| 방식 | 앵커가 개시자(`UWBRangingOneToMany`), 태그가 응답자(`MulticastResponder` 세션 3개 + 폰용 `UWBTracker` 1개) |
| 세션 / 앵커 MAC / 프리앰블 | A `0x000A0001` / `0x00A1` / 9, B `0x000B0001` / `0x00B1` / 10, C `0x000C0001` / `0x00C1` / 11, D(간호사 폰) `0x000D0001` / `0x00D1` / 12 |
| 태그 MAC | `0x0021` |
| 채널 | 9 (국내 허용 대역 7.2~10.2 GHz 안) |
| 측거 주기 / 슬롯 | 108 ms(약 9.3 Hz) / 9 (`UWB_INTERVAL_MS`, `UWB_SLOTS`) |

- **측거 주기는 라운드 시간(슬롯 수 × 2 ms)의 정수배여야 세션이 시작된다.** 슬롯 10 에서 111·110·150 ms 는 `start=0x2`, 100·120·200 ms 는 성공. 108/9, 112/8 도 성공.
- 슬롯 기본값 25(약 50 ms)는 앵커 3개 × 9 Hz 가 1초를 넘어 9 로 줄였다.
- **세션 D(간호사 폰, 2026-11-09):** 폰이 컨트롤러, 태그가 1:1 컨트롤리(`UWBTracker`). 폰이 정하는 값에 맞춘다: 240 ms, 슬롯 6, 정적 STS(벤더 `0x0708`, IV `01~06`), 라운드 호핑 1(`../uwb/stella_tag_phone` 과 같음). 폰 앱(`android/uwb-ble-test` 고정 측거): 역할 컨트롤러, 내 주소 `00:D1`, 상대 `00:21`, 세션 `0x000D0001`, 채널 9, 프리앰블 12.
- **폰 없을 때 D 쉬기:** 응답 없는 세션을 열어 두면 태그가 그 세션을 기다리느라 A·B·C 가 1.7 Hz 로 떨어진다(실측). 그래서 D 성공이 2.5초 없으면 D 를 멈추고(`# phone D idle`), 15초마다 다시 열어 폰을 찾는다(`# phone D probe`). 폰이 붙어 있을 때 A·B·C 8.4~8.8 Hz·D 약 3 Hz, 폰이 없을 때 A·B·C 약 9.3 Hz(15초 중 2.5초만 느려짐).
- 폰을 쓰지 않으면 `--build-property "build.extra_flags=-DSESSIONS=3"` 으로 빌드한다.

## 빌드·업로드

- 개발 환경과 C33 공존 패치는 [../README.md](../README.md), [../uwb_wifi_coex](../uwb_wifi_coex/README.md). C33 은 공존 패치 코어 + `PortentaUWBWiFiCoex` 가 필요하다.
- 앵커 A·B 는 `arduino_secrets.example.h` 를 `arduino_secrets.h` 로 복사해 Wi-Fi 와 `GATEWAY_SERVICE_KEY` 를 채운다(커밋 금지, `.gitignore`).
- 보드: 앵커 A·B `arduino:renesas_portenta:portenta_c33`, 앵커 C·태그 `arduino:mbed_stella:stella`. 예) `arduino-cli compile -b arduino:renesas_portenta:portenta_c33 anchor_b`
- **C33 두 개를 동시에 USB 에 꽂으면 업로드가 실패한다**(dfu-util: More than one DFU capable USB device). 하나만 꽂거나 `dfu-util -S <시리얼>` 로 지정한다.
- Stella 는 리셋 버튼을 두 번 눌러 부트로더(2341:005a)에서 올린다. 두 개를 동시에 올리면 실패하므로 하나씩.
- 태그 진단 빌드 `--build-property "build.extra_flags=-DUWB_DEBUG=1"`: 부팅 때 시리얼을 최대 30초 기다리고, 3초 동안 `cfg <주기ms> <슬롯> <ble> <set> <accel>` 을 받아 설정을 바꿔 볼 수 있다. 시리얼로 `!` 를 보내면 재부팅.

## 서버 쪽

| 앵커 | 경로 | 처리 |
|---|---|---|
| A | `POST /api/internal/sensor-batches` (GATEWAY 키) | 가속도 저장·낙상 판정. `uwb` 필드는 `UwbDebugRelay` |
| B·C | `POST /api/internal/uwb-ranges` (GATEWAY 키, 시험용) | `UwbDebugRelay` |

`UwbDebugRelay` 는 `NIGHTINGALE_FALL_UWB_DEBUG=true` 일 때만 로그(`uwb anchor=… cm=[…]`)와 병동 WebSocket `uwb.range` 로 내보낸다. 거리는 저장하지 않는다. 정식 앵커 입력은 S15P31C101-497 에서 정한다.

```bash
# 서버에서 거리 보기
docker logs -f --since 1m $(docker ps -qf name=backend) 2>&1 | grep --line-buffered "uwb anchor="
```

## 확인 결과 (2026-11-06)

| 항목 | 결과 |
|---|---|
| 낙상 경로 | 30분 동안 BLE 연결 유지, 가속도 손실 0(재부팅 직후 10개 제외), 서버 재시작(502, 30초) 동안 쌓았다가 손실 없이 재전송, 낙상 알림 수신 |
| 거리 3개 | 30분 동안 서버에 계속 들어옴. 한 앵커는 9.2 Hz, 나머지 둘은 4.6 Hz(아래 제약 1) |
| A 의 Wi-Fi | 한 번(11:28) 서버 연결이 끊기고 재연결 실패. USB 전원을 뺐다 꽂아야 복구됐다(원인 미확인) |

## 알려진 제약

1. **앵커 둘의 측거 시점이 겹치면 둘 다 절반(4.6 Hz)이 된다.** 앵커끼리 시각을 맞추지 않아 재부팅마다 어느 쌍이 겹칠지 달라진다. 셋 다 9 Hz 가 나온 적도 있다.
2. **앵커 하나라도 꺼지면 태그가 그 세션을 기다리느라 나머지도 느려진다**(꺼진 앵커가 첫 세션이면 다른 앵커가 0). 세 앵커 모두 전원을 유지한다. 보조배터리 자동 꺼짐에 주의.
3. **C → B BLE 는 7 m 넘게 떨어지면 연결이 안 됐다.** C 는 B 가까이 둔다.
4. 앵커가 태그에 12~20 cm 로 붙으면 태그가 멈춘 적이 있다. 50 cm 이상 띄운다.
5. 거리는 실제보다 길게 나온다. 같은 높이·낮은 배치에서 7개 지점 실측: `측정 ≈ 1.155 × 실제 + 0.07 m`, 가까우면(1 m 안) ±10 cm. 원인 미확인(가림·반사 추정). 설치 후 다시 재야 한다.
