# mmWave 호흡 감지 자료조사 및 레퍼런스 확인

Jira: [S15P31C101-52] [센서] mmWave 호흡 감지 자료조사 및 레퍼런스 확인 (에픽 S15P31C101-50 통신 센서 모듈)

mmWave 레이더로 호흡을 재는 원리, 사용할 DFRobot 센서 두 종의 데이터시트, 재난 환경에서 레이더로 사람을 찾은 사례를 조사했다.

| 폴더 | 하위 작업 | 한 줄 정리 |
|---|---|---|
| [01-breathing-principle](01-breathing-principle/README.md) | S15P31C101-60 mmWave 호흡 감지 원리 조사 | FMCW 반사파의 위상 변화로 가슴의 mm 단위 움직임을 읽음. 센서와 사람이 가만히 있어야 하고 수십 초 관찰 필요 |
| [02-sensor-datasheet](02-sensor-datasheet/README.md) | S15P31C101-61 mmWave 센서 데이터시트 확인 | C4001(24GHz)은 존재 감지 16m, 호흡 없음. C1001(60GHz)은 1.5m 안에서 호흡과 심박 숫자 제공 |
| [03-disaster-use-cases](03-disaster-use-cases/README.md) | S15P31C101-62 재난 환경 mmWave 활용 사례 조사 | NASA FINDER가 네팔 지진에서 레이더로 4명 구조. mmWave는 연기는 통과하지만 두꺼운 벽, 잔해 투과는 약함 |

## 센서 수령 후 먼저 확인할 것

- C4001 OUT 핀과 UART 출력이 나오는지, 출력 전압이 보드에 맞는지 → 02 문서
- C1001 수면 모드에서 1.5m 안 호흡 값이 나오는지, 처음 값이 나올 때까지 걸리는 시간 → 01, 02 문서
- 센서를 손에 들었을 때와 내려놓았을 때 결과 차이 → 01 문서
- 문, 얇은 벽, 연기 너머에서 감지가 되는지 → 03 문서
