# backend

스마트 요양병원 시스템의 관제·기록 서버(NightinGALE). 위치 팀이 계산한 위치와 앱이 올리는 음성·이벤트를 받아 위치 표시·감시, 안전 이벤트, 차팅, 인계를 처리하고, 대시보드·앱에 REST 와 WebSocket 으로 제공한다.

| 항목 | 선택 | 비고 |
|---|---|---|
| 런타임 | Java 21 (Temurin) | Gradle toolchain 이 맞는 JDK 를 찾는다 |
| 프레임워크 | Spring Boot 4.1.2, Gradle 9 (Kotlin DSL) | Spring Framework 7, Spring Security 7, Jackson 3 (`tools.jackson.*`) |
| DB | PostgreSQL 18, Spring Data JPA, Flyway | `ddl-auto: validate`. 스키마는 마이그레이션으로만 바꾼다 |
| 실시간 | Spring WebSocket `/ws/wards/{wardId}` | JSON 봉투 `{type, seq, ts, payload}` |
| 위치 수신 | MQTT(HiveMQ MQTT Client), 브로커 Mosquitto | 위치 팀 프로그램이 토픽 `nightingale/positions` 로 보낸다 |
| API 문서 | springdoc-openapi 3 | `/swagger-ui.html`, `/v3/api-docs` |
| 객체 저장소 | AWS SDK v2 S3 클라이언트 | 로컬 RustFS(S3 호환), 운영은 S3 호환 아무거나 |
| LLM | Spring AI 2 OpenAI starter | SSAFY GMS(OpenAI 호환 프록시) |
| 보안 | Spring Security, OAuth2 Resource Server(JWT HS256) | 로그인 `POST /api/auth/login` 이 Mock EMR 로 계정 확인 후 토큰 발급(13시간). local 은 permitAll 이지만 토큰이 오면 검증한다 |
| 테스트 | JUnit 5, Testcontainers(PostgreSQL, Mosquitto) | Docker 필요 |
| 포맷 | Spotless + google-java-format | `./gradlew spotlessApply` |

## 요구 사항

- JDK 21
- Docker Desktop (compose 로 DB·저장소를 띄우고, 테스트도 Testcontainers 로 PostgreSQL 을 띄운다)

## 빠른 시작

```bash
cd backend
./gradlew bootRun        # compose.yaml 의 postgres·rustfs·mock-emr·mosquitto 를 자동으로 올리고 서버 시작 (local 프로파일)
```

| 주소 | 내용 |
|---|---|
| http://localhost:8080/swagger-ui.html | API 문서 |
| http://localhost:8080/actuator/health | 헬스체크 (DB 포함) |
| ws://localhost:8080/ws/wards/{wardId} | 실시간 구독 |
| localhost:5432 (nightingale / nightingale) | PostgreSQL |
| http://localhost:9001/rustfs/console/ (nightingale / nightingale123) | RustFS 콘솔. S3 API 는 9000 |
| http://localhost:8091/swagger-ui.html | Mock EMR (직원 계정 확인·환자 명단, [mock-emr/README.md](mock-emr/README.md)) |
| localhost:1883 (인증 없음) | Mosquitto. 위치 팀 프로그램이 `nightingale/positions` 로 발행하면 백엔드가 받는다 |

IDE 에서 실행할 때는 `NightingaleApplication` 을 그대로 실행하면 된다(compose 자동 기동은 bootRun 과 같다). compose 없이 Testcontainers 로 DB 를 띄워 실행하려면 `src/test` 의 `TestNightingaleApplication` 을 실행한다.

PC 에 다른 PostgreSQL 이 5432 를 쓰고 있으면 compose 가 "port is already allocated" 로 실패한다. 그때는 `.env` 에 `POSTGRES_PORT=15432` 처럼 호스트 포트만 바꾸면 된다(Spring 은 compose 가 실제로 연 포트를 읽으므로 다른 설정은 손대지 않는다). 9000·9001·8091 도 같은 식으로 `RUSTFS_PORT`, `RUSTFS_CONSOLE_PORT`, `MOCK_EMR_PORT` 로 바꾼다. Mock EMR 포트를 바꿨으면 백엔드가 부르는 주소 `EMR_BASE_URL` 도 같이 바꾼다.

Mock EMR 은 이미지를 직접 빌드하므로 처음 `bootRun` 은 몇 분 더 걸린다. Mock EMR 코드를 바꿨으면 `docker compose up -d --build mock-emr` 로 다시 빌드한다.

## 자주 쓰는 명령

