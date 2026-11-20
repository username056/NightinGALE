# API 명세서

NightinGALE 이 열거나 부르는 HTTP API, WebSocket 메시지, MQTT 토픽을 한곳에 모은 문서다. 2026-11-13 `dev` 브랜치 코드를 기준으로 썼다. 문서와 코드가 다르면 코드가 맞다. 요청·응답 예제와 오류 코드 전체는 Swagger 가 기준이다.

| 항목 | 값 |
|---|---|
| 서버 주소 | `https://server.example.com` |
| API 문서 | `https://server.example.com/swagger-ui.html` (`/v3/api-docs`) |
| Mock EMR | `https://server.example.com/mock-emr/` (화면·API, Nginx 비밀번호) |
| 실시간 | `wss://server.example.com/ws/wards/{wardId}` |
| 시각 | 모두 UTC ISO-8601(`2026-11-03T05:12:30Z`). `*Ms` 필드는 epoch ms 또는 기기 기준 ms |

## 1. 인증

| 방식 | 대상 | 보내는 법 |
|---|---|---|
| 로그인 토큰(JWT) | 앱·대시보드 사용자 API(`/api/**`) | `Authorization: Bearer <accessToken>`. `POST /api/auth/login` 이 발급한다. 13시간 유효 |
| 역할 | 일부 API | 토큰의 역할이 `NURSE` 또는 `HEAD_NURSE` 다. 역할이 맞지 않으면 403 |
| 서비스 키 | 내부 API(`/api/internal/**`) | `X-Service-Key: <키>`. 경로마다 부를 수 있는 서비스가 정해져 있다(`GATEWAY`, `REPLAY`). 로그인 토큰은 보지 않는다 |
| WebSocket 토큰 | `/ws/wards/{wardId}` | 브라우저는 헤더를 못 붙이므로 서브프로토콜로 보낸다. `new WebSocket(url, ["bearer", token])` |
| Mock EMR 비밀번호 | `/mock-emr/` | Nginx Basic 인증. 아이디 `team`, 비밀번호는 팀 채널 |
| Mock EMR 키 | Mock EMR 간호기록 저장(MEMR-05) | `X-API-KEY`. 백엔드만 쓴다 |

- 운영(`prod`)은 `permit-all=false` 다. 헬스체크, API 문서, 로그인, `/ws/**` 핸드셰이크만 토큰 없이 열린다. 나머지는 토큰이 있어야 한다.
- 로컬(`local`)은 `permit-all=true` 라 대부분 토큰 없이 열린다. 그래도 아래 "인증" 칸에 역할이 적힌 API 는 로컬에서도 토큰과 역할을 검사한다.
- 역할 검사는 본문 검증보다 먼저 한다. 토큰이 없으면 401, 역할이 다르면 403 이고 그 뒤에 400 을 본다.
- `/api/internal/**` 는 `permit-all` 과 상관없이 항상 서비스 키를 검사한다. 규칙에 없는 내부 경로는 막는다.
- 출처: `backend/src/main/java/com/ssafy/nightingale/common/config/SecurityConfig.java`, `common/security/InternalApiRule.java`, `realtime/WardHandshakeInterceptor.java`

### 1.1 외부 공개 범위(Nginx)

| 경로 | 밖에서 | 비고 |
|---|---|---|
| `/api/**` | 열림 | 백엔드 `127.0.0.1:8080` |
| `/ws/**` | 열림 | 연결 유지 1시간 |
| `/swagger-ui.html`, `/swagger-ui/**`, `/v3/api-docs` | 열림 | |
| `/actuator/health` | 열림 | |
| `/api/internal/sensor-batches`, `/api/internal/uwb-ranges`, `/api/internal/mmwave` | 열림 | 병동 게이트웨이(C33)용. 서비스 키는 백엔드가 검사한다 |
| 그 밖의 `/api/internal/**` (시연 입구 포함) | 404 | 서버 안 docker 내부망에서만 부른다 |
| `/recordings/**` | 열림(GET·PUT 만) | RustFS. 백엔드가 서명한 녹음 업로드·재생 URL 이 가리킨다 |
| `/mock-emr/**` | 열림(비밀번호) | Mock EMR `127.0.0.1:8091` |
| 낙상 AI, 위치 서버, MQTT 브로커 | 닫힘 | 포트를 열지 않는다 |

출처: `infra/nginx/nightingale.conf`, `infra/compose.yaml`

## 2. 공통 오류 응답

오류는 Problem Detail(`application/problem+json`)에 `code` 를 더한 모양이다. 클라이언트는 HTTP 상태와 함께 `code` 로 분기한다.

```json
{
  "type": "about:blank",
  "title": "Not Found",
  "status": 404,
  "detail": "경보를 찾을 수 없습니다.",
  "instance": "/api/alerts/0f8e2c4a-6a7b-4c1d-9e2f-3b4a5c6d7e8f/confirm",
  "code": "ALERT_NOT_FOUND"
}
```

| 필드 | 설명 |
|---|---|
| `status` | HTTP 상태 |
| `detail` | 사람이 읽는 이유(한국어). 검증 오류면 DTO 의 메시지가 들어간다 |
| `code` | `ErrorCode` 상수 이름. `<영역>_<내용>` 형식이다 |
| `details` | 선택. 배치 검증(`WARD_LAYOUT_INVALID`)처럼 이유가 여럿이면 목록이 들어간다 |

| code | 상태 | 뜻 |
|---|---|---|
| `COMMON_INVALID_REQUEST` | 400 | 필수 값 없음, JSON 형식 오류, enum 에 없는 값, 경로·쿼리 형식 오류 |
| `COMMON_UNAUTHORIZED` | 401 | 토큰 없음·만료 |
| `COMMON_FORBIDDEN` | 403 | 역할이 다르거나 다른 병동 |
| `SERVICE_KEY_INVALID` | 401 | 서비스 키 없음·틀림 |
| `SERVICE_ACCESS_DENIED` | 403 | 그 서비스가 부를 수 없는 내부 API |
| `EMR_UNAVAILABLE` | 503 | EMR 이 응답하지 않음 |
| `COMMON_INTERNAL_SERVER_ERROR` | 500 | 예상하지 못한 오류 |

도메인별 코드(`WARD_*`, `DEVICE_*`, `PATIENT_*`, `ALERT_*`, `VISIT_*`, `CHARTING_*`)는 각 절과 `ErrorCode.java` 를 본다.

출처: `global/exception/GlobalExceptionHandler.java`, `global/exception/RequestValidationExceptionHandler.java`, `global/exception/ErrorCode.java`

## 3. 읽는 법

- 각 절은 요약 표 `| 메서드 | 경로 | 설명 | 인증 | 호출하는 쪽 |` 로 시작한다. 중요한 API 만 필드 표나 JSON 예시를 붙였다.
- 인증 칸 표기
  - `공개`: 토큰 없이 부른다.
  - `로그인`: 운영에서 토큰이 있어야 한다. 역할은 보지 않는다.
  - `NURSE`, `HEAD_NURSE`: 그 역할 토큰만 부른다(로컬도 검사).
  - `+자기 병동`: 경로의 `wardId` 가 토큰의 병동과 같아야 한다. 다르면 403.
  - `키:GATEWAY`, `키:REPLAY`: `X-Service-Key` 로 그 서비스 키를 보낸다.
