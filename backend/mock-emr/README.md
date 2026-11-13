# mock-emr

시연용 가짜 EMR. 우리 서버(NightinGALE)가 HTTP 로만 부르는 '남의 병원 시스템' 역할이다. 직원 계정 확인, 입원 환자 명단과 수정, 간호기록 받기를 하고, 명단·환자 화면이 있다.

- 고친 환자 정보와 받은 간호기록은 H2 에 남는다. compose 로 띄우면 볼륨에 두므로 이미지를 다시 빌드해도 그대로다(아래 "저장"). 처음 상태로 돌리는 화면 버튼은 없다. 초기화 API(`POST /admin/reset`)를 직접 부른다(아래 "저장").
- 우리 서버의 DB·ERD 와 섞지 않는다. 공유하는 것은 HTTP 뿐이다.
- 내부망 전용이라 인증이 없다. 간호기록 저장(MEMR-05)만 `X-API-KEY` 를 받는다(아래 "간호기록 키"). 서버에서는 Nginx 가 비밀번호를 걸어 `https://server.example.com/mock-emr/` 로 연다(`infra/README.md` 「Mock EMR 화면」).
- 화면(`static/`)의 주소는 상대 경로로 쓴다. 서버에서는 `/mock-emr/` 아래에서 열리므로 `/api/...` 처럼 `/` 로 시작하면 같은 도메인의 우리 백엔드로 간다. API 는 `app.js` 의 `BASE` 를 붙여 부른다.

| 항목 | 값 |
|---|---|
| 기술 | Java 21, Spring Boot 4.1.2, Gradle 9 (backend 와 같은 버전) |
| 포트 | 8091 (`SERVER_PORT` 로 바꿈) |
| 화면 | http://localhost:8091 (입원 환자 명단), http://localhost:8091/patients/P-0003 (환자 정보·간호기록) |
| API 문서 | http://localhost:8091/swagger-ui.html (간호기록 저장은 오른쪽 위 Authorize 에 키를 넣는다) |
| 서버 | https://server.example.com/mock-emr/ (화면), `.../mock-emr/swagger-ui.html` (API 문서). 아이디 `team`, 비밀번호는 팀 채널 |
| 명세 | 노션 API 페이지의 "Mock EMR API". 간호기록 형식과 오류 응답은 이 README 가 기준이다 |

## 실행

backend 의 `./gradlew bootRun` 이 compose 로 같이 띄우므로 보통은 따로 실행할 필요가 없다. Mock EMR 만 고칠 때:

```bash
cd backend/mock-emr
./gradlew bootRun                    # http://localhost:8091
./gradlew spotlessApply build        # 포맷 + 테스트 + jar. 커밋 전에 실행
```

Docker 로:

```bash
cd backend
docker compose up -d mock-emr                  # 이미지가 없으면 빌드 후 기동
docker compose up -d --build mock-emr          # 코드를 바꾼 뒤 다시 빌드. 고친 값과 받은 기록은 남는다
```

주의: compose 컨테이너가 하나라도 떠 있으면 backend `bootRun` 은 compose 자동 기동을 건너뛴다. mock-emr 만 띄워 둔 채 backend 를 켜면 postgres 가 없어 `localhost:5432` 연결 오류가 난다. 그럴 땐 `docker compose up -d` 로 전부 띄운 뒤 다시 켠다.

backend 폴더를 IDE 로 열면 `mock-emr` 는 안쪽의 별도 Gradle 프로젝트라 자동으로 잡히지 않는다. `backend/mock-emr` 를 따로 열거나 Gradle 창에서 프로젝트로 추가한다.

## API

