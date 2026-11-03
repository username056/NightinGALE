# backend

스마트 요양병원 시스템의 관제·기록 서버(NightinGALE). 위치 팀이 계산한 위치와 앱이 올리는 음성·이벤트를 받아 위치 표시·감시, 안전 이벤트, 차팅, 인계를 처리하고, 대시보드·앱에 REST 와 WebSocket 으로 제공한다.

| 항목 | 선택 | 비고 |
|---|---|---|
| 런타임 | Java 21 (Temurin) | Gradle toolchain 이 맞는 JDK 를 찾는다 |
| 프레임워크 | Spring Boot 4.1.2, Gradle 9 (Kotlin DSL) | Spring Framework 7, Spring Security 7, Jackson 3 (`tools.jackson.*`) |
| DB | PostgreSQL 18, Spring Data JPA, Flyway | `ddl-auto: validate`. 스키마는 마이그레이션으로만 바꾼다 |
| 실시간 | Spring WebSocket `/ws/wards/{wardId}` | JSON 봉투 `{type, seq, ts, payload}` |
| API 문서 | springdoc-openapi 3 | `/swagger-ui.html`, `/v3/api-docs` |
| 객체 저장소 | AWS SDK v2 S3 클라이언트 | 로컬 RustFS(S3 호환), 운영은 S3 호환 아무거나 |
| LLM | Spring AI 2 OpenAI starter | SSAFY GMS(OpenAI 호환 프록시) |
| 보안 | Spring Security, OAuth2 Resource Server(JWT HS256) | 로그인 `POST /api/auth/login` 이 Mock EMR 로 계정 확인 후 토큰 발급(13시간). local 은 permitAll 이지만 토큰이 오면 검증한다 |
| 테스트 | JUnit 5, Testcontainers(PostgreSQL) | Docker 필요 |
| 포맷 | Spotless + google-java-format | `./gradlew spotlessApply` |

## 요구 사항

- JDK 21
- Docker Desktop (compose 로 DB·저장소를 띄우고, 테스트도 Testcontainers 로 PostgreSQL 을 띄운다)

## 빠른 시작

```bash
cd backend
./gradlew bootRun        # compose.yaml 의 postgres·rustfs·mock-emr 를 자동으로 올리고 서버 시작 (local 프로파일)
```

| 주소 | 내용 |
|---|---|
| http://localhost:8080/swagger-ui.html | API 문서 |
| http://localhost:8080/actuator/health | 헬스체크 (DB 포함) |
| ws://localhost:8080/ws/wards/{wardId} | 실시간 구독 |
| localhost:5432 (nightingale / nightingale) | PostgreSQL |
| http://localhost:9001/rustfs/console/ (nightingale / nightingale123) | RustFS 콘솔. S3 API 는 9000 |
| http://localhost:8091/swagger-ui.html | Mock EMR (직원 계정 확인·환자 명단, [mock-emr/README.md](mock-emr/README.md)) |

IDE 에서 실행할 때는 `NightingaleApplication` 을 그대로 실행하면 된다(compose 자동 기동은 bootRun 과 같다). compose 없이 Testcontainers 로 DB 를 띄워 실행하려면 `src/test` 의 `TestNightingaleApplication` 을 실행한다.

PC 에 다른 PostgreSQL 이 5432 를 쓰고 있으면 compose 가 "port is already allocated" 로 실패한다. 그때는 `.env` 에 `POSTGRES_PORT=15432` 처럼 호스트 포트만 바꾸면 된다(Spring 은 compose 가 실제로 연 포트를 읽으므로 다른 설정은 손대지 않는다). 9000·9001·8091 도 같은 식으로 `RUSTFS_PORT`, `RUSTFS_CONSOLE_PORT`, `MOCK_EMR_PORT` 로 바꾼다. Mock EMR 포트를 바꿨으면 백엔드가 부르는 주소 `EMR_BASE_URL` 도 같이 바꾼다.

Mock EMR 은 이미지를 직접 빌드하므로 처음 `bootRun` 은 몇 분 더 걸린다. Mock EMR 코드를 바꿨으면 `docker compose up -d --build mock-emr` 로 다시 빌드한다.

