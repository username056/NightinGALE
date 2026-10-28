# mock-emr

시연용 가짜 EMR. 우리 서버(NightinGALE)가 HTTP 로만 부르는 '남의 병원 시스템' 역할이다. 직원 계정 확인과 입원 환자 명단을 준다.

- DB 가 없다. 기동할 때 시드 JSON(`patients.json`, `staff.json`)을 메모리에 올리고, 재시작하면 처음 상태로 돌아간다(리허설 때 재시작 = 초기화).
- 우리 서버의 DB·ERD 와 섞지 않는다. 공유하는 것은 HTTP 뿐이다.
- 내부망 전용이라 인증이 없다. (2차의 간호기록 저장만 `X-API-KEY`)

| 항목 | 값 |
|---|---|
| 기술 | Java 21, Spring Boot 4.1.2, Gradle 9 (backend 와 같은 버전) |
| 포트 | 8091 (`SERVER_PORT` 로 바꿈) |
| API 문서 | http://localhost:8091/swagger-ui.html |
| 명세 | 노션 API 페이지의 "Mock EMR API" |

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
| MEMR-07 | GET | `/health` | `{"status":"UP"}` |

```bash
curl -X POST localhost:8091/api/auth/verify -H "Content-Type: application/json" -d '{"loginId":"nurse01","password":"demo1234"}'
curl "localhost:8091/api/patients?wardId=ward-3"
curl localhost:8091/api/patients/P-0003
curl localhost:8091/health
```

오류는 ProblemDetail + `code` 이다. `detail` 에 무엇이 틀렸는지 한국어로 적는다.

| 경우 | 상태 | code | detail 예 |
|---|---|---|---|
| 아이디·비밀번호 틀림 | 401 | `LOGIN_FAILED` | 아이디 또는 비밀번호가 틀렸습니다. |
| 본문이 없거나 JSON 이 아님 | 400 | `VALIDATION_FAILED` | 요청 본문이 비었거나 JSON 형식이 아닙니다. |
| `loginId`·`password` 가 비었음 | 400 | `VALIDATION_FAILED` | password 를 입력하세요. |
| 명단에 `wardId` 없음 / 빈 값(`wardId=`) | 400 | `VALIDATION_FAILED` | wardId 파라미터가 필요합니다. / wardId 를 입력하세요. |
| 없는 환자 | 404 | `PATIENT_NOT_FOUND` | 환자를 찾을 수 없습니다: P-0099 |

명세 예시의 `"type": "about:blank"` 는 응답에 없다. Spring 이 기본값이면 생략하고, RFC 9457 에서 type 이 없으면 about:blank 와 같은 뜻이다.

2차(Jira S15P31C101-364, 11/10): 환자 수정(MEMR-04), 간호기록 저장·목록(MEMR-05·06), 명단·환자 화면.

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

우리 서버 시드(TOOL-01)의 환자–태그 연결(`P-0003` ↔ `patient-tag-01`)과 폰 장비(`nurse1` ↔ `N-001`)가 이 ID 를 쓴다. 바꾸면 같이 바꾼다.

시연 명단을 바꾸려면 파일을 고치거나, 다른 파일을 환경 변수로 지정한다. 환자 ID·loginId 가 겹치면 기동이 실패한다.

```bash
MOCK_EMR_SEED_PATIENTS=file:/path/patients.json MOCK_EMR_SEED_STAFF=file:/path/staff.json ./gradlew bootRun
```

## 구조

```
src/main/java/com/ssafy/nightingale/mockemr/
├── MockEmrApplication.java
├── common/   config(MockEmrProperties: mock-emr.seed.*, OpenAPI), error(ErrorCode, MockEmrException, ApiExceptionHandler), seed(SeedLoader: 시드 읽기·중복 검사)
├── staff/    POST /api/auth/verify
└── patient/  GET /api/patients, GET /api/patients/{id}
```

backend 와 같은 규칙(backend/README.md "규칙")을 따른다. 도메인 패키지 안에 `controller`, `service`, `repository`, `domain`, `dto`. 저장소는 인터페이스(`PatientRepository`, `StaffRepository`)와 메모리 구현(`InMemory…`)으로 나눠, 기록을 남겨야 할 일이 생기면 구현만 바꾼다.
