# mock-emr

시연용 가짜 EMR. 우리 서버(NightinGALE)가 HTTP 로만 부르는 '남의 병원 시스템' 역할이다. 직원 계정 확인, 입원 환자 명단과 수정, 간호기록 받기를 하고, 명단·환자 화면이 있다.

- DB 가 없다. 기동할 때 시드 JSON(`patients.json`, `staff.json`)을 메모리에 올리고, 재시작하면 처음 상태로 돌아간다(리허설 때 재시작 = 초기화). 화면에서 고친 값과 받은 간호기록도 함께 사라진다.
- 우리 서버의 DB·ERD 와 섞지 않는다. 공유하는 것은 HTTP 뿐이다.
- 내부망 전용이라 인증이 없다. 간호기록 저장(MEMR-05)만 `X-API-KEY` 를 받는다(아래 "간호기록 키").

| 항목 | 값 |
|---|---|
| 기술 | Java 21, Spring Boot 4.1.2, Gradle 9 (backend 와 같은 버전) |
| 포트 | 8091 (`SERVER_PORT` 로 바꿈) |
| 화면 | http://localhost:8091 (입원 환자 명단), http://localhost:8091/patients/P-0003 (환자 정보·받은 간호기록) |
| API 문서 | http://localhost:8091/swagger-ui.html (간호기록 저장은 오른쪽 위 Authorize 에 키를 넣는다) |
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
docker compose up -d --build mock-emr          # 코드를 바꾼 뒤 다시 빌드
```

주의: compose 컨테이너가 하나라도 떠 있으면 backend `bootRun` 은 compose 자동 기동을 건너뛴다. mock-emr 만 띄워 둔 채 backend 를 켜면 postgres 가 없어 `localhost:5432` 연결 오류가 난다. 그럴 땐 `docker compose up -d` 로 전부 띄운 뒤 다시 켠다.

backend 폴더를 IDE 로 열면 `mock-emr` 는 안쪽의 별도 Gradle 프로젝트라 자동으로 잡히지 않는다. `backend/mock-emr` 를 따로 열거나 Gradle 창에서 프로젝트로 추가한다.

## API

| ID | 메서드 | 경로 | 설명 |
|---|---|---|---|
| MEMR-01 | POST | `/api/auth/verify` | 아이디·비밀번호 확인 → 직원 정보. 토큰은 만들지 않는다 |
| MEMR-02 | GET | `/api/patients?wardId=ward-3` | 입원 환자 명단. 퇴원 환자 제외, 병실·침상 순. 모르는 병동은 빈 배열 |
| MEMR-03 | GET | `/api/patients/{emrPatientId}` | 환자 한 명. 퇴원 환자도 준다 |
| MEMR-04 | PATCH | `/api/patients/{emrPatientId}` | 병실·침상·낙상 고위험·입원 상태 중 보낸 값만 바꾼다. 실제로 바뀐 값이 있을 때만 `updatedAt` 이 바뀐다 |
| MEMR-05 | POST | `/emr/nursing-records` | 간호기록 저장(확정 기록 받기). 헤더 `X-API-KEY`. 처음 받은 `externalId` 면 201, 다시 받으면 저장하지 않고 200. 다른 환자로 다시 오면 409 |
| MEMR-06 | GET | `/emr/nursing-records?emrPatientId=P-0003` | 환자별 간호기록 목록. 간호 일시 최신순. 키 필요 없음 |
| MEMR-07 | GET | `/health` | `{"status":"UP"}` |
| 화면 | GET | `/` | 입원 환자 명단. 줄마다 병실·침상·낙상 고위험·입원 상태를 고쳐 저장(MEMR-04). 바뀐 칸만 보낸다 |
| 화면 | GET | `/patients/{emrPatientId}` | 환자 정보, 수정(바뀐 칸만 보낸다), 받은 간호기록(5초마다 새로 불러옴) |

```bash
curl -X POST localhost:8091/api/auth/verify -H "Content-Type: application/json" -d '{"loginId":"nurse01","password":"demo1234"}'
curl "localhost:8091/api/patients?wardId=ward-3"
curl localhost:8091/api/patients/P-0003
curl -X PATCH localhost:8091/api/patients/P-0003 -H "Content-Type: application/json" -d '{"bedNo":2,"fallHighRisk":true}'
curl -X POST localhost:8091/emr/nursing-records -H "X-API-KEY: local-mock-emr-api-key-change-me" -H "Content-Type: application/json" \
  -d '{"externalId":"DRAFT-1","emrPatientId":"P-0003","authorStaffId":"N-002","recordedAt":"2026-11-12T12:44:00Z","templateType":"FALL_FOLLOWUP","fields":[{"key":"focus","value":"낙상"}],"source":"NIGHTINGALE"}'