## 자주 쓰는 명령

```bash
./gradlew spotlessApply          # 포맷 맞추기. 커밋 전에 실행
./gradlew test                   # 테스트 (Docker 필요)
./gradlew build                  # spotlessCheck + 컴파일 + 테스트 + jar. MR 에서 CI 가 같은 명령을 돌린다
./gradlew bootRun --args='--spring.profiles.active=local'

docker compose up -d                       # 의존 서비스만 올리기 (postgres, rustfs, mock-emr)
docker compose down                        # 내리기 (데이터는 볼륨에 남음)
docker compose down -v                     # 데이터까지 삭제
```

## 프로파일과 환경 변수

| 프로파일 | 용도 | 특징 |
|---|---|---|
| `local` (기본) | 개발자 PC | 모든 API 허용(permitAll), compose 자동 기동, 버킷 자동 생성, DEBUG 로그 |
| `test` | `./gradlew test` | Testcontainers PostgreSQL, 저장소 비활성, 더미 LLM 키 |
| `prod` | 서버 ([../infra/compose.yaml](../infra/compose.yaml)) | 비밀값은 환경 변수 필수(기본값 없음), compose 비활성, 버킷 자동 생성, Nginx 가 넘긴 `X-Forwarded-*` 인식 |

환경 변수 이름과 기본값은 [.env.example](.env.example) 에 있다. 로컬은 기본값이 compose 와 맞춰져 있어 `.env` 없이 동작한다. GMS 키처럼 개인 값만 환경 변수로 넣는다. `.env` 는 커밋하지 않는다(CONTRIBUTING.md 5절).

`application-prod.yaml` 에 기본값 없는 환경 변수(`${이름}`)를 새로 넣으면 같은 MR 에서 `../infra/compose.yaml` 의 backend `environment` 와 `../infra/.env.example` 에도 추가하고 서버 담당에게 알린다. 빠지면 dev 머지 뒤 자동 배포가 기동 실패로 멈추고 이전 버전으로 되돌아간다.

## 구조

```
backend/
├── build.gradle.kts, settings.gradle.kts, gradlew      Gradle
├── compose.yaml                                        개발용 postgres · rustfs · mock-emr
├── Dockerfile                                          서버 이미지. 운영 compose(../infra/compose.yaml)가 빌드
├── .env.example                                        환경 변수 이름·기본값
├── src/main/java/com/ssafy/nightingale/
│   ├── NightingaleApplication.java
│   ├── common/        config(보안·CORS·OpenAPI·설정 프로퍼티), storage(S3 클라이언트)
│   ├── realtime/      WebSocket 설정, 병동 구독·브로드캐스트, Envelope
│   ├── ward/          병동·도면·구역·경계·관리자 설정, 스냅샷
│   ├── patient/       환자 한 명 조회(API-07, EMR 정보 + 태그), 환자–태그 연결·해제(PUT·DELETE /api/devices/{id}/patient-link, 이력 보존), 태그 → 환자(resolveTag), 외출 허가
│   ├── nurse/         로그인·내 정보(API-01·02), JWT 발급·검증, 근무조(DAY/NIGHT), NurseRef
│   ├── device/        장치 등록(POST /api/devices), 병동 장치 목록(API-08), 연결 상태(15초 미수신이면 끊김, 바뀌면 device.status)
│   ├── positioning/   받은 위치 저장(POST /api/positions, 같은 서버의 위치 팀 프로그램이 계산), 환자 연결해 전송, 감시 공백 판단
│   ├── safety/        SafetyEvent(낙상 의심·이탈·장시간 미동·패턴 변화), 경보 수락·에스컬레이션
│   ├── fall/          낙상 의심 감지. 가속도 수신(FD-01), 태그별 2초 창 → 낙상 AI 점수(FD-02) → 연속 판정·묶기 → 경보 생성
│   ├── charting/      Visit·RecordingSession·Utterance·ChartDraft·NursingRecord·Consent
│   ├── handover/      SBAR 인계 초안·수신 확인
│   ├── task/          미처리 업무·기한 알림
│   └── emr/           EMR 경계. 직원 계정 확인·환자 명단을 Mock EMR 에서 HTTP 로 읽고(client), 병동별 명단을 메모리에만 둔다(EmrPatientService. EMR 이 죽으면 마지막 명단 + emrStale). EmrRosterRefresher 가 30초마다 다시 읽어 바뀐 환자를 patient.changed 로 알린다
├── src/main/resources/
│   ├── application.yaml, application-local.yaml, application-prod.yaml
│   └── db/migration/V1__init.sql                       Flyway
├── src/test/java/...                                   Testcontainers 설정, 헬스·WebSocket 테스트
├── mock-emr/                                           시연용 가짜 EMR. 따로 빌드하는 Gradle 프로젝트 (mock-emr/README.md)
├── fall-ai/                                            낙상 AI 추론 서버(FD-02). 따로 빌드하는 Python 프로젝트 (fall-ai/README.md)
└── tools/uwb_sim/                                      Python UWB 시뮬레이터 (Gradle 과 무관, tools/uwb_sim/README.md)
```

