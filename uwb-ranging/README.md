# UWB 거리 측정 자료조사 및 레퍼런스 확인

Jira: [S15P31C101-51] [통신] UWB 거리 측정 자료조사 및 레퍼런스 확인 (에픽 S15P31C101-50 통신센서 모듈 자료조사)

UWB가 거리를 재는 원리, 우리가 쓰는 Arduino UWB 모듈의 공식 문서, 스마트폰 UWB 연동 방법, 장애물이 있을 때의 정확도를 조사했다.

| 폴더 | 하위 작업 | 한 줄 정리 |
|---|---|---|
| [01-uwb-principle](01-uwb-principle/README.md) | S15P31C101-56 UWB 동작 원리 조사 | 기본은 DS-TWR(메시지 3개로 시계 오차 상쇄). 방향은 다중 안테나 AoA, 다수 태그는 TDoA |
| [02-uwb-module-docs](02-uwb-module-docs/README.md) | S15P31C101-57 UWB 모듈 공식 문서 확인 | Shield(SR150, 안테나 3개, AoA)는 C33에 꽂아 쓰는 앵커, Stella(SR040)는 코인전지 태그. 공식 1:1 예제로 바로 측정 가능 |
| [03-smartphone-uwb](03-smartphone-uwb/README.md) | S15P31C101-58 스마트폰 UWB 연동 방법 조사 | BLE로 찾고 설정 교환 후 UWB 측정. Android는 Jetpack UWB만 가능, 앱이 포그라운드여야 결과 수신 |
| [04-nlos-accuracy](04-nlos-accuracy/README.md) | S15P31C101-59 장애물 환경 UWB 정확도 사례 조사 | 장애물이 있으면 거리가 길게 틀어짐(수십 cm\~m). NLOS 식별 후 보정하거나 덜 믿는 방식으로 대응 |

## 모듈 수령 후 먼저 확인할 것

- 공식 Two-Way Ranging 예제(Stella ↔ Shield)로 거리 값이 나오는지, 출력 단위가 mm인지 cm인지 → 02 문서
- 라이브러리에서 채널, 주기, STS 키를 바꿀 수 있는지, AoA 값이 나오는지 → 02 문서
- NearbyDemo + Android 데모 앱으로 폰과 거리 측정이 되는지 → 03 문서
- 라이브러리가 첫 경로 세기 같은 NLOS 진단 값을 주는지 → 04 문서