curl "localhost:8091/emr/nursing-records?emrPatientId=P-0003"
curl localhost:8091/health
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
{ "recordId": "EMR-REC-0001", "createdAt": "2026-11-12T12:45:10Z" }
```

`recordId` 는 받은 순서대로 `EMR-REC-0001` 부터 붙는 문자열이다. 재시작하면 다시 0001 부터 붙는다.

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
| P-0001 | 김OO | ward-3 | 305호 2번 | O | 입원 |
| P-0002 | 박OO | ward-3 | 305호 1번 | O | 입원 |
| P-0003 | 이OO | ward-3 | 307호 1번 | X | 입원 (실물 태그 `patient-tag-01` 환자) |
| P-0004 | 최OO | ward-3 | 306호 1번 | X | 입원 |
| P-0005 | 정OO | ward-3 | 306호 2번 | O | 퇴원 (명단 제외 확인용) |
| P-0006 | 한OO | ward-2 | 201호 1번 | X | 입원 (병동 필터 확인용) |

| staffId | loginId | 이름 | 역할 | 병동 |
|---|---|---|---|---|
| N-001 | nurse01 | 간호사 A | NURSE | ward-3 |
| N-002 | nurse02 | 간호사 B | NURSE | ward-3 |
| N-003 | head01 | 수간호사 | HEAD_NURSE | ward-3 |

우리 서버의 환자–태그 연결(`P-0003` ↔ `patient-tag-01`)과 폰 장비(`nurse1` ↔ `N-001`)가 이 ID 를 쓴다. 바꾸면 같이 바꾼다.

시연 명단을 바꾸려면 파일을 고치거나, 다른 파일을 환경 변수로 지정한다. 환자 ID·loginId 가 겹치면 기동이 실패한다.

```bash
MOCK_EMR_SEED_PATIENTS=file:/path/patients.json MOCK_EMR_SEED_STAFF=file:/path/staff.json ./gradlew bootRun
```

## 구조

```
src/main/java/com/ssafy/nightingale/mockemr/
├── MockEmrApplication.java
├── common/   config(MockEmrProperties: mock-emr.*, OpenAPI, WebConfig), error(ErrorCode, MockEmrException, ApiExceptionHandler),
│             security(ApiKeyInterceptor: 간호기록 저장 키 확인), seed(SeedLoader: 시드 읽기·중복 검사)
├── staff/    POST /api/auth/verify
├── patient/  GET /api/patients, GET·PATCH /api/patients/{id}
├── nursing/  POST·GET /emr/nursing-records
└── page/     화면 주소(/patients/{id} → patient.html)
src/main/resources/static/   화면(index.html 명단, patient.html 환자, app.js, app.css). API 를 불러 그린다
```

backend 와 같은 규칙(backend/README.md "규칙")을 따른다. 도메인 패키지 안에 `controller`, `service`, `repository`, `domain`, `dto`. 저장소는 인터페이스(`PatientRepository`, `StaffRepository`, `NursingRecordRepository`)와 메모리 구현(`InMemory…`)으로 나눠, 기록을 남겨야 할 일이 생기면 구현만 바꾼다.