- 출처 경로는 `backend/src/main/java/com/ssafy/nightingale/` 아래 상대 경로다. 다른 모듈은 레포 최상위부터 적었다.
- 필드 표의 `?` 는 null 이 될 수 있는 값이다.
- 기능 ID(API-01, CHT-01, FD-01, MEMR-01 등)는 코드 주석과 Swagger 요약에 있는 값을 그대로 옮겼다.

## 4. 인증 API

출처: `nurse/controller/AuthController.java`, `nurse/dto/*`

| 메서드 | 경로 | 설명 | 인증 | 호출하는 쪽 |
|---|---|---|---|---|
| POST | `/api/auth/login` | 로그인(API-01). Mock EMR 로 계정을 확인하고 토큰을 준다 | 공개 | 앱, 대시보드 |
| GET | `/api/auth/me` | 내 정보(API-02) | 로그인 | 앱, 대시보드 |

### POST /api/auth/login

요청

| 필드 | 형식 | 설명 |
|---|---|---|
| `loginId` | string | 필수. 예) `nurse01` |
| `password` | string | 필수 |
| `shift` | `DAY` \| `NIGHT` ? | 근무조. 빼면 서버가 현재 시각으로 정한다 |

응답 200

```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
  "tokenType": "Bearer",
  "expiresAt": "2026-11-13T13:00:00Z",
  "nurse": {
    "staffId": "N-001",
    "name": "간호사 A",
    "role": "NURSE",
    "wardId": "ward-3",
    "shift": "NIGHT",
    "phoneDeviceId": "nurse1"
  }
}
```

- `nurse.role` 은 `NURSE` 또는 `HEAD_NURSE` 다. `phoneDeviceId` 는 등록된 간호사 폰이 없으면 null 이다.
- 토큰은 13시간 유효하다(근무조 12시간 + 교대 여유).
- 로그인 요청에서는 `Authorization` 헤더를 읽지 않는다. 만료된 토큰을 붙여 보내도 로그인은 된다.
- 오류: 400 `COMMON_INVALID_REQUEST`, 401 `NURSE_LOGIN_FAILED`, 503 `EMR_UNAVAILABLE`

`GET /api/auth/me` 응답은 위 `nurse` 객체와 같다.

## 5. 병동·도면

출처: `ward/controller/WardController.java`, `ward/dto/LayoutDocument.java`, `ward/dto/LayoutSettings.java`, `ward/dto/WardSummary.java`

| 메서드 | 경로 | 설명 | 인증 | 호출하는 쪽 |
|---|---|---|---|---|
| GET | `/api/wards` | 병동 목록. 배치가 없는 병동은 `configVersion` 이 null | 로그인 | 대시보드 |
| GET | `/api/wards/{wardId}/layout` | 지금 쓰는 배치 | 로그인 | 대시보드, 앱 |
| PUT | `/api/wards/{wardId}/layout` | 배치 등록. 새 `configVersion` 으로 저장하고 활성 배치로 바꾼다 | HEAD_NURSE +자기 병동 | 대시보드(관리 화면) |
| PATCH | `/api/wards/{wardId}/layout/settings` | 관리자 설정값만 변경. 새 버전 `<도면 버전>-s<번호>` 를 만든다 | HEAD_NURSE +자기 병동 | 대시보드(관리 화면) |

### GET·PUT /api/wards/{wardId}/layout

등록 요청과 조회 응답이 같은 모양이다. 공통 도면 `frontend/src/mocks/data/lab-layout.json` 과 같은 구조라 그 파일을 그대로 올려도 된다(`_comment` 는 무시). 좌표는 지도 좌표(m, y 위쪽)다. `anchorsMeasured` 만 앵커 좌표계다.

| 필드 | 형식 | 설명 |
|---|---|---|
| `configVersion` | string | 필수. 전역 유일. 영문·숫자·`-`·`_` 64자 이내. 서버가 짓지 않는다 |
| `unit` | string ? | `m` 만. 비우면 `m` |
| `bounds` | number[4] | 필수. `[minX, minY, maxX, maxY]` |
| `zones[]` | object | 필수. `{id, kind?, label?, roomName?, polygon}`. `kind` 는 `room`·`corridor`·`toilet`·`exit`. 위치 서버는 앞에서부터 처음 맞는 구역을 쓰므로 순서를 지킨다 |
| `walls[]` | object | 단순 벽 `{id, a:[x,y], b:[x,y]}`. `plan` 이 있으면 비운다 |
| `plan` | object ? | 평면도 `{walls[], openings[], windows[], solids[]}`. 벽·창은 `{id, a, b, thickness}`, 문은 `{id, a, b, kind(sliding·swing·double), side(1·-1)}`, 벽체는 `{id, polygon}` |
| `mapTransform` | object ? | 앵커 좌표 → 지도 좌표 `{tx, ty, rotDeg}` |
| `anchorsMeasured` | map | 앵커 실측 좌표. 이름 → `[x, y]` |
| `signalAnchors[]` | object | `{id, aliases[]}`. 예) 게이트웨이 `c33-02` → `A` |
| `anchors[]` | object | 지도에 그릴 앵커 `{id, x, y}` |
| `beds[]` | object | `{id, zoneId, label?, bedNo?, x, y}` |
| `doors[]` | object | 출입문 선분 `{id, zoneId, a, b}` |
| `mmwaveSensors[]` | object | `{id, x, y}` |
| `settings` | object ? | 아래 `LayoutSettings`. 비운 값은 현재 활성 버전 값을 쓴다 |

- 목록을 비우면 빈 목록, 선택 객체를 비우면 null 이다.
- `_comment` 외에 모르는 키가 있으면 400 이다.
- PUT 오류: 400 `COMMON_INVALID_REQUEST`, 400 `WARD_LAYOUT_INVALID`(`details` 에 이유 목록), 401, 403, 404 `WARD_NOT_FOUND`, 409 `WARD_LAYOUT_VERSION_DUPLICATED`
- GET 오류: 404 `WARD_NOT_FOUND`, 404 `WARD_LAYOUT_NOT_FOUND`
- 위치 서버는 아직 이 API 가 아니라 이미지에 넣은 도면 파일을 읽는다. 도면을 바꾸면 파일의 `configVersion` 을 올리고 그 파일을 그대로 등록한다.

### PATCH /api/wards/{wardId}/layout/settings

| 필드 | 형식 | 설명 |
|---|---|---|
| `bedRadiusM` | number ? | 침상 반경(m). 0 초과 10 이하. 기본 1.5 |
| `approachRadiusM` | number ? | 출입문 접근 반경(m). 0 초과 20 이하. 기본 3.0 |
| `nightStart` | `HH:mm` ? | 야간 시작. 기본 `22:00` |
| `nightEnd` | `HH:mm` ? | 야간 끝. 시작과 달라야 한다. 기본 `06:00` |

보낸 값만 바꾼다. 응답은 새 버전의 배치 전체(`LayoutDocument`)다. 오류: 400 `COMMON_INVALID_REQUEST`·`WARD_LAYOUT_INVALID`, 401, 403, 404 `WARD_NOT_FOUND`·`WARD_LAYOUT_NOT_FOUND`

## 6. 스냅샷·대시보드

출처: `ward/controller/WardController.java`, `ward/dto/WardSnapshot.java`, `task/controller/PendingController.java`