각 도메인 패키지의 책임은 그 패키지의 `package-info.java` 에 적혀 있다. 코드는 도메인 패키지 안에 `controller`, `service`, `repository`, `domain`(엔티티), `dto` 하위 패키지로 둔다. 도메인끼리는 서비스 계층에서만 호출하고 리포지토리를 직접 쓰지 않는다.

## 규칙

**API**

- 경로는 `/api/...`. 계획서·노션 API 명세의 경로(`/api/positions`, `/api/wards/{id}/snapshot` 등)를 출발점으로 쓴다.
- 요청·응답 DTO 는 `record`. 엔티티를 그대로 반환하지 않는다.
- 오류 응답은 Spring 의 ProblemDetail(RFC 9457) 형식이다. 도메인 오류는 `ErrorResponseException` 을 상속하거나 `@ExceptionHandler` 에서 `ProblemDetail` 을 만든다.
- 모든 컨트롤러에 `@Tag`, 주요 엔드포인트에 `@Operation(summary=...)` 를 붙여 Swagger 에서 바로 읽히게 한다.

**DB (Flyway)**

- 파일명 `V{번호}__{영역}_{내용}.sql`. 예) `V2__device_tag_anchor.sql`
- 번호는 dev 에 병합된 마지막 번호 + 1. 병합 전에 충돌하면 rebase 후 번호를 올린다.
- 테이블·컬럼은 snake_case, PK 는 `id uuid DEFAULT gen_random_uuid()`.
- 시각은 `timestamptz`(UTC). 측정 시각과 서버 수신 시각은 컬럼을 나눈다.
- 환자 원본은 두지 않는다. `emr_patient_id` 로 참조만 한다.
- 이미 병합된 마이그레이션은 고치지 않고 새 버전으로 바꾼다.

**시간**

- 저장·전송은 UTC(`Instant`). 표시 시각(Asia/Seoul)은 클라이언트가 바꾼다.
- 장치 데이터는 `measured_at`(장치 시각 또는 보정 시각)과 `received_at`(서버 수신)을 구분한다.

**실시간 (WebSocket)**

- 서버 → 클라이언트만 WebSocket 으로 보낸다. 클라이언트 입력(경보 수락, 확인 결과)은 REST 로 받는다.
- 봉투 형식:

```json
{ "type": "position.updated", "seq": 1024, "ts": "2026-11-05T13:21:03.120Z",
  "payload": { "targetId": "patient-tag-01", "targetKind": "patient_tag", "emrPatientId": "P-0003",
               "x": 3.12, "y": 1.80, "zoneId": "corridor", "state": "valid",
               "measuredAt": "2026-11-05T13:21:02.900Z", "replay": false } }
```

