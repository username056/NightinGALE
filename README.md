# NightinGALE · 스마트 요양병원 시스템

요양병원 입원 환자가 UWB 태그를 차면 병동 지도에 위치가 실시간으로 뜨고, 넘어지면 카메라 없이 감지해 간호사에게 알립니다. 간호사가 환자 곁에 가면 앱이 그 환자를 알아보고, 말로 한 조치를 AI가 간호기록 초안으로 정리해 EMR로 보냅니다.

> SSAFY 15기 2학기 자율 프로젝트 · 광주 1반 C101

| 항목 | 주소 |
|---|---|
| 대시보드 | https://server.example.com |
| API 문서(Swagger) | https://server.example.com/swagger-ui.html |

## 주요 기능

| 기능 | 내용 |
|---|---|
| 낙상 감지 | 환자 태그(Arduino Stella)가 가속도를 50 Hz로 보내면, 서버가 최근 2초씩 낙상 AI(점수 0.8 이상)에 물어 연속으로 걸리면 경보를 만듭니다. 앵커 A의 mmWave(C4001)가 사람 있음/없음으로 낙상을 확인합니다. 영상이 없어 화장실에도 둘 수 있습니다 |
| 실시간 위치 | 병동 앵커 3개가 태그까지 UWB 거리를 재면 위치 서버가 좌표·구역을 계산합니다. 대시보드 지도에 0.5초 간격으로 표시하고, 측정이 끊기면 3초 뒤 '확인 중', 30초 뒤 '위치 모름'으로 바꿉니다 |
| 위험 구역 경보 | 비상계단·관계자 외 출입 금지 구역의 출입문 3 m 안에 2초 넘게 머물면 '접근', 구역 안에 2초 넘게 있으면 '진입'을 알립니다. 벗어나고 30초가 지나야 다시 알립니다 |
| 경보 처리 | 경보는 대시보드와 간호사 앱에 동시에 뜹니다. 간호사가 환자 곁에 도착하면 첫 도착 시각이 자동으로 남고, 현장에서 낙상/오경보를 확인해 닫습니다 |
| 방문 기록 | 간호사 폰이 UWB로 30 cm 안에 10초 머문 환자 태그를 골라 방문을 엽니다. 녹음한 내용은 그 환자 기록으로 붙습니다 |
| 음성 차팅 | 폰에서 STT와 화자 분리를 하고(온디바이스), 서버가 SSAFY GMS(LLM)로 간호기록 초안을 만듭니다. 칸마다 근거 발화와 음성 구간이 붙어 다시 들어 볼 수 있습니다. 간호사가 확정하면 EMR로 자동 전송하고, 전송이 실패하면 복사해 직접 입력합니다 |
| 이상행동 | 환자 위치만으로 세 가지를 봅니다. ① 위험 구역 접근·진입: 위 행의 경보입니다. ② 보행 속도 저하: 하루 보행 속도를 직전 14일 평소와 비교해, 달라지면 근거와 함께 환자 카드에 표시합니다. ③ 이동 경로 이상: 이동 한 번이 끝나면 평소 14일 이동과 비교하고, 달라 보이는 이동은 SSAFY GMS(LLM)가 지도 그림과 함께 판정합니다(AI 추정, 조회 API). 기능·기술·근거는 [docs/이상행동/README.md](docs/이상행동/README.md)에 있습니다 |
| 미처리 목록 | 현장 확인 안 된 경보, 환자를 지정해야 하는 초안, 검토할 초안, EMR 전송이 실패해 직접 입력해야 하는 기록을 병동별로 모아 보여 줍니다 |

## 주요 화면

### 간호스테이션 대시보드

| 낙상 의심 경보 | 병동 지도(평면) |
|---|---|
| ![낙상 의심 경보](docs/화면/대시보드_낙상경보.png) | ![평면 지도](docs/화면/대시보드_평면지도.png) |
| 경보가 뜨면 화면 왼쪽 위 배너와 지도 위 표시가 빨갛게 바뀌고, 미처리 목록에 올라갑니다. 환자 목록에는 낙상 고위험·이상행동(보행 속도 저하)이 함께 보입니다 | 입체·평면 지도를 바꿔 볼 수 있습니다. 환자 태그 위치, 침상, 앵커(A·B·C), 출입문 접근 반경을 표시합니다 |

| 간호기록 초안 검토 | 환자 지정 | EMR 전송 실패 시 복사 |
|---|---|---|
| ![초안 검토](docs/화면/대시보드_초안검토.png) | ![환자 지정](docs/화면/대시보드_환자지정.png) | ![전송 실패 복사](docs/화면/대시보드_전송실패복사.png) |
| 구술 원문과 AI가 채운 DAR 초안을 나란히 보고 고친 뒤 확정합니다 | 구술만으로 환자를 정하지 못한 기록은 가까이 있던 환자 후보 중에서 고릅니다 | EMR 전송이 실패하면 확정된 기록을 복사해 직접 입력합니다 |

화면은 목 모드(`frontend`, `pnpm dev`)의 시연 데이터로 찍었습니다. 환자 이름은 가명입니다.

## 시스템 아키텍처

![시스템 아키텍처](docs/계획서/시스템_아키텍처.png)

원본은 [docs/계획서/시스템_아키텍처.html](docs/계획서/시스템_아키텍처.html)입니다. 설명 글씨를 뺀 [간단 버전](docs/계획서/시스템_아키텍처_간단.png)도 있습니다.