| 메서드 | 경로 | 설명 | 인증 | 호출하는 쪽 |
|---|---|---|---|---|
| GET | `/api/wards/{wardId}/snapshot` | 병동 현재 상태(API-04). 초기 로드·재연결 때 부른다 | 로그인 +자기 병동 | 대시보드, 앱 |
| GET | `/api/wards/{wardId}/patients` | 입원 환자 카드 목록(API-06). `patient.changed` 를 받고 명단만 다시 부를 때 쓴다 | 로그인 +자기 병동 | 대시보드 |
| GET | `/api/wards/{wardId}/pending` | 병동 미처리 목록 | NURSE +자기 병동 | 대시보드, 앱 |

### GET /api/wards/{wardId}/snapshot

목록 항목은 같은 이름의 실시간 메시지 payload 와 같은 모양이다(10절). 웹은 `seq` 보다 큰 메시지부터 이어서 적용한다.

| 필드 | 형식 | 설명 |
|---|---|---|
| `wardId`, `wardName` | string | 병동 |
| `seq` | number | 이 스냅샷이 반영한 마지막 실시간 순번. 서버 재시작 뒤 0부터 |
| `layout` | object ? | 지금 쓰는 배치. 없으면 null |
| `nurses[]` | `{id, name}` | 병동 간호사(EMR 직원 명단의 NURSE·HEAD_NURSE) |
| `patients[]` | object | `{emrPatientId, name, zoneId?, roomLabel, bedLabel, fallHighRisk, tagId?}` |
| `positions[]` | object | 태그별 마지막 위치(`position.updated`) |
| `openEvents[]` | object | 끝나지 않은(open·confirmed) 경보(`safety.event.*`). 최신순 |
| `lastVisits[]` | object | 환자별 마지막 방문(`visit.changed`). 열린 방문은 `endedAt` null |
| `devices[]` | object | 장치 연결 상태(`device.status`) |
| `monitoring[]` | object | 감시 상태(`monitoring.changed`). 항목이 없으면 감시 중으로 본다 |
| `patterns[]` | object | 환자·항목별 마지막 이상행동 판정(`pattern.detected`) |
| `emrStale` | boolean | EMR 명단이 오래됐거나 EMR 장애로 비었으면 true |
| `emrFetchedAt` | string ? | EMR 명단을 마지막으로 읽은 시각 |

- EMR 이 응답하지 않아도 200 이다(간호사·환자 빈 목록, `emrStale=true`).
- 오류: 401 `COMMON_UNAUTHORIZED`, 403 `COMMON_FORBIDDEN`, 404 `WARD_NOT_FOUND`
- `GET .../patients` 는 위 `patients[]` 와 같은 항목을 준다. 한 번도 읽지 못한 병동인데 EMR 이 응답하지 않으면 503 `EMR_UNAVAILABLE` 이다.

### GET /api/wards/{wardId}/pending

응답은 `{ "items": [...] }` 다. 순서는 확인 전 경보 → 환자 미정 → 검토 대기 → 복사 필요이고 각각 최신순이다.

| kind | 뜻 |
|---|---|
| `unconfirmed_event` | 현장 확인 전 경보. 간호사가 도착한 낙상 경보는 대응 중이라 뺀다 |
| `binding_needed` | 환자 미정 초안(접수 간호사 병동 기준) |
| `draft_review` | 확정 전 초안 |
| `uncopied_record` | 자동 전송 실패가 확실해 수동 복사가 필요한 초안 |

`SEND_UNKNOWN` 초안은 넣지 않는다. 환자별 초안 목록의 다시 보내기로 처리한다. 오류: 401, 403, 404 `WARD_NOT_FOUND`, 503 `EMR_UNAVAILABLE`

## 7. 장치·환자 연결

출처: `device/controller/DeviceController.java`, `patient/controller/PatientLinkController.java`, `patient/controller/PatientController.java`, `device/dto/*`, `patient/dto/*`

| 메서드 | 경로 | 설명 | 인증 | 호출하는 쪽 |
|---|---|---|---|---|
| POST | `/api/devices` | 장치 등록. 201 | 로그인 | 관리자(Swagger·스크립트) |
| GET | `/api/devices/{deviceId}` | 장치 한 대 | 로그인 | 관리자(Swagger·스크립트) |
| GET | `/api/wards/{wardId}/devices?kind=` | 병동 장치 목록(API-08). `kind` 는 `patient_tag`·`nurse_phone`·`anchor`·`mmwave` | 로그인 | 앱 |
| PUT | `/api/devices/{deviceId}/patient-link` | 환자 태그에 환자 연결. `patient.changed`(`TAG_LINKED`) 를 보낸다 | 로그인 | 관리자(Swagger·스크립트) |
| DELETE | `/api/devices/{deviceId}/patient-link` | 연결 해제. 연결이 없어도 204. `patient.changed`(`TAG_UNLINKED`) | 로그인 | 관리자(Swagger·스크립트) |
| GET | `/api/patients/{emrPatientId}` | 환자 한 명(API-07). EMR 정보 + 지금 단 태그 + 마지막 위치 + 감시 상태 | 로그인 | 앱, 대시보드 |

장치 등록 요청 `POST /api/devices`

| 필드 | 형식 | 설명 |
|---|---|---|
| `deviceId` | string | 필수. 영문·숫자·`-`·`_` 64자 이내. 예) `patient-tag-04` |
| `kind` | string | 필수. `patient_tag`·`nurse_phone`·`anchor`·`mmwave` |
| `board` | string ? | `c33_shield`·`stella`·`phone` |
| `uwbAddress` | string ? | UWB 주소. 32자 이내 |
| `wardId` | string ? | 병동 ID |
| `staffId` | string ? | 간호사 폰이면 EMR 직원 ID |

장치 응답(`DeviceResponse`)은 위 필드에 `emrPatientId?`(태그에 연결된 환자), `online`(마지막 수신 15초 안), `battery?`, `lastSeenAt?` 를 더한다.

환자 연결 요청은 `{ "emrPatientId": "P-0003" }`, 응답은 `{linkId, tagId, emrPatientId, linkedAt}` 이다.

- 장치 오류: 400 `COMMON_INVALID_REQUEST`, 404 `WARD_NOT_FOUND`·`DEVICE_NOT_FOUND`, 409 `DEVICE_DUPLICATED`
- 연결 오류: 400 `PATIENT_LINK_NOT_PATIENT_TAG`, 404 `DEVICE_NOT_FOUND`, 409 `PATIENT_LINK_TAG_IN_USE`(다른 환자에 연결된 태그. 먼저 해제)
- 환자 조회 오류: 401, 404 `PATIENT_NOT_FOUND`, 503 `EMR_UNAVAILABLE`

## 8. 낙상·경보

출처: `safety/AlertController.java`, `safety/dto/*`

| 메서드 | 경로 | 설명 | 인증 | 호출하는 쪽 |
|---|---|---|---|---|
| GET | `/api/alerts?emrPatientId=&page=&size=` | 토큰 병동의 경보 목록. 최신순. OPEN·CONFIRMED·CLOSED 모두. `page` 0부터, `size` 1~100(기본 50) | NURSE | 앱, 대시보드 |
| POST | `/api/alerts/{alertId}/confirm` | 경보 현장 확인(ALM-04) | NURSE | 앱, 대시보드 |

경보 목록 응답은 `{items[], page, size, totalElements, totalPages}` 다. 항목은 `alertId`, `type`(`FALL`·`FALL_SUSPECT`·`BEHAVIOR`·`EXIT_APPROACH`), `status`, `result`, `emrPatientId`, `tagId`, `roomName`, `bedNo`, `fallHighRisk`, `source`, `occurredAt`, `arrivedAt` 등이다.