```bash
./gradlew spotlessApply          # 포맷 맞추기. 커밋 전에 실행
./gradlew test                   # 테스트 (Docker 필요)
./gradlew build                  # spotlessCheck + 컴파일 + 테스트 + jar. MR 에서 CI 가 같은 명령을 돌린다
./gradlew bootRun --args='--spring.profiles.active=local'

docker compose up -d                       # 의존 서비스만 올리기 (postgres, rustfs, mock-emr, mosquitto)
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
├── compose.yaml                                        개발용 postgres · rustfs · mock-emr · mosquitto
├── mosquitto/mosquitto.conf                            로컬 Mosquitto 설정(인증 없음)
├── Dockerfile                                          서버 이미지. 운영 compose(../infra/compose.yaml)가 빌드
├── .env.example                                        환경 변수 이름·기본값
├── src/main/java/com/ssafy/nightingale/
│   ├── NightingaleApplication.java
│   ├── common/        config(보안·CORS·OpenAPI·설정 프로퍼티), storage(S3 클라이언트)
│   ├── realtime/      WebSocket 설정, 병동 구독·브로드캐스트, Envelope
│   ├── ward/          병동·도면·구역·경계·관리자 설정, 스냅샷(API-04), 환자 카드 목록(API-06, 스냅샷의 patients 와 같은 변환)
│   ├── patient/       환자 한 명 조회(API-07, EMR 정보 + 태그), 환자–태그 연결·해제(PUT·DELETE /api/devices/{id}/patient-link, 이력 보존), 태그 → 환자(resolveTag), 외출 허가
│   ├── nurse/         로그인·내 정보(API-01·02), JWT 발급·검증, 근무조(DAY/NIGHT), NurseRef
│   ├── device/        장치 등록(POST /api/devices), 병동 장치 목록(API-08), 연결 상태(15초 미수신이면 끊김, 바뀌면 device.status)
│   ├── positioning/   위치 받기(POS-02). 위치 팀 프로그램이 MQTT `nightingale/positions` 로 보낸 계산된 위치를 구독(MqttPositionSubscriber)해 태그별 마지막 위치만 메모리에 두고(LivePositions), 환자 연결해 position.updated 로 전송(태그당 초당 2회). 수신이 끊기면 3초 stale·30초 unknown(PositionStateMonitor). 감시 공백(POS-07): 명단의 환자마다 1초에 한 번 감시 중/안 됨(위치 unknown·태그 미연결)을 다시 판단해 바뀐 환자만 monitoring.changed 로 전송(MonitoringMonitor, 마지막 상태는 MonitoringStates). 이 패키지는 DB 에 저장하지 않는다. 위치 이력 저장은 behavior 가 한다(position_log)
│   ├── pattern/       이상행동 판정 결과 표시(BHV-03). 판정 한 건을 환자·항목별 마지막 1건으로 메모리에 두고(PatternStates) 환자 병동에 pattern.detected 로 보낸다(PatternService). 스냅샷 patterns 가 같은 메모리를 읽는다. 판정은 하지 않고, 판정 모듈(behavior)의 PatternJudgedEvent 를 BehaviorJudgmentListener 가 받아 넘긴다. 경보는 만들지 않는다(change 도 카드 문구만, 2026-11-10 결정: 경보는 위험 구역 접근만). 시연용 입구 POST /api/internal/dev/patterns
│   ├── behavior/      보행 속도 저하 판정. 위치 이력(position_log) 저장, 02:00 하루 집계(보행 속도·총 이동 거리·활동 반경), 직전 14일 기준선 비교(판정은 보행 속도만, 활동 범위는 집계만), 환자 이동 지표 조회(GET /api/patients/{id}/mobility). 판정 표시는 pattern 이 한다
│   ├── approach/      위험 구역 접근·진입 경보. 1초마다 태그의 마지막 위치를 읽어 출입문 접근 반경 안·구역 안에 머무는지 판정하고 safety 로 경보를 만든다
│   ├── route/         경로 판정. 이동 한 번이 그 태그의 평소 14일 이동과 다른지 GMS(LLM)로 판정한다(AI 추정, 경보 없음). 조회·지도 그림·간호사 평가(GET /api/patients/{id}/routes)
│   ├── safety/        SafetyEvent(낙상 의심·이탈·장시간 미동·패턴 변화), 경보 수락·에스컬레이션
│   ├── fall/          낙상 의심 감지. 가속도 수신(FD-01), 태그별 2초 창 → 낙상 AI 점수(FD-02) → 연속 판정·묶기 → 경보 생성
│   ├── charting/      Visit·RecordingSession·Utterance·ChartDraft·NursingRecord·Consent
│   ├── handover/      SBAR 인계 초안·수신 확인
│   ├── task/          미처리 업무·기한 알림. 지금은 병동 미처리 목록(`GET /api/wards/{wardId}/pending`, 경보·차팅에서 모음)만 있음
│   └── emr/           EMR 경계. 직원 계정 확인·환자 명단·환자 간호기록 목록을 Mock EMR 에서 HTTP 로 읽고(client), 병동별 명단을 메모리에만 둔다(EmrPatientService. EMR 이 죽으면 마지막 명단 + emrStale). EmrRosterRefresher 가 30초마다 다시 읽어 바뀐 환자를 patient.changed 로 알린다
├── src/main/resources/
│   ├── application.yaml, application-local.yaml, application-prod.yaml
│   └── db/migration/V1__init.sql                       Flyway
├── src/test/java/...                                   Testcontainers 설정, 헬스·WebSocket 테스트
├── mock-emr/                                           시연용 가짜 EMR. 따로 빌드하는 Gradle 프로젝트 (mock-emr/README.md)
├── fall-ai/                                            낙상 AI 추론 서버(FD-02). 따로 빌드하는 Python 프로젝트 (fall-ai/README.md)
├── tools/uwb_sim/                                      Python UWB 시뮬레이터 (Gradle 과 무관, tools/uwb_sim/README.md)
└── tools/route_demo/                                   경로 판정 시연 데이터 SQL (tools/route_demo/README.md)
```