| ID | 메서드 | 경로 | 설명 |
|---|---|---|---|
| MEMR-01 | POST | `/api/auth/verify` | 아이디·비밀번호 확인 → 직원 정보. 토큰은 만들지 않는다 |
| MEMR-02 | GET | `/api/patients?wardId=ward-3` | 입원 환자 명단. 퇴원 환자 제외, 병실·침상 순. 모르는 병동은 빈 배열 |
| MEMR-03 | GET | `/api/patients/{emrPatientId}` | 환자 한 명. 퇴원 환자도 준다. 응답에 `wardId` 가 있어 받는 서버가 병동 명단 캐시에 넣을 수 있다 |
| MEMR-04 | PATCH | `/api/patients/{emrPatientId}` | 병실·침상·낙상 고위험·입원 상태 중 보낸 값만 바꾼다. 실제로 바뀐 값이 있을 때만 `updatedAt` 이 바뀐다 |
| MEMR-05 | POST | `/emr/nursing-records` | 간호기록 저장(확정 기록 받기). 헤더 `X-API-KEY`. 처음 받은 `externalId` 면 201, 다시 받으면 저장하지 않고 200. 다른 환자로 다시 오면 409 |
| MEMR-06 | GET | `/emr/nursing-records?emrPatientId=P-0003` | 환자별 간호기록 목록. 간호 일시 최신순. 키 필요 없음. 받은 기록과 시드 기록(`source` `EMR`)이 함께 나온다. NightinGALE 서버가 대시보드용으로 읽는다 |
| MEMR-07 | GET | `/health` | `{"status":"UP"}` |
| MEMR-08 | GET | `/api/staff?wardId=ward-3` | 병동 직원 명단(직원 ID 순). 비밀번호·loginId 는 넣지 않는다. 모르는 병동은 빈 배열 |
| 초기화 | POST | `/admin/reset` | 받은 간호기록을 지우고 환자를 시드 값으로 되돌린 뒤 간호기록 시드를 지금 기준 시각으로 다시 넣는다. 기록 ID 번호는 처음으로 돌아가지 않고 이어진다. 명세에 없는 Mock EMR 전용 |
| 화면 | GET | `/` | 입원 환자 명단. 줄마다 병실·침상·낙상 고위험·입원 상태를 고쳐 저장(MEMR-04). 바뀐 칸만 보낸다. 초기화 버튼은 없다(시연 중에 눌려 기록이 지워지지 않게) |
| 화면 | GET | `/patients/{emrPatientId}` | 환자 정보, 수정(바뀐 칸만 보낸다), 간호기록(받은 기록과 시드 기록, 5초마다 새로 불러옴) |

```bash
curl -X POST localhost:8091/api/auth/verify -H "Content-Type: application/json" -d '{"loginId":"nurse01","password":"demo1234"}'
curl "localhost:8091/api/patients?wardId=ward-3"
curl "localhost:8091/api/staff?wardId=ward-3"
curl localhost:8091/api/patients/P-0003
curl -X PATCH localhost:8091/api/patients/P-0003 -H "Content-Type: application/json" -d '{"bedNo":2,"fallHighRisk":true}'
curl -X POST localhost:8091/emr/nursing-records -H "X-API-KEY: local-mock-emr-api-key-change-me" -H "Content-Type: application/json" \
  -d '{"externalId":"DRAFT-1","emrPatientId":"P-0003","authorStaffId":"N-002","recordedAt":"2026-11-12T12:44:00Z","templateType":"FALL_FOLLOWUP","fields":[{"key":"focus","value":"낙상"}],"source":"NIGHTINGALE"}'
curl "localhost:8091/emr/nursing-records?emrPatientId=P-0003"
curl localhost:8091/health
curl -X POST localhost:8091/admin/reset
```

오류는 ProblemDetail + `code` 이다. `detail` 에 무엇이 틀렸는지 한국어로 적는다.

| 경우 | 상태 | code | detail 예 |
|---|---|---|---|
| 아이디·비밀번호 틀림 | 401 | `LOGIN_FAILED` | 아이디 또는 비밀번호가 틀렸습니다. |
| 간호기록 저장에 키가 없거나 틀림 | 401 | `API_KEY_INVALID` | X-API-KEY 가 없거나 틀렸습니다. |
| 본문이 없거나 JSON 이 아님, 모르는 `status`·`templateType` 값 | 400 | `VALIDATION_FAILED` | 요청 본문이 비었거나 JSON 형식이 아닙니다. |
| `loginId`·`password` 가 비었음 | 400 | `VALIDATION_FAILED` | password 를 입력하세요. |
| 명단에 `wardId` 없음 / 빈 값(`wardId=`) | 400 | `VALIDATION_FAILED` | wardId 파라미터가 필요합니다. / wardId 를 입력하세요. |
| 환자 수정에 바꿀 값이 없음(모르는 필드 이름만 보낸 경우 포함) | 400 | `VALIDATION_FAILED` | 바꿀 항목을 하나 이상 보내세요. |
| 환자 수정 값이 틀림 | 400 | `VALIDATION_FAILED` | bedNo 는 1 이상이어야 합니다. roomName 을 입력하세요. |
| 간호기록 필수 값이 비었음 | 400 | `VALIDATION_FAILED` | externalId 를 입력하세요. fields 를 하나 이상 보내세요. |
| 없는 환자(MEMR-03~06) | 404 | `PATIENT_NOT_FOUND` | 환자를 찾을 수 없습니다: P-0099 |
| 간호기록 `externalId` 가 다른 환자 기록에 이미 쓰였음 | 409 | `EXTERNAL_ID_CONFLICT` | externalId DRAFT-1 는 다른 환자의 기록에 이미 쓰였습니다. |