경보는 HTTP 로 만들지 않는다. 서버가 가속도 판정(+mmWave 확인)이나 위험 구역 접근으로 만들고 `safety.event.created` 로 보낸다(10절).

### POST /api/alerts/{alertId}/confirm

요청

```json
{ "result": "FALL" }
```

| 경보 종류 | 받는 `result` | 결과 상태 |
|---|---|---|
| 낙상·낙상 의심 | `FALL` | `CONFIRMED`. 낙상 후속 기록 초안을 확정하면 `CLOSED` |
| 낙상·낙상 의심 | `NOT_FALL` | 바로 `CLOSED`(오경보). 미확정 후속 기록은 서버가 정리한다 |
| 위험 구역 접근 | `CHECKED` | 바로 `CLOSED` |

응답 200

```json
{
  "alertId": "0f8e2c4a-6a7b-4c1d-9e2f-3b4a5c6d7e8f",
  "status": "CONFIRMED",
  "result": "FALL",
  "confirmedAt": "2026-11-06T00:12:30Z",
  "confirmedBy": "N-0001",
  "closedAt": null,
  "confirmedOnSite": true
}
```

- 같은 결과로 다시 보내면 상태와 상관없이 처음 기록 그대로 200 이다(재시도 안전). 다른 결과면 409 다.
- `confirmedOnSite` 는 확인 간호사가 경보 뒤 그 환자를 방문한 기록이 있었는지다. 확인 뒤 2분 안에 방문이 잡혀도 true 로 바뀌고 `safety.event.updated` 가 나간다.
- 낙상 후속 기록은 이 API 가 만들지 않는다. 앱이 `FALL_FOLLOWUP` 구술 접수(`alertId` 포함)로 만든다.
- 오류: 400, 401, 403, 404 `ALERT_NOT_FOUND`, 409 `ALERT_NOT_OPEN`·`ALERT_RESULT_NOT_ALLOWED`

## 9. 방문

출처: `charting/VisitController.java`, `charting/dto/Visit*.java`

| 메서드 | 경로 | 설명 | 인증 | 호출하는 쪽 |
|---|---|---|---|---|
| POST | `/api/visits` | 방문 시작(VIS-01). 태그로 환자를 찾아 방문을 연다. 201 | NURSE | 앱 |
| POST | `/api/visits/{visitId}/end` | 방문 종료. 방문한 간호사 본인만. 이미 끝났으면 그대로 200 | NURSE | 앱 |

| API | 요청 | 응답 |
|---|---|---|
| 시작 | `{tagId, startedAt, source}`. `source` 는 `AUTO`·`MANUAL`·`REPLAY` | `{visitId, patientId?}`. 미등록·미연결 태그면 `patientId` null(방문은 열림) |
| 종료 | `{endedAt}` | `{visitId, durationSec?}` |

시작·종료 뒤 `visit.changed` 가 병동에 나간다. 오류: 400, 401, 403 `VISIT_NOT_OWNED`, 404 `VISIT_NOT_FOUND`

## 10. 차팅(음성 업로드·접수·초안·EMR 전송)

출처: `charting/AudioAssetController.java`, `charting/CaptureController.java`, `charting/DictationController.java`, `charting/DraftController.java`, `charting/ManualNursingRecordController.java`, `charting/dto/*`. 연동 순서와 재시도 규칙은 [`charting.md`](charting.md) 에 따로 있다.

| 메서드 | 경로 | 설명 | 인증 | 호출하는 쪽 |
|---|---|---|---|---|
| POST | `/api/audio-assets` | 음성 업로드 URL 발급(CHT-01) | NURSE | 앱 |
| POST | `/api/audio-assets/{audioAssetId}/complete` | 업로드 완료. 크기·형식·SHA-256 을 대조해 READY 로 바꾼다 | NURSE(본인 음성) | 앱 |
| GET | `/api/audio-assets/{audioAssetId}/playback` | 재생 URL 발급(기본 30분) | NURSE | 앱, 대시보드 |
| POST | `/api/captures` | 구술 접수(CHT-01). 202. 초안은 비동기로 만든다 | NURSE | 앱 |
| GET | `/api/captures/{captureId}/draft` | 접수로 초안 찾기. 아직 없으면 `draftId` null | NURSE | 앱 |
| POST | `/api/dictations/{captureId}/resolve` | 환자 미정 구술에 환자 지정. 202, 본문 없음. `charting.draft.ready` 를 보낸다 | NURSE | 대시보드 |
| GET | `/api/drafts?emrPatientId=&date=` | 환자별 초안 목록. `date` 생략 시 오늘(Asia/Seoul) | NURSE | 앱, 대시보드 |
| GET | `/api/drafts/history?emrPatientId=&mine=&from=&to=&cursor=&size=` | 차팅 이력. 확정·전송·복사 포함. 커서 페이지 | NURSE | 앱, 대시보드 |
| GET | `/api/drafts/{draftId}` | 초안 검토 조회 | NURSE | 앱, 대시보드 |
| PATCH | `/api/drafts/{draftId}/patient` | 환자 수동 교정 | NURSE | 앱, 대시보드 |
| PATCH | `/api/drafts/{draftId}/fields` | 필드 수정 | NURSE | 앱, 대시보드 |
| POST | `/api/drafts/{draftId}/confirm` | 초안 확정. 확정 뒤 EMR 전송은 비동기 | NURSE | 앱, 대시보드 |
| POST | `/api/drafts/{draftId}/discard` | 확정 전 초안 폐기. 연결 경보는 바꾸지 않는다 | NURSE | 앱, 대시보드 |
| POST | `/api/drafts/{draftId}/copied` | 수동 복사 완료 기록. `SEND_FAILED` 에서만 | NURSE | 대시보드 |
| POST | `/api/drafts/{draftId}/resend` | `SEND_UNKNOWN` 초안을 같은 `externalId` 로 다시 보냄. 202 | NURSE | 대시보드 |
| POST | `/api/nursing-records` | 간호기록 직접 작성. 초안 없이 EMR 로 바로 보낸다. 201 | NURSE | 앱, 대시보드 |

상태 값

| 값 | 목록 |
|---|---|
| 음성 `status` | `UPLOAD_PENDING`, `READY`, `FAILED`, `DELETED` |
| 초안 `status` | `DRAFT`, `CONFIRMED`, `SENDING`, `SENT`, `SEND_FAILED`, `SEND_UNKNOWN`, `COPIED` |
| `templateType` | `ROUNDING`, `FALL_FOLLOWUP` |
| 발화 `speaker` | `NURSE`, `PATIENT`, `UNKNOWN` |

### 10.1 음성 업로드

`POST /api/audio-assets` 요청

| 필드 | 형식 | 설명 |
|---|---|---|
| `clientUploadId` | uuid | 필수. 앱이 만든 재시도 중복 방지 ID |
| `mimeType` | string | 필수. `audio/(mp4\|mpeg\|aac\|ogg\|webm\|x-m4a)` |
| `sizeBytes` | number | 필수. 최대 100 MiB |
| `checksum` | string | 필수. SHA-256 의 base64(44자) |

응답 200

```json
{
  "audioAssetId": "6a8af62a-2bd2-49f8-a880-10be2190ba1c",
  "status": "UPLOAD_PENDING",
  "uploadUrl": "https://server.example.com/recordings/...",
  "expiresAt": "2026-11-03T05:42:30Z",
  "uploadHeaders": { "content-type": "audio/mp4", "x-amz-checksum-sha256": "47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=" }
}
```