각 도메인 패키지의 책임은 그 패키지의 `package-info.java` 에 적혀 있다. 코드는 도메인 패키지 안에 `controller`, `service`, `repository`, `domain`(엔티티), `dto` 하위 패키지로 둔다. 도메인끼리는 서비스 계층에서만 호출하고 리포지토리를 직접 쓰지 않는다.

이상행동 세 기능(위험 구역 `approach`, 보행 속도 저하 `behavior`, 이동 경로 이상 `route`)의 기능·기술·근거는 [docs/이상행동/README.md](../docs/이상행동/README.md) 에 있다. 설정은 아래 「이상행동 설정」.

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
- 차팅 초안 알림(`charting.ChartingMessageTypes`, S15P31C101-593): 새 초안을 저장하면 환자 매칭 초안은 `charting.draft.ready {draftId, emrPatientId}` 를 환자 병동과 접수 간호사 병동(`capture.ward_id`, 같으면 한 번)에, 환자 미정 초안은 `charting.binding.needed {dictationId(=captureId), draftId}` 를 접수 간호사 병동에 보낸다. 저장한 실행에서 병동마다 한 번 시도할 뿐이라 전송이 실패하면 다시 보내지 않는다. 받는 쪽은 미처리 목록·초안 조회로 다시 맞춘다. 미처리 목록의 검토 대기에는 환자 병동 초안과 그 병동 간호사가 접수한 초안이 함께 나와서, 알림을 받은 병동은 목록에서 그 초안을 찾는다. 웹의 환자 미정 항목에서 환자를 고르면 `POST /api/dictations/{captureId}/resolve` 가 그 초안에 환자를 지정하고 `charting.draft.ready` 를 보낸다.
- `seq` 는 병동별 순번이다. 동시에 보내도 모든 구독자가 같은 seq 순서로 받는다. 연결마다 보낼 줄과 전송 스레드가 따로 있어, 응답 없는 연결 하나가 다른 구독자나 보내는 쪽을 막지 않는다(줄이 256개를 넘으면 그 연결을 끊는다). 건너뛰면 `GET /api/wards/{id}/snapshot` 으로 다시 맞춘다. 서버가 재시작하면 0부터 다시 센다.
- 보내는 쪽은 `RealtimePublisher` 를 주입받아 `broadcast(wardId, type, payload)` 를 호출한다. 스냅샷의 `seq`(그 스냅샷에 반영된 마지막 순번)는 `currentSeq(wardId)`.
- 연결 보안(COM-02): 브라우저 WebSocket 은 헤더를 못 붙이므로 토큰을 서브프로토콜로 보낸다. URL 에는 넣지 않는다(접속 기록에 남음).