간호기록 저장은 키를 본문보다 먼저 확인한다. 키가 없으면 본문이 틀렸어도 401 이다.

명세 예시의 `"type": "about:blank"` 는 응답에 없다. Spring 이 기본값이면 생략하고, RFC 9457 에서 type 이 없으면 about:blank 와 같은 뜻이다.

## 간호기록 형식 (MEMR-05)

우리 서버(차팅, 백엔드 2)가 확정한 기록을 보낸다. 칸(`fields`)은 차팅 초안의 칸(`DraftFieldDto`)과 같은 `{key, value}` 목록이고, 받은 순서대로 화면에 보인다.

```json
{
  "externalId": "DRAFT-3c4d5e6f-7a8b-4c9d-8e0f-1a2b3c4d5e6f",
  "emrPatientId": "P-0003",
  "authorStaffId": "N-002",
  "recordedAt": "2026-11-12T12:44:00Z",
  "templateType": "FALL_FOLLOWUP",
  "fields": [
    { "key": "focus", "value": "낙상" },
    { "key": "data", "value": "침상 옆 바닥에 앉아 있음" }
  ],
  "source": "NIGHTINGALE"
}
```

| 필드 | 필수 | 설명 |
|---|---|---|
| `externalId` | O | 보낸 쪽의 중복 방지 키. 다시 보낼 때도 같은 값. 이미 받은 값이면 내용이 달라도 저장하지 않고 처음 기록을 돌려준다. 다만 처음 기록과 환자가 다르면 409 |
| `emrPatientId` | O | EMR 환자 ID. 없는 환자면 404. 퇴원 환자도 받는다 |
| `authorStaffId` | O | 작성 간호사 EMR 직원 ID |
| `recordedAt` | O | 간호 일시(UTC) |
| `templateType` | O | `ROUNDING` / `FALL_FOLLOWUP` (차팅 양식 2종) |
| `fields` | O | 칸 목록. 1개 이상. `key` 는 비면 안 되고 `value` 는 빈 문자열이어도 된다 |
| `source` | O | 보낸 시스템. 예) `NIGHTINGALE` |

응답: 처음이면 `201`, 같은 `externalId` 를 다시 보내면 `200` 과 처음 기록의 값. 같은 `externalId` 를 다른 환자로 보내면 `409` `EXTERNAL_ID_CONFLICT`.

```json
{ "recordId": "EMR-REC-1001", "createdAt": "2026-11-12T12:45:10Z" }
```

`recordId` 는 받은 순서대로 `EMR-REC-1001` 부터 붙는 문자열이다. 다시 켜도, 초기화해도 이어서 붙고 같은 ID 를 다시 주지 않는다. NightinGALE 서버는 기록 ID 하나가 초안 하나에만 붙는다고 보고, 이미 다른 초안에 붙은 ID 가 오면 저장 여부를 알 수 없다(`SEND_UNKNOWN`, `DUPLICATE_RECORD_ID`)고 끝내기 때문이다. 예전에는 초기화하면 0001 부터 다시 붙어 이 일이 실제로 났다(S15P31C101-742). 간호기록 시드도 같은 번호를 받으므로, 시드가 들어간 뒤 받은 기록은 그다음 번호부터 붙는다.

## 저장

| 띄우는 방법 | 저장 위치 | 껐다 켜면 |
|---|---|---|
| compose (로컬 `backend/compose.yaml`, 서버 `infra/compose.yaml`) | 볼륨 `mock-emr-data` 안 `/data/mock-emr.mv.db` (H2 파일) | 남는다. 이미지를 다시 빌드해도 그대로다 |
| `./gradlew bootRun`, 테스트 | 메모리 DB | 사라진다 |