앱은 `uploadUrl` 로 파일을 PUT 하고 `uploadHeaders` 를 그대로 붙인다. 이미 READY 면 `uploadUrl`·`expiresAt`·`uploadHeaders` 가 null 이다.

`POST .../complete` 요청은 `{checksum?, durationMs}`, 응답은 `{audioAssetId, status, durationMs}` 다. `GET .../playback` 응답은 `{playbackUrl, expiresAt}` 다.

### 10.2 구술 접수

`POST /api/captures` 요청(`docs/api/fixtures/capture-create-request.json`)

```json
{
  "clientCaptureId": "7b8c9d0e-1f2a-4b3c-8d4e-5f6a7b8c9d0e",
  "capturedAt": "2026-11-03T05:12:30Z",
  "templateType": "ROUNDING",
  "candidateTagIds": ["patient-tag-01", "patient-tag-02"],
  "alertId": null,
  "audio": { "audioAssetId": "6a8af62a-2bd2-49f8-a880-10be2190ba1c" },
  "utterances": [
    { "sequence": 1, "speakerLabel": "SPEAKER_1", "speaker": "NURSE",
      "text": "어르신, 밤사이 불편한 데 있으셨어요?", "startMs": 0, "endMs": 3200, "confidence": 0.97 }
  ]
}
```

| 필드 | 설명 |
|---|---|
| `clientCaptureId` | 필수. 같은 직원이 같은 값으로 다시 보내면 처음 `captureId` 를 준다 |
| `candidateTagIds` | 필수(빈 배열 가능). 1.5 m 안의 환자 태그를 가까운 순서로. 중복이면 400 |
| `alertId` | `FALL_FOLLOWUP` 이면 필수, `ROUNDING` 이면 null |
| `visitId` ? | 녹음한 방문 ID(`POST /api/visits` 응답). `FALL_FOLLOWUP` 은 이 방문이 낙상에 대응한 방문(낙상 순간 곁에 있었거나, 낙상 뒤 그 환자·태그에 처음 온 방문)일 때만 후속 기록이 된다. 아니면(없음·다른 방문·다른 간호사 방문) `ROUNDING` 으로 저장 |
| `audio.audioAssetId` | 본인이 올리고 READY 인 음성 |
| `utterances[]` | 1개 이상. `sequence` 는 1부터 배열 순서대로. `endMs` 는 `startMs` 이상이고 음성 길이를 넘지 않는다. `confidence` 는 0~1 또는 null |

응답 202 `{ "captureId": "..." }`. 앱은 `GET /api/captures/{captureId}/draft` 를 약 1초 간격, 최대 30초 조회해 `{captureId, draftId?}` 의 `draftId` 를 얻는다.

주요 오류: 403 `CHARTING_AUDIO_NOT_OWNED`, 404 `CHARTING_AUDIO_NOT_FOUND`, 409 `CHARTING_AUDIO_NOT_READY`·`CHARTING_AUDIO_ALREADY_USED`·`CHARTING_AUDIO_EXPIRED`·`CHARTING_AUDIO_DELETED`, 400 `CHARTING_UTTERANCE_OUT_OF_AUDIO`

### 10.3 초안 검토·수정·확정

`GET /api/drafts/{draftId}` 응답 요약(전체는 `docs/api/fixtures/draft-review-response.json`)

```json
{
  "draftId": "11111111-1111-1111-1111-111111111111",
  "captureId": "22222222-2222-2222-2222-222222222222",
  "version": 3,
  "status": "DRAFT",
  "templateType": "ROUNDING",
  "confirmedAt": null, "confirmedBy": null, "copiedAt": null, "copiedBy": null,
  "patientMatch": {
    "status": "MATCHED", "method": "TAG_PROXIMITY", "patientId": "P-0001",
    "reason": "가장 가까운 환자 태그와 일치",
    "candidates": [{ "tagId": "patient-tag-01", "patientId": "P-0001", "displayName": "김환자", "roomName": "305호", "bedNo": 2 }]
  },
  "audio": { "audioAssetId": "33333333-3333-3333-3333-333333333333", "available": true, "durationMs": 15000 },
  "utterances": [{ "utteranceId": "4444...", "sequence": 1, "speakerLabel": "SPEAKER_1", "speaker": "PATIENT",
                   "startMs": 0, "endMs": 3200, "text": "오늘 아침부터 머리가 아파요.", "confidence": 0.94, "annotations": [] }],
  "fields": [{ "fieldKey": "focus", "label": "Focus", "value": "두통", "required": true, "source": "LLM",
               "evidence": [{ "utteranceId": "4444...", "startMs": 0, "endMs": 3200 }] }]
}
```

| API | 요청 | 응답 |
|---|---|---|
| `PATCH .../patient` | `{version, patientId}` | `{draftId, version, status, updatedAt}` |
| `PATCH .../fields` | `{version, fields:[{fieldKey, value}]}` | `{draftId, version, status, updatedAt}` |
| `POST .../confirm` | `{version}` | `{draftId, status, confirmedAt, confirmedBy}` |
| `POST .../discard` | `{version}` | `{draftId, discardedAt}` |
| `POST .../copied` | 없음 | `{draftId, status, copiedAt, copiedBy}` |
| `POST .../resend` | 없음 | 202 `{draftId, status, resendRequestedAt, resendRequestedBy}` |
| `POST /api/dictations/{captureId}/resolve` | `{emrPatientId}` | 202 본문 없음 |

- 수정·확정·폐기는 최신 `version` 을 보낸다. 다르면 409 `CHARTING_DRAFT_VERSION_CONFLICT` 이고 다시 조회한다.
- 확정 조건: `DRAFT` 상태, 환자 지정(`CHARTING_PATIENT_NOT_ASSIGNED`), Focus 필수(`CHARTING_FOCUS_REQUIRED`).
- `FALL_FOLLOWUP` 초안을 확정하면 연결 경보가 `FALL`·`CLOSED` 가 된다.
- 확정 뒤 서버가 Mock EMR(MEMR-05)로 보낸다. 상태는 `SENDING → SENT`, 실패하면 `SEND_FAILED`(수동 복사 대상) 또는 `SEND_UNKNOWN`(다시 보내기 대상)이다.

### 10.4 간호기록 직접 작성

`POST /api/nursing-records` 요청 `{clientRecordId, emrPatientId, recordedAt?, fields:[{fieldKey, value}]}`, 응답 201 `{recordId}`.

- 양식은 `ROUNDING` 고정이다. `recordedAt` 은 생략하면 서버 시각이고 5분 넘게 미래면 거절한다.
- Focus 40자, 나머지 필드 1000자까지다.
- 503(결과 불명)이면 내용을 바꾸지 않고 같은 `clientRecordId` 로 다시 보낸다. 새 ID 로 보내면 중복될 수 있다.
- 저장된 기록은 차팅 이력과 미처리 목록에 나오지 않는다.

## 11. 이상행동·패턴

출처: `behavior/BehaviorController.java`, `behavior/dto/MobilityHistoryResponse.java`, `pattern/dto/PatternFinding.java`

| 메서드 | 경로 | 설명 | 인증 | 호출하는 쪽 |
|---|---|---|---|---|
| GET | `/api/patients/{emrPatientId}/mobility?days=14` | 어제까지 `days` 일(1~60)의 하루 이동 지표와 판정 | 로그인(같은 병동 환자만) | 대시보드, 앱 |