```js
new WebSocket(`wss://…/ws/wards/${wardId}`, ['bearer', accessToken])
```

  - 서버(`realtime.WardHandshakeInterceptor`)가 연결 순간에 토큰을 확인한다. 없거나 틀리거나 만료면 401, 토큰의 병동과 주소의 병동이 다르면 403 으로 연결을 거부한다. 응답 서브프로토콜은 `bearer`.
  - 연결 뒤 토큰이 만료되면 서버가 닫기 코드 `4401` 로 끊는다. 이 코드면 같은 토큰으로 재연결하지 말고 다시 로그인한다.
  - local(`permit-all`)은 토큰 없이도 연결된다. 토큰이 오면 검증은 한다.
- 연결 기록(운영 INFO): 연결·종료마다 한 줄씩 남긴다(메시지마다 남기지 않는다). 끊김 원인은 `ws closed` 줄의 닫기 코드로 먼저 가른다. `1000` 앱·웹이 스스로 닫음(화면 이동과 앱 오류는 서버가 구분 못 함), `1006` 닫기 신호 없이 끊김(네트워크·앱 강제 종료), `4401` 토큰 만료, `4500` 서버가 끊음(못 따라옴·전송 실패). `client` 는 앱(`app`)·웹(`web`)과 접속 IP 라 Nginx 접속 기록과 시각·IP 로 맞춰 본다. 토큰 값은 남기지 않는다.

```
ws connected ward=ward-3 session=… nurse=N-001 client=app 203.0.113.10 subscribers=2
ws closed ward=ward-3 session=… nurse=N-001 client=app 203.0.113.10 code=1006 (no close frame (network lost or app killed)) reason=- connectedFor=272s sent=540
ws transport error ward=ward-3 session=… nurse=N-001 client=app 203.0.113.10: EOFException: …
ws handshake rejected 401 /ws/wards/ward-3 client=web 203.0.113.20: … Jwt expired at …
```

**코드**

- 포맷은 google-java-format. `./gradlew spotlessApply` 후 커밋. `build` 에 `spotlessCheck` 가 포함되어 포맷이 다르면 실패한다.
- Lombok 은 `@RequiredArgsConstructor`, `@Getter`, `@Builder`, `@Slf4j` 정도만. DTO 는 record 로.
- 설정값은 `NightingaleProperties`(`nightingale.*`)에 타입으로 추가하고 `@Value` 는 쓰지 않는다.
- Jackson 은 3 이다. `com.fasterxml.jackson` 이 아니라 `tools.jackson.databind.ObjectMapper` 를 주입받는다.

## 외부 연동 설정

| 연동 | 설정 | 메모 |
|---|---|---|
| 객체 저장소 | `nightingale.storage.*` (`S3_ENDPOINT`, `S3_ACCESS_KEY`, `S3_SECRET_KEY`, `S3_BUCKET`) | 로컬은 compose 의 RustFS. 녹음 파일은 여기 두고 DB 에는 키만 저장한다(차팅 계획서 F2). MinIO 공식 이미지는 2026-10 기준 배포 중단되어 RustFS 로 대체했다 |
| LLM | `spring.ai.openai.*` (`OPENAI_BASE_URL`, `OPENAI_API_KEY`, `LLM_MODEL`) | GMS 는 OpenAI 호환 프록시. Spring AI 2.x(OpenAI Java SDK)는 `/chat/completions` 만 붙이므로 base-url 은 `/v1` 까지. 모델 ID 는 GMS 콘솔에서 확인 필요. 차팅 초안 외에 경로 판정(`route`)도 같은 GMS 를 쓴다(아래 「이상행동 설정」) |
| EMR | `nightingale.emr.base-url` (`EMR_BASE_URL`) | Mock EMR 주소. 로컬 기본 `http://localhost:8091`(compose 의 mock-emr), 운영은 기본값 없이 `http://mock-emr:8091`. HAPI FHIR 는 쓰지 않기로 했다(2026-10-29). 환자 명단은 `emr.service.EmrPatientService` 가 병동별로 메모리에만 둔다(`listAdmitted(wardId)`, `find(emrPatientId)`, `roster(wardId)`). 처음 요청 때 읽고, 다시 읽기(`refresh`)에 실패하면 마지막 명단을 `emrStale=true` 로 계속 준다. 환자 한 명을 찾을 때 캐시에 없으면 EMR 에 직접 묻고, 입원 환자면 응답의 `wardId` 명단에 넣는다(그 병동을 아직 안 읽었으면 병동 전체를 읽는다). 퇴원 환자는 캐시하지 않는다. 한 번도 읽지 못한 병동은 503 `EMR_UNAVAILABLE`. 메모리에 있는 병동은 `nightingale.emr.refresh-interval`(`EMR_REFRESH_INTERVAL`, 기본 30s)마다 다시 읽어 옛 명단과 비교하고, 입원·퇴원·침상 등 바뀐 환자를 그 병동에 `patient.changed`(reason `EMR_SYNC`)로 알린다(EMR-03). 시연에서 바로 다시 읽으려면 `POST /api/internal/dev/emr/refresh`(`X-Service-Key` REPLAY 키, `wardId` 쿼리 선택). 환자 간호기록 목록(`GET /api/patients/{id}/nursing-records`, 대시보드에서 환자를 눌러 보는 기록)은 캐시 없이 요청마다 Mock EMR MEMR-06 을 읽고(`emr.client.EmrNursingRecordReader`), 양식 표시 이름과 작성자 이름(환자 병동 직원 명단)을 붙인다. EMR 이 죽으면 503 `EMR_UNAVAILABLE` |
| 위치 수신 MQTT | `nightingale.positioning.mqtt.*` (`POSITION_MQTT_ENABLED`, `POSITION_MQTT_URL`, `POSITION_MQTT_TOPIC`, `POSITION_MQTT_CLIENT_ID`, `POSITION_MQTT_USERNAME`, `POSITION_MQTT_PASSWORD`) | 위치 팀 프로그램이 계산한 위치(UWB 계획서 6.2 형식, 한 건 `{}` 또는 배열 `[]`)를 브로커에서 구독한다. local 은 compose 의 Mosquitto(`tcp://localhost:1883`, 인증 없음)를 기본으로 켜고, 그 외 프로파일은 기본 꺼짐. 서버는 infra compose 가 켠다(`tcp://mosquitto:1883`, 읽기 전용 계정 `backend`, [infra README](../infra/README.md) 「위치 MQTT 브로커」). 브로커가 끊기면 클라이언트가 스스로 다시 붙고 서버 기동은 막지 않는다. 받은 위치는 장치 테이블의 환자 태그만(`target_id` = 장치 코드, 간호사 폰·모르는 태그·병동 없는 태그·이미 받은 것보다 오래된 측정은 버림) 태그별 마지막 위치로 메모리에 두고 그 병동에 `position.updated` 를 보낸다. 같은 태그는 `min-broadcast-interval`(500ms)에 한 번만 보내되 상태·구역이 바뀌면 바로 보낸다. 서버 수신 시각 기준 `stale-after`(3s) 동안 새 위치가 없으면 stale(좌표 유지), `unknown-after`(30s)면 unknown(좌표·구역 없음)으로 바꿔 한 번 더 보낸다. 위치를 받으면 장치 `lastSeenAt` 도 갱신해 센서 패널에 연결됨으로 보인다(DB 쓰기는 5초에 한 번). 수신 스레드가 하나라 위치마다 DB 를 묻지 않도록 태그 → 장치·병동·환자는 `lookup-cache-ttl`(60s) 동안 메모리에 두고, 환자–태그 연결은 `positioning.PatientLinkSync` 가 1초마다 추적 중인 태그 전부를 쿼리 하나로 다시 읽어 바뀐 태그만 캐시와 메모리 위치의 환자를 고치고 `position.updated` 를 한 번 더 보낸다(해제된 환자가 옛 태그 위치로 남지 않게. 반영은 최대 1초 늦는다). 브로커 클라이언트 ID 는 `client-id` 뒤에 기동마다 무작위 접미어가 붙는다. 감시 공백(POS-07, `positioning.MonitoringMonitor`)은 메모리에 명단이 있는 병동(누가 조회한 병동)의 입원 환자마다 1초에 한 번 다시 판단한다: 메모리 위치가 있고 unknown 이 아니면 감시 중(stale 포함), unknown 이면 감시 안 됨 `position_unknown`, 위치가 한 번도 없으면 태그 연결을 DB 에 물어 있으면 `position_unknown`·없으면 `tag_unlinked`(태그 안 단 환자마다 매초 쿼리 2개. 환자가 많아지면 IN 쿼리로 묶는다). 지난번과 달라진 환자만 `monitoring.changed`(`emrPatientId`, `status` monitoring/not_monitoring, `reason`, `since`)로 보내고, 처음 보는 감시 중 환자와 퇴원은 보내지 않는다. 전동은 감시 안 됨인 환자만 새 병동에 한 번 더 보낸다. 늦게 연 대시보드는 스냅샷(API-04)이 `MonitoringStates.byWard` 를 넣기 전까지 그 전에 바뀐 감시 안 됨을 받지 못한다. 마지막 상태(`MonitoringStates`)는 API-07 `monitoring` 과 스냅샷이 읽는다. 위치 팀 없이 넣어 보려면 `POST /api/internal/dev/positions`(API-09, `X-Service-Key` REPLAY 키, `nightingale.dev.enabled=true` 일 때만). 본문은 같은 6.2 형식 한 건 또는 배열이고 같은 수신 처리를 거쳐 `replay: true` 로 나간다. 응답 200 에 건별 결과(`PUBLISHED` / `STORED` / `DROPPED_NOT_PATIENT_TAG` / `DROPPED_UNKNOWN_DEVICE` / `DROPPED_NO_WARD` / `DROPPED_OUT_OF_ORDER` / `FAILED`. 모양은 미리 검증해 400 으로 거절하므로 `DROPPED_MALFORMED` 는 안 나옴). 배열은 한 번에 1000건까지 |
| 낙상 AI | `nightingale.fall.ai-base-url` (`FALL_AI_BASE_URL`) | 추론 서버 주소(`POST {주소}/v1/score`). 비우면(기본) 가속도는 저장만 하고 판정하지 않는다. 창·간격·연속·묶기 값은 `nightingale.fall.*` |