- 저장 위치는 `MOCK_EMR_DB_URL` 이다. Dockerfile 이 `/data` 파일로 정하고, 비어 있으면 메모리 DB 다.
- 표는 Flyway(`src/main/resources/db/migration`)로 만든다. 표를 바꾸려면 새 V 파일을 더한다. 이미 쓰인 V 파일을 고치면 볼륨에 남은 DB 와 맞지 않아 기동이 실패한다.
- 환자는 DB 가 비었을 때만 `patients.json` 에서 넣는다. 직원 계정은 바꾸는 API 가 없어서 켤 때마다 `staff.json` 을 메모리에 올린다.
- 간호기록 시드(`nursing-records.json`)는 켤 때 아직 없는 기록(`externalId` 기준)만 넣는다. 받은 기록은 그대로 두므로, 서버에 배포만 해도 시드가 보인다. 이미 들어간 시드는 시각·내용을 바꾸지 않는다.
- 처음 상태로: 화면 버튼은 없다(시연 중에 눌려 간호기록이 지워지지 않게). 로컬은 `curl -X POST localhost:8091/admin/reset`, 서버는 서버 안에서 `curl -X POST 127.0.0.1:8091/admin/reset` 을 부르거나 Swagger(`https://server.example.com/mock-emr/swagger-ui.html`, 비밀번호)에서 `POST /admin/reset` 을 실행한다. 받은 간호기록이 모두 지워지고 되돌릴 수 없다.

## 간호기록 키

| 쪽 | 설정 | 로컬 기본값 |
|---|---|---|
| mock-emr (확인) | `mock-emr.api-key` (`MOCK_EMR_API_KEY`) | `local-mock-emr-api-key-change-me` |
| backend (보냄) | `nightingale.emr.mock-api-key` (`MOCK_EMR_API_KEY`) | 같은 값 (`application-local.yaml`) |

두 값이 같아야 한다. 로컬은 두 기본값이 같으니 그대로 두면 된다. 키를 바꿀 때는 두 곳에 같은 값을 넣는다.

- mock-emr: compose 로 띄우면 `backend/.env` 의 `MOCK_EMR_API_KEY` 를 compose 가 넘겨 준다
- backend: 실행 환경 변수 `MOCK_EMR_API_KEY` (IDE 실행 설정이나 셸). bootRun·IDE 로 띄운 backend 는 `.env` 를 읽지 않는다

운영 서버 설정(`infra/compose.yaml`, 서버 `.env`)에는 아직 넣지 않았다. 간호기록을 보내는 기능을 서버에 올릴 때 추가한다. 키 설정이 비어 있으면 저장 요청을 모두 거절한다.

## 시드

`src/main/resources/seed/`. 이름은 가명이다. 비밀번호 `demo1234` 는 시연용 가짜 값이다.

| emrPatientId | 이름 | 병동 | 병실·침상 | 낙상 고위험 | 상태 |
|---|---|---|---|---|---|
| P-0001 | 김OO | ward-3 | 221호 2번 | O | 입원 |
| P-0002 | 박OO | ward-3 | 221호 1번 | O | 입원 |
| P-0003 | 이OO | ward-3 | 222호 1번 | X | 입원 (실물 태그 `patient-tag-01` 환자) |
| P-0004 | 최OO | ward-3 | 222호 2번 | X | 입원 |
| P-0005 | 정OO | ward-3 | 306호 2번 | O | 퇴원 (명단 제외 확인용) |
| P-0006 | 한OO | ward-2 | 201호 1번 | X | 입원 (병동 필터 확인용) |

| staffId | loginId | 이름 | 역할 | 병동 |
|---|---|---|---|---|
| N-001 | nurse01 | 간호사 A | NURSE | ward-3 |
| N-002 | nurse02 | 간호사 B | NURSE | ward-3 |
| N-003 | head01 | 수간호사 | HEAD_NURSE | ward-3 |

우리 서버의 환자–태그 연결(`P-0003` ↔ `patient-tag-01`)과 폰 장비(`nurse1` ↔ `N-001`)가 이 ID 를 쓴다. 바꾸면 같이 바꾼다.

### 간호기록 시드 (`nursing-records.json`)

병동에서 EMR 에 직접 쓴 지난 기록 역할이다. 출처(`source`)는 `EMR` 이라 NightinGALE 이 보낸 기록(`NIGHTINGALE`)과 구분된다. 칸은 서버 차팅 양식과 같은 FDAR(`focus`·`data`·`action`·`response`) 순서다.