- 응답 `{emrPatientId, from, to, baselineDays, baselineStatus, days[], findings[]}`. 기준선이 7일 미만이면 `baselineStatus` 가 `learning` 이고 판정이 없다.
- 다른 병동 환자는 404 `PATIENT_NOT_FOUND` 로 답한다.
- 판정이 새로 나오면 `pattern.detected` 를 보낸다(12절). 경보는 만들지 않는다.

## 12. 실시간(WebSocket)

출처: `realtime/WebSocketConfig.java`, `realtime/Envelope.java`, `realtime/MessageTypes.java`, `charting/ChartingMessageTypes.java`, `safety/SafetyMessageTypes.java`

STOMP 가 아니라 일반 WebSocket 이다. 병동 하나에 연결 하나를 쓰고, 서버 → 클라이언트 방향으로만 보낸다. 클라이언트 입력은 REST 로 받는다. 서버로 보낸 메시지는 무시한다.

| 항목 | 값 |
|---|---|
| 주소 | `wss://server.example.com/ws/wards/{wardId}` |
| 인증 | 서브프로토콜 `["bearer", <accessToken>]`. 서버는 `bearer` 만 돌려준다 |
| 거부 | 토큰 없음·틀림·만료 401, 다른 병동 403 |
| 끊김 | 토큰 만료 시 close 코드 `4401`(다시 로그인). 보낼 줄이 256개를 넘으면 끊는다 |
| 재연결 | 끊기면 `GET /api/wards/{wardId}/snapshot` 으로 다시 맞추고 다시 연결한다 |
| 호출하는 쪽 | 대시보드, 앱 |

봉투

```json
{ "type": "position.updated", "seq": 1024, "ts": "2026-11-13T01:02:03.456Z", "payload": { } }
```

`seq` 는 병동별로 1씩 오른다. 모든 구독자가 같은 순서로 받는다. 서버가 재시작하면 0부터 다시 센다.

| type | 언제 | payload |
|---|---|---|
| `position.updated` | 환자 위치가 바뀜. 태그당 500 ms 에 한 번, 상태·구역이 바뀌면 바로. 3초 stale, 30초 unknown | `{targetId, targetKind(patient_tag·nurse_phone), emrPatientId?, x?, y?, zoneId?, state(valid·degraded·stale·unknown), measuredAt, replay}` |
| `monitoring.changed` | 감시 상태가 바뀜(POS-07) | `{emrPatientId, status(monitoring·not_monitoring), reason?(position_unknown·tag_unlinked·insufficient_data), since}` |
| `safety.event.created` | 경보 생성 | `SafetyEventPayload` (아래) |
| `safety.event.updated` | 경보 확인·도착·종료 | `SafetyEventPayload` |
| `pattern.detected` | 이상행동 판정(watch·change·recovered) | `{emrPatientId, findingId, item(gait_speed·activity_range), level, baseline?, current, unit, startedOn, days, quality, judgedFor, summary, ...}` |
| `patient.changed` | EMR 환자 정보 변경, 태그 연결·해제 | `{emrPatientIds[], reason(EMR_SYNC·TAG_LINKED·TAG_UNLINKED)}`. 받으면 환자 목록을 다시 부른다 |
| `device.status` | 장치 연결·배터리 변화 | `{deviceId, kind, label, online, battery?, lastSeenAt?}` |
| `visit.changed` | 방문 시작·종료 | `{id, emrPatientId, nurseName, startedAt, endedAt?, method}` |
| `charting.draft.ready` | 환자가 정해진 초안 생성, 환자 미정 구술 해결 | `{draftId, emrPatientId}` |
| `charting.binding.needed` | 환자 미정 초안 생성 | `{dictationId(=captureId), draftId}` |
| `pending.changed` | 초안 폐기 등으로 미처리 목록이 바뀜 | `{}`. 받으면 미처리 목록을 다시 부른다 |
| `uwb.range` | 시험용 UWB 측거. `nightingale.fall.uwb-debug` 가 켜졌을 때만 | `{anchorId, tagId, gatewayId, receivedAt, ranges[{ms, status, distanceCm}]}` |

`SafetyEventPayload`

| 필드 | 설명 |
|---|---|
| `id` | 경보 ID |
| `kind` | `fall`, `fall_suspected`, `exit_approach`, `pattern_change`(예전 경보만) |
| `status` | `open`, `confirmed`, `closed` |
| `result` ? | `FALL`, `NOT_FALL`, `CHECKED`. 확인 전 null |
| `emrPatientId` ?, `tagId` ? | 환자 미확인 경보면 환자 null. 앱이 방문 태그로 맞출 때 `tagId` 를 쓴다 |
| `occurredAt` | 발생 시각 |
| `zoneId` ? | 구역(도면 구역 ID). 위험 구역 접근은 다가간 위험 구역(예: `staff-only`), 낙상 계열은 넘어진 곳(경보를 만들 때 태그가 있던 구역, 예: `toilet`. 배정 병실 `roomLabel` 과 다를 수 있음, 위치를 모르면 null). 패턴 변화는 null |
| `roomLabel` ?, `bedNo` ? | 발생 당시 병실·침상 |
| `evidence` ? | 근거 문구. 위험 구역 접근은 예) "관계자 외 출입 금지 출입문 2.1 m 접근". 낙상은 null |
| `arrivedBy` ?, `arrivedAt` ? | 첫 방문 간호사·시각 |
| `closedAt` ? | 종료 시각. 있으면 웹이 열린 경보에서 뺀다 |
| `draftId` ? | 지금은 항상 null |
| `confirmedOnSite` ? | 확인 간호사가 방문 기록이 있었는지. 확인 전 null |

## 13. 내부 수신(게이트웨이)

출처: `fall/controller/SensorBatchController.java`, `fall/controller/UwbRangeController.java`, `fall/controller/MmwaveController.java`, `fall/config/FallConfig.java`, `fall/dto/*`

병동 게이트웨이(C33)가 병동 Wi-Fi 에서 HTTPS 로 부른다. Nginx 가 이 세 경로만 밖에 연다. 세 API 모두 저장·처리 결과와 상관없이 정상 형식이면 200 을 준다.

| 메서드 | 경로 | 설명 | 인증 | 호출하는 쪽 |
|---|---|---|---|---|
| POST | `/api/internal/sensor-batches` | 태그 가속도 묶음 수신(FD-01). 받은 뒤 낙상 AI 로 판정한다 | 키:GATEWAY | 게이트웨이 C33 |
| POST | `/api/internal/uwb-ranges` | 앵커 UWB 거리 묶음(시험용). 저장하지 않고 MQTT `nightingale/ranges` 로 위치 서버에 넘긴다 | 키:GATEWAY | 앵커 C33 |
| POST | `/api/internal/mmwave` | mmWave(C4001) 사람 있음/없음 보고. 낙상 경보 확인에 쓴다 | 키:GATEWAY | 앵커 A(C33) |

### POST /api/internal/sensor-batches

요청

```json
{
  "gatewayId": "c33-01",
  "clockSynced": true,
  "accel": [
    {
      "tagId": "patient-tag-01",
      "bootId": "b-7f3a",
      "placement": "chest_left",
      "rangeG": 8,
      "lastSampleRxAtMs": 1762995723456,
      "battery": 80,
      "samples": [ { "seq": 1201, "tMs": 240100, "ax": 0.01, "ay": -0.98, "az": 0.12 } ],
      "uwb": [ { "ms": 240090, "status": 0, "distanceCm": 213 } ]
    }
  ]
}
```