## 이상행동 설정

위험 구역(`approach`), 보행 속도 저하(`behavior`), 이동 경로 이상(`route`)의 설정은 `application.yaml` 에 없고 각 패키지의 `*Properties` 에 기본값으로 있다. 바꿀 때는 환경 변수로 넣는다(예: `nightingale.route.llm-enabled` → `NIGHTINGALE_ROUTE_LLMENABLED`). 서버에서는 `../infra/compose.yaml` 의 backend `environment` 에 그 변수를 추가해야 컨테이너에 전달된다.

| 설정 | 항목(기본값) | 메모 |
|---|---|---|
| `nightingale.approach.*` (`ApproachProperties`) | `enabled`(true), `restricted-zone-ids`(staff-only), `restricted-zone-kinds`(exit), `dwell-seconds`(2), `rearm-seconds`(30), `layout-cache-ttl`(60s) | 위험 구역 접근·진입 경보. 반경(접근)이나 구역(진입) 안에 2초 이어져야 경보, 벗어난 뒤 30초가 지나야 같은 태그에 다시 경보. 접근 반경(m)은 여기 없고 병동 배치의 관리자 설정 `settings.approachRadiusM`(기본 3.0)을 쓴다 |
| `nightingale.behavior.*` (`BehaviorProperties`) | `enabled`(true), `daily-cron`(매일 02:00), `zone`(Asia/Seoul), `position-log-retention`(30d), `include-replay`(false), `sudden-drop-k`(2.5), `baseline-days`(14), `min-baseline-days`(7) | 보행 속도 저하. `enabled=false` 면 위치 이력을 쌓지 않고 02:00 판정도 돌지 않는다. 누적 0.05·0.10 m/s 와 절대 0.8 m/s 는 선행 연구 값이라 코드 상수(`BaselineEvaluator`)로 두고, 직선 부분을 자르는 값(2.4 m, 직진도 0.9, 유효 위치 비율 0.8, 하루 5개)은 `MobilityAggregator` 상수다 |
| `nightingale.route.*` (`RouteProperties`) | `enabled`(true), `llm-enabled`(true), `votes`(3), `image-enabled`(true), `max-llm-trips-per-day`(20), `max-judgments-per-scan`(3), `history-days`(14), `min-history-days`(3), `scan-interval`(10s), `judge-lookback`(24h), `settle`(15s), `gap-split`(5s), `cell-size-m`(1.0), `min-trip-length-m`(3.0), `min-trip-points`(4), `include-replay`(true) | 이동 경로 이상. 평소와 같은 이동은 코드가 거르고, 나머지만 GMS 에 지도 그림(PNG)과 격자 경로를 보내 한 이동에 최대 3번 묻는다(과반이 "다르다"여야 different). 태그 하나에 하루 20개 이동까지만 GMS 로 판정한다(비용 상한). `llm-enabled=false` 면 GMS 를 부르지 않고 그 이동은 skipped 로 남는다. GMS 가 그림을 거절하면 그 뒤로는 글만 보낸다 |