- `type` 은 `영역.동작`. 위치·감시·패턴·EMR·장비 메시지는 `realtime.MessageTypes` 상수(`position.updated`, `monitoring.changed`, `pattern.detected`, `patient.changed`, `device.status`), 경보·방문·차팅·미처리는 `safety.event.*`, `visit.changed`, `charting.*`, `pending.changed`. 이름·payload 는 웹 대시보드 `frontend/src/realtime/envelope.ts`·`frontend/src/api/types.ts` 와 노션 API 명세서 'WebSocket 메시지' 절이 같다.
- `seq` 는 병동별 순번이다. 동시에 보내도 모든 구독자가 같은 seq 순서로 받는다. 연결마다 보낼 줄과 전송 스레드가 따로 있어, 응답 없는 연결 하나가 다른 구독자나 보내는 쪽을 막지 않는다(줄이 256개를 넘으면 그 연결을 끊는다). 건너뛰면 `GET /api/wards/{id}/snapshot` 으로 다시 맞춘다. 서버가 재시작하면 0부터 다시 센다.
- 보내는 쪽은 `RealtimePublisher` 를 주입받아 `broadcast(wardId, type, payload)` 를 호출한다. 스냅샷의 `seq`(그 스냅샷에 반영된 마지막 순번)는 `currentSeq(wardId)`.
- 연결 보안(COM-02): 브라우저 WebSocket 은 헤더를 못 붙이므로 토큰을 서브프로토콜로 보낸다. URL 에는 넣지 않는다(접속 기록에 남음).

```js
new WebSocket(`wss://…/ws/wards/${wardId}`, ['bearer', accessToken])
```

  - 서버(`realtime.WardHandshakeInterceptor`)가 연결 순간에 토큰을 확인한다. 없거나 틀리거나 만료면 401, 토큰의 병동과 주소의 병동이 다르면 403 으로 연결을 거부한다. 응답 서브프로토콜은 `bearer`.
  - 연결 뒤 토큰이 만료되면 서버가 닫기 코드 `4401` 로 끊는다. 이 코드면 같은 토큰으로 재연결하지 말고 다시 로그인한다.
  - local(`permit-all`)은 토큰 없이도 연결된다. 토큰이 오면 검증은 한다.

**코드**

- 포맷은 google-java-format. `./gradlew spotlessApply` 후 커밋. `build` 에 `spotlessCheck` 가 포함되어 포맷이 다르면 실패한다.
- Lombok 은 `@RequiredArgsConstructor`, `@Getter`, `@Builder`, `@Slf4j` 정도만. DTO 는 record 로.
- 설정값은 `NightingaleProperties`(`nightingale.*`)에 타입으로 추가하고 `@Value` 는 쓰지 않는다.
- Jackson 은 3 이다. `com.fasterxml.jackson` 이 아니라 `tools.jackson.databind.ObjectMapper` 를 주입받는다.

## 외부 연동 설정

| 연동 | 설정 | 메모 |
|---|---|---|
| 객체 저장소 | `nightingale.storage.*` (`S3_ENDPOINT`, `S3_ACCESS_KEY`, `S3_SECRET_KEY`, `S3_BUCKET`) | 로컬은 compose 의 RustFS. 녹음 파일은 여기 두고 DB 에는 키만 저장한다(차팅 계획서 F2). MinIO 공식 이미지는 2026-10 기준 배포 중단되어 RustFS 로 대체했다 |
| LLM | `spring.ai.openai.*` (`OPENAI_BASE_URL`, `OPENAI_API_KEY`, `LLM_MODEL`) | GMS 는 OpenAI 호환 프록시. Spring AI 가 `/v1/chat/completions` 를 붙이므로 base-url 은 `/v1` 없이. 모델 ID 는 GMS 콘솔에서 확인 필요 |
| EMR | `nightingale.emr.base-url` (`EMR_BASE_URL`) | Mock EMR 주소. 로컬 기본 `http://localhost:8091`(compose 의 mock-emr), 운영은 기본값 없이 `http://mock-emr:8091`. HAPI FHIR 는 쓰지 않기로 했다(2026-10-29). 환자 명단은 `emr.service.EmrPatientService` 가 병동별로 메모리에만 둔다(`listAdmitted(wardId)`, `find(emrPatientId)`, `roster(wardId)`). 처음 요청 때 읽고, 다시 읽기(`refresh`)에 실패하면 마지막 명단을 `emrStale=true` 로 계속 준다. 환자 한 명을 찾을 때 캐시에 없으면 EMR 에 직접 묻고, 입원 환자면 응답의 `wardId` 명단에 넣는다(그 병동을 아직 안 읽었으면 병동 전체를 읽는다). 퇴원 환자는 캐시하지 않는다. 한 번도 읽지 못한 병동은 503 `EMR_UNAVAILABLE`. 메모리에 있는 병동은 `nightingale.emr.refresh-interval`(`EMR_REFRESH_INTERVAL`, 기본 30s)마다 다시 읽어 옛 명단과 비교하고, 입원·퇴원·침상 등 바뀐 환자를 그 병동에 `patient.changed`(reason `EMR_SYNC`)로 알린다(EMR-03). 시연에서 바로 다시 읽으려면 `POST /api/internal/dev/emr/refresh`(`X-Service-Key` REPLAY 키, `wardId` 쿼리 선택) |
| 낙상 AI | `nightingale.fall.ai-base-url` (`FALL_AI_BASE_URL`) | 추론 서버 주소(`POST {주소}/v1/score`). 비우면(기본) 가속도는 저장만 하고 판정하지 않는다. 창·간격·연속·묶기 값은 `nightingale.fall.*` |