| 필드 | 설명 |
|---|---|
| `gatewayId` | 보낸 게이트웨이 |
| `clockSynced` | 게이트웨이 시계가 NTP 로 맞았는지. false 면 `lastSampleRxAtMs` 를 믿지 않는다 |
| `accel[]` | 1개 이상. 태그별 묶음 |
| `accel[].tagId`, `bootId`, `placement` | 필수. `tagId` 는 등록된 장치 코드. 재부팅하면 `bootId` 가 바뀌고 `seq` 가 다시 시작한다 |
| `accel[].rangeG` | 필수. 측정 범위(±g) |
| `accel[].battery` | 0~100 또는 null |
| `accel[].samples[]` | 필수. `{seq, tMs, ax, ay, az}`. `seq` 오름차순. 태그당 500개까지 받는다 |
| `accel[].uwb[]` | 선택. 시험용 측거 `{ms, status, distanceCm}`. 저장하지 않는다 |

응답 200

```json
{ "results": [ { "tagId": "patient-tag-01", "bootId": "b-7f3a", "status": "STORED", "inserted": 50, "duplicates": 0, "ackSeq": 1250 } ] }
```

| `status` | 뜻 |
|---|---|
| `STORED` | 저장함. 전부 중복이어도 이 값 |
| `TRUNCATED` | 500개를 넘어 앞부분만 저장함. `ackSeq` 다음부터 다시 보낸다 |
| `UNKNOWN_DEVICE` | 등록되지 않은 태그. 저장하지 않음 |
| `INVALID` | 순번이 오름차순이 아님. 저장하지 않음 |

게이트웨이는 상태와 상관없이 태그별 `ackSeq` 이하를 버퍼에서 지운다. 같은 태그는 앞 요청의 응답을 받은 뒤 다음 묶음을 보낸다.

### POST /api/internal/uwb-ranges

요청 `{gatewayId, ranges:[{anchorId, tagId, ms, status, distanceCm}]}`. `ranges` 는 최대 200개다. `status` 0 이 성공이고 실패면 `distanceCm` 이 65535 다. 응답 `{ "accepted": 12 }`.

### POST /api/internal/mmwave

요청 `{gatewayId, sensorId, present, changes:[{ageMs, present}]}`. `changes` 는 지난 보고 뒤 바뀐 순간이고 오래된 것부터 최대 50개다. `ageMs` 는 보낼 때 기준 몇 ms 전인지다. 응답 `{ "drops": 1 }`(사람 있음 → 없음으로 바뀐 수).

`nightingale.fall.mmwave.gate` 가 켜져 있으면 가속도 낙상 판정이 이 바뀜으로 확인될 때만 낙상 경보를 만든다.

## 14. 위치

위치는 HTTP 로 받지 않는다. 아래 흐름으로 들어온다.

```
앵커 C33 ─ POST /api/internal/uwb-ranges ─▶ 백엔드 ─ MQTT nightingale/ranges ─▶ 위치 서버
위치 서버 ─ MQTT nightingale/positions ─▶ 백엔드 ─ WebSocket position.updated ─▶ 대시보드·앱
```

- 메시지 형식은 17절 MQTT 를 본다.
- 클라이언트는 위치를 스냅샷 `positions[]`, `position.updated`, `GET /api/patients/{id}` 의 `position` 으로 받는다.
- 위치 팀 없이 넣어 볼 때는 시연 입구 `POST /api/internal/dev/positions` 를 쓴다(15절).

출처: `positioning/MqttPositionSubscriber.java`, `positioning/PositionReport.java`, `fall/service/UwbRangePublisher.java`

## 15. 시연·재생(REPLAY)

출처: `dev/*.java`, `fall/controller/DevSensorBatchController.java`, `safety/DevAlertController.java`, `behavior/DevBehaviorController.java`, `dev/DevConfig.java`

`nightingale.dev.enabled=true` 일 때만 열린다. 운영 기본값은 false 다(`NIGHTINGALE_DEV_ENABLED`). 켜면 `REPLAY_SERVICE_KEY` 가 있어야 기동한다. Nginx 가 밖에서 막으므로 서버 안에서만 부른다.

| 메서드 | 경로 | 설명 | 인증 | 호출하는 쪽 |
|---|---|---|---|---|
| POST | `/api/internal/dev/sensor-batches` | 기록한 가속도 재생(FD-01R). 본문·응답은 FD-01 과 같고 출처가 REPLAY | 키:REPLAY | 재생 도구 |
| POST | `/api/internal/dev/alerts` | 낙상 판정 없이 경보 생성. 201 | 키:REPLAY | 재생 도구, 시험 |
| POST | `/api/internal/dev/positions` | 가짜 위치 넣기(API-09). MQTT 위치와 같은 처리, `replay: true` | 키:REPLAY | 재생 도구 |
| POST | `/api/internal/dev/patterns` | 이상행동 판정 넣기(BHV-03). `pattern.detected`(replay) | 키:REPLAY | 재생 도구 |
| POST | `/api/internal/dev/emr/refresh?wardId=` | EMR 명단 즉시 다시 읽기(API-11). 바뀐 환자는 `patient.changed`(EMR_SYNC) | 키:REPLAY | 시연 진행자 |
| POST | `/api/internal/dev/behavior/daily-mobility` | 태그·날짜별 하루 집계 직접 넣기 | 키:REPLAY | 시연 진행자 |
| POST | `/api/internal/dev/behavior/scenario` | 정상 n일 + 하락 시나리오 생성, 선택해서 판정까지 | 키:REPLAY | 시연 진행자 |
| POST | `/api/internal/dev/behavior/run?day=` | 02:00 하루 집계·판정 작업을 지금 실행. `day` 생략 시 어제 | 키:REPLAY | 시연 진행자 |

- `positions`·`patterns` 는 한 건(`{}`) 또는 배열(`[]`, 최대 1000건)을 받는다. 한 건이라도 모양이 틀리면 전체를 400 으로 거절한다. 버려진 건은 200 안의 건별 `outcome` 으로 알려 준다.
- `positions` 본문은 MQTT 위치 메시지(17절)와 같다.
- `alerts` 요청: `{eventId?, type(FALL·FALL_SUSPECT·BEHAVIOR·EXIT_APPROACH), tagId?, emrPatientId?, wardCode, roomName?, bedNo?, fallHighRisk?, deviceSerial?, occurredAt?, payload?}`

## 16. Mock EMR

출처: `backend/mock-emr/src/main/java/com/ssafy/nightingale/mockemr/**`, `backend/mock-emr/README.md`

시연용 가짜 EMR 이다. 별도 Spring 앱이고 포트 8091 이다. 백엔드는 docker 내부망에서 `http://mock-emr:8091` 로 부른다. 밖에서는 `https://server.example.com/mock-emr/` 아래로 열린다(Nginx 비밀번호, 경로 앞의 `/mock-emr` 를 떼고 넘긴다). Mock EMR 자체에는 인증이 없고 간호기록 저장만 `X-API-KEY` 를 본다.