- 도는 시점: `approach` 는 1초마다, `behavior` 는 위치 이력 저장을 1초마다·집계와 판정을 매일 02:00 에 전날분으로, `route` 는 10초마다 돈다. `route` 는 GMS 응답을 기다리는 동안 다른 주기 작업을 막지 않도록 전용 스레드에서 돈다(`RouteScanner`).
- 조회 API: `GET /api/patients/{id}/mobility?days=14`(하루 지표와 판정), `GET /api/patients/{id}/routes?days=1&onlyDifferent=false`(이동과 판정), `GET /api/patients/{id}/routes/{tripId}/map`(지도 그림 PNG), `POST /api/patients/{id}/routes/{tripId}/label`(간호사 평가).
- 테이블: V16 `position_log`(위치 이력, 30일)·`daily_mobility`(하루 지표)·`behavior_finding`(판정), V18 `route_trip`(이동 한 번, 경로 포함)·`route_judgment`(판정). 위험 구역 경보는 따로 테이블을 두지 않고 `safety` 의 경보로 남는다.
- 시연 입구(`nightingale.dev.enabled=true`, `X-Service-Key` REPLAY 키): `POST /api/internal/dev/behavior/daily-mobility`(하루 지표를 과거 날짜에 넣기), `/scenario`(정상 n일 + 하락 시나리오를 넣고 판정), `/run?day=`(02:00 작업을 그 날짜로 지금 실행). 경로 판정 시연 데이터는 [tools/route_demo](tools/route_demo/README.md) 의 SQL 로 넣는다.

## 테스트

```bash
./gradlew test
```