## 테스트

```bash
./gradlew test
```

- `@SpringBootTest` 는 `TestcontainersConfiguration` 을 `@Import` 하고 `@ActiveProfiles("test")` 를 붙인다. PostgreSQL 컨테이너가 자동으로 뜨고 Flyway 가 적용된다.
- Docker 가 꺼져 있으면 DB 테스트가 실패한다. 순수 단위 테스트는 `@SpringBootTest` 없이 작성한다.
- 들어 있는 테스트: 컨텍스트 기동(`NightingaleApplicationTests`), 헬스·OpenAPI(`HealthEndpointTest`), WebSocket 브로드캐스트·동시 전송 순서(`WardSocketHandlerTest`), 멈춘 연결 격리(`WardSocketHandlerSlowClientTest`, Docker 불필요), 실시간 연결 토큰 확인(`WardSocketAuthTest`), 토큰 만료 시 끊기(`WardSubscriberExpiryTest`, Docker 불필요), 낙상 가속도 수신·중복·ACK(`SensorBatchApiTest`), 수신부터 경보까지(`FallPipelineIntegrationTest`, AI 는 가짜), 낙상 판정 버퍼·연속 판정·묶기(`fall.detect` 아래, Docker 불필요), 장치 등록·목록(`DeviceApiTest`), 연결 상태 알림(`DeviceStatusMonitorTest`), 환자–태그 연결·해제(`PatientLinkApiTest`), EMR 명단 캐시·장애 시 마지막 명단·다시 읽기 비교와 patient.changed(`EmrPatientServiceTest`, Docker 불필요), 갱신 스케줄러 주기·정지(`EmrRosterRefresherTest`, Docker 불필요), 환자 한 명 조회(`PatientApiTest`), EMR 명단 즉시 다시 읽기 API-11(`DevEmrRefreshApiTest`).

## 아직 없는 것

| 항목 | 언제 |
|---|---|
| 역할별 권한, REST API 의 병동 권한 확인 | 로그인·WebSocket 토큰 확인(COM-02)은 있음. 간호사 폰 장비 ID 는 `nightingale.nurse.phone-devices` 설정(device 테이블 전까지) |
| 간호기록 전송 `EmrPort` | 직원 확인·환자 명단 읽기·30초 갱신은 있음. 전송은 `charting` 착수 시 |
| 도메인 테이블(V2~) 과 엔티티 | 각 기능 브랜치 |
| STT 연동 | 차팅 계획서대로 서비스 선정 후 |
| Redis | 서버 인스턴스를 늘리거나 큐가 필요해질 때 |