| 구성 요소 | 내용 |
|---|---|
| 환자 태그 | Arduino Stella. UWB 측거, BLE, 3축 가속도 |
| 병동 앵커 | 앵커 A(게이트웨이)·B: Portenta C33 + UWB Shield, Wi-Fi로 서버 전송. 앵커 C: Stella, 거리를 BLE로 B에 넘김 |
| mmWave 센서 | DFRobot C4001. 앵커 A에 UART로 연결, 사람 있음/없음 변화 전송 |
| 간호사 앱 | Android(Kotlin, Jetpack Compose). Jetpack UWB, BLE, 온디바이스 STT |
| 웹 대시보드 | 간호스테이션 화면. 병동 지도, 경보, 환자, 초안 검토 |
| 관제·기록 서버 | Spring Boot. REST API, WebSocket, 낙상 판정, 차팅, EMR 연동 |
| 위치 서버 | Python. UWB 거리 → 좌표·구역(MQTT) |
| 낙상 AI | Python FastAPI + PyTorch. 가속도 2초 창 → 낙상 점수 |
| Mock EMR | 시연용 EMR. 직원 계정, 환자 명단, 간호기록 저장 |

## 기술 스택

| 영역 | 기술 |
|---|---|
| Backend | Java 21, Spring Boot 4.1, Spring Security(JWT), Spring Data JPA, Flyway, Spring WebSocket, Spring AI(OpenAI 호환), HiveMQ MQTT Client, AWS SDK v2(S3), springdoc-openapi |
| DB·저장소 | PostgreSQL 18, RustFS(S3 호환, 녹음 파일), Mosquitto(MQTT) |
| Frontend | React 19, TypeScript 6, Vite 8, Zustand, MSW, Vitest, pnpm |
| Android | Kotlin 2.2, Jetpack Compose, Jetpack UWB, BLE, sherpa-onnx(STT·화자 분리) |
| AI·위치 | Python 3.12, FastAPI, PyTorch(낙상 모델), paho-mqtt(위치 서버) |
| LLM | SSAFY GMS(OpenAI 호환) |
| Embedded | Arduino Portenta C33 + UWB Shield, Arduino Stella, DFRobot C4001 |
| Infra | AWS Lightsail(Ubuntu 24.04), Docker Compose, Nginx, Let's Encrypt, GitLab CI(Runner), Mattermost 알림 |

자세한 버전은 [포팅 매뉴얼](docs/포팅매뉴얼/포팅_매뉴얼.md)에 있습니다.

## ERD

![ERD](docs/설계(ERD)/ERD_현재.png)

테이블 20개(백엔드 18개, Mock EMR 2개)입니다. 환자·직원 원본은 EMR에만 두고, 우리 DB는 EMR ID로만 참조합니다. 테이블 명세와 상태 흐름은 [docs/설계(ERD)/ERD_현재.md](docs/설계(ERD)/ERD_현재.md)에 있습니다.

## 산출물

| 문서 | 위치 |
|---|---|
| ERD·테이블 명세 | [docs/설계(ERD)/ERD_현재.md](docs/설계(ERD)/ERD_현재.md) |
| API 명세서 | [docs/api/API_명세서.md](docs/api/API_명세서.md), 실행 중인 서버의 Swagger |
| 포팅 매뉴얼 | [docs/포팅매뉴얼/포팅_매뉴얼.md](docs/포팅매뉴얼/포팅_매뉴얼.md) |
| 시스템 아키텍처 | [docs/계획서/시스템_아키텍처.png](docs/계획서/시스템_아키텍처.png) |
| 기능별 개발 계획서 | [docs/계획서/](docs/계획서/) (낙상, UWB 위치추적, 차팅, 웹 대시보드) |
| 이상행동 기능·기술·근거 | [docs/이상행동/README.md](docs/이상행동/README.md) (기능별 폴더: 1_위험구역, 2_보행속도저하, 3_이동경로이상) |

## 폴더 구조

```
├── backend/                  관제·기록 서버 (Spring Boot)
│   ├── mock-emr/             시연용 Mock EMR (Spring Boot, H2)
│   ├── positioning-service/  위치 서버 (Python, MQTT)
│   └── fall-ai/              낙상 AI 추론 서버 (FastAPI)
├── frontend/                 간호스테이션 웹 대시보드 (React)
├── android/                  간호사 앱(staff-app), 음성 모듈(speech), UWB·BLE 테스트 앱
├── embedded/                 아두이노 펌웨어 (태그, 앵커, mmWave)
├── ai/                       낙상 모델 학습·평가, STT 모델 평가
├── infra/                    서버 설정·배포 (compose, Nginx, 배포 스크립트)
├── hardware/  data/          하드웨어 자료, 작은 샘플 데이터
└── docs/                     계획서, 설계, API, 포팅 매뉴얼
```

## 실행

각 폴더의 README를 봅니다. 서버 배포는 [infra/README.md](infra/README.md), 전체 정리는 [포팅 매뉴얼](docs/포팅매뉴얼/포팅_매뉴얼.md)에 있습니다.

| 대상 | 명령 | 문서 |
|---|---|---|
| 백엔드 | `cd backend && ./gradlew bootRun` (DB·저장소·Mock EMR·MQTT 자동 기동, Docker 필요) | [backend/README.md](backend/README.md) |
| 대시보드 | `cd frontend && pnpm install && pnpm dev` (기본은 서버 없이 목 모드) | [frontend/README.md](frontend/README.md) |
| 간호사 앱 | `cd android/staff-app && gradlew.bat assembleDebug` | [android/README.md](android/README.md) |
| 펌웨어 | Arduino IDE 2.3, 보드·라이브러리 버전은 문서 참고 | [embedded/README.md](embedded/README.md) |

협업 규칙(브랜치, 커밋, Jira)은 [CONTRIBUTING.md](CONTRIBUTING.md)에 있습니다.

## 팀

유현석(팀장), 권영호, 김소영, 박효진, 심영주, 오명헌, 정지성