- 통합 테스트는 `@SpringBootTest` 를 직접 붙이지 않고 `AbstractIntegrationTest` 를 상속한다. 운영 보안(permit-all=false)을 확인하는 테스트는 `AbstractProductionSecurityTest` 를 상속한다. PostgreSQL 컨테이너가 자동으로 뜨고 Flyway 가 적용된다.
- Spring 은 설정(properties·`@Import`·`@MockitoBean`·`@MockitoSpyBean`)이 같은 테스트끼리만 컨텍스트를 같이 쓰고, 다르면 컨텍스트와 PostgreSQL 을 새로 띄운다(약 3초). 테스트에서 mock·spy 를 따로 선언하지 말고 기반 클래스의 필드를 쓰고, 새로 필요하면 기반 클래스에 더한다. 지금 따로 뜨는 것은 설정이 다른 `AudioUploadApiTest`, `UwbDebugRelayTest`, `WardSocketHandlerTest` 뿐이다.
- 같은 컨텍스트의 테스트는 DB 를 같이 쓴다. 테스트가 만든 행은 고유한 접두사로 만들고 지우며, 개수를 셀 때는 그 테스트가 만든 것만 센다.
- Docker 가 꺼져 있으면 DB 테스트가 실패한다. 순수 단위 테스트는 `@SpringBootTest` 없이 작성한다.
- 빌드 캐시가 켜져 있다(`gradle.properties`). 코드가 그대로면 테스트를 다시 돌리지 않으니, 강제로 다시 돌릴 때는 `./gradlew test --rerun` 을 쓴다.
- 들어 있는 테스트: 컨텍스트 기동(`NightingaleApplicationTests`), 헬스·OpenAPI(`HealthEndpointTest`), WebSocket 브로드캐스트·동시 전송 순서(`WardSocketHandlerTest`), 멈춘 연결 격리(`WardSocketHandlerSlowClientTest`, Docker 불필요), 실시간 연결 토큰 확인(`WardSocketAuthTest`), 토큰 만료 시 끊기(`WardSubscriberExpiryTest`, Docker 불필요), 낙상 가속도 수신·중복·ACK(`SensorBatchApiTest`), 수신부터 경보까지(`FallPipelineIntegrationTest`, AI 는 가짜), 낙상 판정 버퍼·연속 판정·묶기(`fall.detect` 아래, Docker 불필요), 장치 등록·목록(`DeviceApiTest`), 연결 상태 알림(`DeviceStatusMonitorTest`), 환자–태그 연결·해제(`PatientLinkApiTest`), EMR 명단 캐시·장애 시 마지막 명단·다시 읽기 비교와 patient.changed(`EmrPatientServiceTest`, Docker 불필요), 갱신 스케줄러 주기·정지(`EmrRosterRefresherTest`, Docker 불필요), 환자 한 명 조회(`PatientApiTest`), EMR 명단 즉시 다시 읽기 API-11(`DevEmrRefreshApiTest`), 가짜 위치 입구 API-09·건별 결과·모양 검사(`DevPositionApiTest`), 위치 수신·환자 연결·전송 간격·버리는 규칙·재생↔실제 전환·동시 수신(`PositionIngestServiceTest`), DB 장애 때 배열의 나머지 처리·조회 캐시·연결 동기화·수신 기록 간격(`PositionIngestServiceFailureTest`, Docker 불필요), 연결 동기화 스케줄러(`PatientLinkSyncTest`, Docker 불필요), 3초 stale·30초 unknown·병동별·전송 실패(`PositionStateMonitorTest`, Docker 불필요), 감시 공백 판단·바뀐 것만 전송·위치 없는 환자만 DB 조회·퇴원·전동·전송 실패 재시도(`MonitoringMonitorTest`, Docker 불필요), `monitoring.changed` 값이 웹과 같은 소문자인지(`MonitoringChangedTest`, Docker 불필요), 메시지 JSON 읽기·모양 검사(`PositionReportTest`, Docker 불필요), 태그별 마지막 위치 메모리(`LivePositionsTest`, Docker 불필요), Mosquitto 구독·한 건과 배열·깨진 메시지·대량 배열·처리 오류 뒤 계속 수신(`MqttPositionSubscriberTest`, Testcontainers Mosquitto), 브로커 없이 기동·브로커 재시작 재구독·아이디 비밀번호·종료 때 재시도 중단(`MqttPositionSubscriberResilienceTest`, 느림).
- 패턴 표시 테스트: 카드 문구 자릿수·회복(`PatternSummaryTest`), 환자·항목별 덮어쓰기·병동별 정렬·회복은 받은 날만(`PatternStatesTest`), 환자 병동으로 전송·버리는 규칙·저장 뒤 전송·전송 실패(`PatternServiceTest`), 위험 구역 접근·예전 패턴 경보의 웹 kind·근거 문구(`SafetyEventPayloadTest`), 소문자 값·날짜 형식(`PatternFindingJsonTest`) 은 Docker 불필요. 개발용 입구 건별 결과·change 여도 경보 없음·모양 검사·스냅샷 patterns(`DevPatternApiTest`), 판정 모듈 시연 시나리오 → 카드·경보 없음(`BehaviorJudgmentListenerTest`).
- 이상행동 테스트(`RouteIntegrationTest` 만 DB 필요, 나머지는 Docker 불필요): 위치 이력 저장 규칙(`PositionLogWriterTest`), 하루 집계의 속도·거리 정확도·정지 지터·직선 부분 자르기·2.4 m·5개 조건(`MobilityAggregatorTest`), 기준선 학습 중·급변·누적·변화점·복귀(`BaselineEvaluatorTest`), 위험 구역까지 거리·구역 안 판정(`RestrictedGeometryTest`), 2초 연속·재경보·태그별 독립(`ApproachTrackerTest`), 접근과 진입을 따로 세기·재경보 30초(`ApproachMonitorTest`), 이동 자르기·격자 경로·되돌아옴 세기(`TripSegmenterTest`), 시연 데이터로 위치 → 이동 → 사실 계산 → GMS 입력·지도 그림(`RoutePipelineTest`), GMS 응답 다수결·근거 없는 답 버리기·진단 단어 버리기·그림 거절 시 글만 다시 보내기(`GmsRouteJudgeTest`), 시연 SQL 만들기(`RouteDemoSeedWriterTest`), 스캐너 → 이동·판정 저장과 조회·지도·평가 API(`RouteIntegrationTest`, GMS 는 가짜). 실제 GMS 를 부르는 `GmsRouteSmokeTest` 는 환경 변수 `GMS_SMOKE=true` 일 때만 돈다.
- 차팅 알림·미처리 목록 테스트: 초안 저장 뒤 병동 알림·병동별 실패 격리·EMR 장애(`DraftGenerationIntegrationTest`), 저장 실패·경쟁 패배 시 알림 없음(`DraftGenerationServiceTest`, Docker 불필요), 트랜잭션 안에서는 커밋 뒤 전송(`DraftReadyNotifierTest`, Docker 불필요), 미처리 목록 종류·병동 기준·구술 환자 선택·권한(`PendingApiTest`, `PendingProductionSecurityTest`).
- 차팅 생성 회수·재생성(#594): `DraftGenerationQueue`가 대기·실행 중 접수를 중복 제거하고, `DraftGenerationRecovery`가 전용 스레드에서 누락 접수와 예약된 빈 초안을 예정 시각 순으로 큐에 넣는다. 설정은 `nightingale.charting.draft-generation.recovery.*`(60초 간격, 2분 유예·선점, 최근 24시간, 회차당 20건, 누락 실행 상한 5회)와 `regeneration.*`(결과 반영 상한 3회, 기본 지연 1분 × attempt). 누락 실행 횟수·선점 만료 시각은 DB에 남아 재시작해도 상한을 유지한다. 큐 거절은 횟수를 소비하지 않으며, 상한 도달 건은 LIMIT 전에 제외한다. 유예·선점 시간은 GMS 전체 요청 제한시간보다 길게 둔다.
- AI 참고본과 간호사 작성본은 분리한다. `draft_field.initial_value/initial_source`는 읽기 전용 AI 참고본(`aiFields`), `value/source`는 간호사 작성본(`fields`)이다. 처음에는 간호사 작성본을 빈칸으로 두며 GMS 결과를 자동 복사하지 않는다. 필드 편집·환자 교정·확정은 간호사 `version`, AI 결과는 독립된 `generation_revision`으로 관리한다. 재생성은 DRAFT·환자 지정·AI 참고본이 비어 있는 재시도 가능 결과에만 적용하며 간호사 작성 여부는 조건에 넣지 않는다. 결과·AI 값·근거·revision을 함께 바꾸되 간호사 작성값·version은 건드리지 않는다. 저장 실패는 함께 롤백한다.
- 환자 미정은 생성 시도 0회다. 환자가 실제로 바뀌면 간호사 본문을 보존하고 이전 AI 참고본·근거를 비운 뒤 AI revision을 올리고 attempt를 0으로 초기화한다. 기존 outcome NULL 행도 SKIPPED_NO_MATCH로 바꾸어 새 환자 기준으로 생성한다. 같은 환자 재선택은 예약 시각·시도 횟수·AI revision을 유지한다. 환자 지정과 예약은 같은 트랜잭션이며 이전 환자 응답은 revision으로 거부한다. 실행 중 들어온 새 예약은 정상 작업 종료 후 DB에서 due를 확인해 바로 후속 제출한다. backoff·상한·성공 완료 건은 다시 제출하지 않고, 저장 장애는 즉시 반복하지 않고 회수에 맡긴다. V11은 기존 미확정 자동 입력(LLM 등)을 참고본으로 옮겨 오른쪽을 비우고, 간호사 작성 내용·확정 본문은 보존한다.
- 상세·환자별 목록의 `generationState`는 AI 상태(`READY / WAITING_PATIENT / GENERATING / FAILED`)다. 간호사 본문이 있어도 AI 실패가 READY가 되지 않는다. 웹·앱은 `charting.draft.ready` 수신 시 참고본을 다시 읽되 작성 중인 오른쪽 입력은 보존한다(화면 연동은 별도). 확정·복사·EMR 전송은 간호사 `value`만 사용한다. 회수 범위·상한을 벗어난 누락은 운영 로그로 확인한다. 회수·독립된 AI/간호사 수정·AI만 있는 초안의 확정 거부·간호사 본문만 EMR로 전송·환자 변경·롤백은 `DraftRegenerationIntegrationTest`, 큐·회수 반복은 `DraftGenerationListenerTest`·`DraftGenerationRecoveryTest`, AI 상태는 `GenerationStateTest`가 검증한다.
- EMR 전송 관련 테스트: 확정 초안 자동 전송의 선점·attempt fencing·불명 이력·회수·상한·연결 거부 재시도·다시 보내기(`DraftSendIntegrationTest`), Mock EMR 간호기록 응답·예외 분류(`MockEmrNursingRecordClientTest`, Docker 불필요).
- 환자 EMR 간호기록 목록(`GET /api/patients/{id}/nursing-records`) 테스트: Mock EMR 목록 읽기·모르는 환자·장애(`MockEmrNursingRecordReaderTest`, Docker 불필요), 양식 표시 이름·작성자 이름·우리 양식이 아닌 기록·404·503(`EmrNursingRecordApiTest`), 운영 보안에서 로그인 필요(`EmrNursingRecordProductionSecurityTest`).

## 아직 없는 것

| 항목 | 언제 |
|---|---|
| 역할별 권한, REST API 의 병동 권한 확인 | 로그인·WebSocket 토큰 확인(COM-02)은 있음. 간호사 폰 장비 ID 는 `nightingale.nurse.phone-devices` 설정(device 테이블 전까지) |
| `SEND_UNKNOWN` 알림 수신 | 확정 초안의 EMR 자동 전송(`charting.send`, S15P31C101-332)과 간호사 다시 보내기(`POST /api/drafts/{id}/resend`)는 있음. `DraftSendUnknownEvent` 를 받을 대상(해당 간호사 / 병동 관리자)이 정해지면 붙인다 |
| 도메인 테이블(V2~) 과 엔티티 | 각 기능 브랜치 |
| STT 연동 | 차팅 계획서대로 서비스 선정 후 |
| 경로 판정 화면(웹·앱) | 지금은 조회 API(`GET /api/patients/{id}/routes`)까지 있다. 화면이 정해지면 붙인다 |
| 활동 범위(총 이동 거리·활동 반경) 판정 | 하루 집계에는 들어 있고 판정은 꺼 두었다. 켤 때는 위치가 있는 시간 조건을 다시 넣는다(측정 누락을 활동 감소로 읽지 않게) |
| Redis | 서버 인스턴스를 늘리거나 큐가 필요해질 때 |