| 환자 | 건수 | 내용 |
|---|---|---|
| P-0001 김OO (알츠하이머) | 4 | 낙상 위험 평가, 야간 배회, 식사량 저하, 불안 |
| P-0002 박OO (뇌경색) | 4 | 지난 낙상 후 관찰(`FALL_FOLLOWUP`), 편마비 보행, 사레, 피부 발적 |
| P-0003 이OO (혈관성 치매) | 4 | 지남력 저하, 수면 장애, 식사량 저하, 활동 |
| P-0004 최OO (고관절 수술 후) | 4 | 통증, 수술 부위 상처, 보행 훈련, 배뇨 |

퇴원(P-0005)·2병동(P-0006) 환자는 기록이 없다. 2병동에는 직원이 없어 작성자를 둘 수 없다.

- 시각은 날짜를 고정하지 않고 `daysAgo`(넣는 날 기준 며칠 전, 1 이상) + `time`(한국 시간)으로 적는다. 시연 날짜와 상관없이 최근 1~3일 기록으로 보이게 하려는 것이다. 시연 전에 초기화(`POST /admin/reset`)를 부르면 그때 기준으로 다시 만든다. 받은 시각(`createdAt`)은 간호 일시와 같다.
- `externalId` 는 `SEED-` 로 시작한다. NightinGALE 이 보내는 `DRAFT-` 와 겹치지 않는다.
- 기록의 환자는 입원 환자, 작성자는 그 병동 직원이어야 한다. 칸 길이는 서버 제한(focus 40자, 나머지 1000자)을 넘지 않는다. `SeedValidationTest` 가 확인한다.
- externalId 가 겹치거나 값이 빠졌거나 `daysAgo` 가 0 이하면 기동이 실패한다. DB 에 없는 환자의 기록은 건너뛴다(로그 경고).

시연 명단을 바꾸려면 파일을 고치거나, 다른 파일을 환경 변수로 지정한다. 환자 ID·loginId 가 겹치면 기동이 실패한다. 환자 시드는 DB 가 비었을 때만 들어가므로, 이미 띄운 적이 있으면 초기화(`POST /admin/reset`)를 불러야 고친 시드가 들어간다.

```bash
MOCK_EMR_SEED_PATIENTS=file:/path/patients.json MOCK_EMR_SEED_STAFF=file:/path/staff.json MOCK_EMR_SEED_NURSING_RECORDS=file:/path/nursing-records.json ./gradlew bootRun
```

테스트는 간호기록 시드 없이 뜬다(`src/test/resources/config/application.yaml`). 받은 기록의 개수·번호를 보는 테스트가 시드에 흔들리지 않게 하려는 것이다. 시드는 `NursingRecordSeedTest`·`PersistenceTest` 가 켜서 확인한다.

## 구조

```
src/main/java/com/ssafy/nightingale/mockemr/
├── MockEmrApplication.java
├── common/   config(MockEmrProperties: mock-emr.*, OpenAPI, WebConfig), error(ErrorCode, MockEmrException, ApiExceptionHandler),
│             security(ApiKeyInterceptor: 간호기록 저장 키 확인), seed(SeedLoader: 시드 읽기·중복 검사)
├── staff/    POST /api/auth/verify, GET /api/staff
├── patient/  GET /api/patients, GET·PATCH /api/patients/{id}
├── nursing/  POST·GET /emr/nursing-records, 간호기록 시드(NursingRecordSeed: 읽기·검사, NursingRecordSeeder: 켤 때·초기화 때 넣기)
├── reset/    POST /admin/reset (처음 상태로)
└── page/     화면 주소(/patients/{id} → patient.html)
src/main/resources/db/migration/   H2 표(Flyway)
src/main/resources/static/   화면(index.html 명단, patient.html 환자, app.js, app.css). API 를 불러 그린다
```

backend 와 같은 규칙(backend/README.md "규칙")을 따른다. 도메인 패키지 안에 `controller`, `service`, `repository`, `domain`, `dto`. 저장소는 인터페이스와 구현으로 나눈다. 환자·간호기록은 H2 구현(`JdbcPatientRepository`, `JdbcNursingRecordRepository`), 직원은 메모리 구현(`InMemoryStaffRepository`)이다.