| ID | 메서드 | 경로 | 설명 | 인증 | 호출하는 쪽 |
|---|---|---|---|---|---|
| MEMR-01 | POST | `/api/auth/verify` | 아이디·비밀번호 확인 → 직원 정보. 토큰은 만들지 않는다 | 없음 | 백엔드(로그인) |
| MEMR-02 | GET | `/api/patients?wardId=` | 입원 환자 명단. 퇴원 제외, 병실·침상 순 | 없음 | 백엔드 |
| MEMR-03 | GET | `/api/patients/{emrPatientId}` | 환자 한 명. 퇴원 환자도 준다 | 없음 | 백엔드 |
| MEMR-04 | PATCH | `/api/patients/{emrPatientId}` | 병실·침상·낙상 고위험·입원 상태 중 보낸 값만 변경 | 없음 | Mock EMR 화면, 시연 진행자 |
| MEMR-05 | POST | `/emr/nursing-records` | 간호기록 저장. 처음이면 201, 같은 `externalId` 면 200 | `X-API-KEY` | 백엔드(EMR 전송) |
| MEMR-06 | GET | `/emr/nursing-records?emrPatientId=` | 환자별 간호기록 목록. 최신순. 받은 기록과 시드 기록(source EMR) | 없음 | Mock EMR 화면, 백엔드(환자 EMR 간호기록 목록) |
| MEMR-07 | GET | `/health` | `{"status":"UP"}` | 없음 | compose |
| MEMR-08 | GET | `/api/staff?wardId=` | 병동 직원 명단. 비밀번호·loginId 제외 | 없음 | 백엔드(스냅샷 간호사) |
| - | POST | `/admin/reset` | 받은 간호기록 삭제, 환자를 시드 값으로, 간호기록 시드 다시 넣기. Mock EMR 전용. 화면 버튼 없음 | 없음 | 서버 안 curl, Mock EMR Swagger |
| - | GET | `/` | 입원 환자 명단 화면 | 없음 | 브라우저 |
| - | GET | `/patients/{emrPatientId}` | 환자 정보·받은 간호기록 화면 | 없음 | 브라우저 |

주요 형식

| API | 요청 | 응답 |
|---|---|---|
| MEMR-01 | `{loginId, password}` | `{staffId, name, role(NURSE·HEAD_NURSE), wardId}` |
| MEMR-02·03 | - | `{emrPatientId, wardId, name, birthDate, sex, roomName, bedNo, fallHighRisk, diagnosis, admittedAt, status, updatedAt}` |
| MEMR-05 | `{externalId, emrPatientId, authorStaffId, recordedAt, templateType, fields:[{key, value}], source}` | `{recordId, createdAt}`. `recordId` 는 `EMR-REC-1001` 부터 |

오류는 Problem Detail + `code` 다(`LOGIN_FAILED` 401, `API_KEY_INVALID` 401, `VALIDATION_FAILED` 400, `PATIENT_NOT_FOUND` 404, `EXTERNAL_ID_CONFLICT` 409). 백엔드와 code 이름 체계가 다르다. 간호기록 저장은 키를 본문보다 먼저 본다.

## 17. MQTT

브로커는 서버 안 Mosquitto(`tcp://mosquitto:1883`)다. 포트를 밖에 열지 않는다. 익명 접속을 막고 계정 2개만 쓴다.

| 토픽 | 발행 | 구독 | QoS | 용도 |
|---|---|---|---|---|
| `nightingale/ranges` | 백엔드(`backend`) | 위치 서버(`positioning`) | 백엔드 발행 0, 위치 서버 구독 0 | 앵커가 보낸 UWB 거리를 위치 서버로 넘김 |
| `nightingale/positions` | 위치 서버(`positioning`) | 백엔드(`backend`) | 위치 서버 발행 1, 백엔드 구독 1 | 계산한 위치 |

`nightingale/ranges` 메시지(앵커·태그 한 묶음)

```json
{
  "anchor_id": "A", "tag_id": "patient-tag-01", "gateway_id": "c33-02", "received_at_ms": 1762995723456,
  "ranges": [ { "ms": 240090, "status": 0, "distance_cm": 213 } ]
}
```

`nightingale/positions` 메시지(한 건 `{}` 또는 배열 `[]`)

```json
{
  "target_id": "patient-tag-01", "target_kind": "patient_tag",
  "x_m": 3.412, "y_m": 7.905, "zone_id": "room-101",
  "state": "valid", "measured_at_ms": 1762995723400,
  "age_ms": 56, "anchor_ids": ["A", "B", "C"], "method": "trilat3", "config_version": "lab-2026-11-09-v4"
}
```

| 필드 | 설명 |
|---|---|
| `target_id` | 필수. 장치 코드. 백엔드는 등록된 환자 태그만 쓴다 |
| `target_kind` | 필수. `patient_tag` \| `nurse_phone`. 간호사 폰은 버린다 |
| `x_m`, `y_m`, `zone_id` | 지도 좌표(m)와 구역. `state` 가 `unknown` 이면 셋 다 null, 그 외에는 `x_m`·`y_m` 필수 |
| `state` | 필수. `valid`, `degraded`, `stale`, `unknown` |
| `measured_at_ms` | 필수. 측정 시각(epoch ms). 이미 받은 것보다 오래되면 버린다 |
| `age_ms`, `anchor_ids`, `method`, `config_version` | 참고용. 백엔드는 무시한다 |

- 백엔드는 모양이 틀린 메시지를 경고만 남기고 넘긴다. 브로커가 끊기면 스스로 다시 붙는다.
- 위치 서버는 0.5초마다 낸다. `unknown` 은 한 번만 내고 거리가 다시 올 때까지 내지 않는다.

출처: `infra/mosquitto/acl`, `infra/compose.yaml`, `positioning/MqttPositionSubscriber.java`, `fall/service/UwbRangePublisher.java`, `backend/positioning-service/posserver/service.py`

## 18. 위치 서버

`backend/positioning-service` (Python). HTTP API 가 없다. MQTT 로만 입출력한다(17절). 도면은 이미지 안의 공통 도면 파일(`LAYOUT_PATH`)을 읽는다.

| 방향 | 토픽 | 설명 |
|---|---|---|
| 구독 | `nightingale/ranges` | 태그·앵커별 최근 1초 거리로 위치 계산 |
| 발행 | `nightingale/positions` | 0.5초마다 태그별 위치 |

출처: `backend/positioning-service/posserver/service.py`, `backend/positioning-service/README.md`

## 19. 낙상 AI

`backend/fall-ai` (Python, FastAPI). 서버 안 docker 내부망 `http://fall-ai:8000` 에서만 열린다. 인증이 없다. 백엔드가 가속도를 받은 뒤 부른다.

| 메서드 | 경로 | 설명 | 인증 | 호출하는 쪽 |
|---|---|---|---|---|
| GET | `/health` | `{status, modelVersion, threshold, input:{rawHz, windowS, modelHz}}` | 없음 | 컨테이너 HEALTHCHECK |
| POST | `/v1/score` | 가속도 창 하나의 낙상 점수(FD-02) | 없음 | 백엔드(`fall/scoring/HttpFallScorer.java`) |

### POST /v1/score

요청

```json
{
  "tagId": "patient-tag-01", "bootId": "b-7f3a", "placement": "chest_left", "rangeG": 8,
  "samples": [ { "seq": 1201, "tMs": 240100, "ax": 0.01, "ay": -0.98, "az": 0.12 } ]
}
```

응답 200

```json
{
  "modelVersion": "harnet5-h3@20261103-1200", "threshold": 0.8, "score": 0.93, "windowEndTMs": 250100,
  "evidence": [], "accelQuality": { "missingRatio": 0.0, "saturatedRatio": 0.0 }
}
```

- `samples` 는 2개 이상이다. 창이 짧으면 422 다.
- `threshold` 는 서버 환경 변수 `FALL_AI_THRESHOLD`(운영 0.8) 값을 그대로 싣는다. 판정은 백엔드가 한다.

출처: `backend/fall-ai/serve/app.py`, `backend/fall-ai/README.md`
