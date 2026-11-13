# 차팅 API 연동·검증

현재 구현과 Swagger(`/swagger-ui.html`, `/v3/api-docs`)를 기준으로 한 연동 순서다. 모든 경로는 NURSE JWT가 필요하다.

## 구술에서 EMR까지

1. `POST /api/audio-assets`로 업로드 URL을 받는다.
2. 응답의 URL과 헤더로 음성을 PUT한다.
3. `POST /api/audio-assets/{audioAssetId}/complete`로 크기·형식·체크섬 검증을 끝낸다.
4. `POST /api/captures`로 READY 음성과 발화를 접수한다. 응답은 `202`이며 초안은 비동기로 생성된다.
5. `GET /api/captures/{captureId}/draft`를 약 1초 간격, 최대 30초 조회한다. 생성 전에는 `draftId=null`이다.
6. `GET /api/drafts/{draftId}`로 검토하고 필요하면 환자와 필드를 수정한다.
7. `POST /api/drafts/{draftId}/confirm`으로 확정한다. 확정 뒤 EMR 전송은 비동기로 진행된다.
8. 초안 조회 또는 이력에서 `SENDING → SENT`, 실패 시 `SEND_FAILED` 또는 `SEND_UNKNOWN`을 확인한다.

`FALL_FOLLOWUP` 접수에는 낙상 계열 `alertId`가 필수다. 함께 보낸 `visitId`의 방문이 낙상에 대응한 방문(낙상 순간 곁에 있었거나 낙상 뒤 그 환자·태그에 처음 온 방문)일 때만 후속 기록이 되고, 아니면 `ROUNDING`으로 저장한다(경보가 열려 있어도 나중 방문 구술은 붙지 않는다). 초안 확정 시 경보도 `FALL/CLOSED`가 된다. 오경보는 초안 폐기가 아니라 경보 확인 API에 `NOT_FALL`을 보내 서버가 미확정 후속 기록을 정리하게 한다.

## 경로 목록

| 기능 | 경로 | 정상 응답 |
| --- | --- | --- |
| 음성 업로드 발급 | `POST /api/audio-assets` | `200` |
| 음성 업로드 완료 | `POST /api/audio-assets/{id}/complete` | `200` |
| 음성 재생 URL | `GET /api/audio-assets/{id}/playback` | `200` |
| 구술 접수 | `POST /api/captures` | `202` |
| 접수의 초안 조회 | `GET /api/captures/{id}/draft` | `200` |
| 받아쓰기 재처리 | `POST /api/dictations/{captureId}/resolve` | `202` |
| 환자별 작업 초안 | `GET /api/drafts` | `200` |
| 차팅 이력 | `GET /api/drafts/history` | `200` |
| 초안 검토 | `GET /api/drafts/{id}` | `200` |
| 환자 교정 | `PATCH /api/drafts/{id}/patient` | `200` |
| 필드 수정 | `PATCH /api/drafts/{id}/fields` | `200` |
| 초안 확정 | `POST /api/drafts/{id}/confirm` | `200` |
| 초안 폐기 | `POST /api/drafts/{id}/discard` | `200` |
| 수동 복사 완료 | `POST /api/drafts/{id}/copied` | `200` |
| EMR 재전송 | `POST /api/drafts/{id}/resend` | `202` |
| 직접 간호기록 | `POST /api/nursing-records` | `201` |
| 방문 시작·종료 | `POST /api/visits`, `POST /api/visits/{id}/end` | `201`, `200` |

## 재시도 기준

| 요청 | 재시도 방법 |
| --- | --- |
| 업로드 URL 발급 | 일반 재시도는 같은 `clientUploadId`와 같은 파일 정보로 호출한다. PENDING이면 새 URL, READY면 기존 상태를 받는다. `CHARTING_AUDIO_EXPIRED`·`CHARTING_AUDIO_FAILED`·`CHARTING_AUDIO_UPLOAD_ID_REUSED`는 새 `clientUploadId`로 다시 올리고, 초안 폐기인 `CHARTING_AUDIO_DELETED`는 다시 만들지 않는다. |
| 업로드 완료 | 같은 요청을 다시 보낼 수 있다. 업로드 전 `409`와 저장소 `503`은 재시도한다. `CHARTING_AUDIO_FAILED`·24시간 미접수 만료(`CHARTING_AUDIO_EXPIRED`)만 새 `clientUploadId`로 시작한다. 초안 폐기(`CHARTING_AUDIO_DELETED`)는 다시 만들지 않는다. |
| 구술 접수 | 같은 직원이 같은 `clientCaptureId`로 재전송하면 최초 `captureId`를 받는다. `CHARTING_AUDIO_EXPIRED`이면 `clientCaptureId`는 유지하고 새 `clientUploadId`로 음성을 다시 올린 뒤 접수한다. `CHARTING_AUDIO_DELETED`이면 폐기된 기록이 되살아나지 않도록 중단한다. |
| 초안 수정·확정·폐기 | 최신 `version`을 사용한다. `409`면 초안을 다시 조회한 뒤 사용자에게 충돌을 알린다. |
| EMR 자동 전송 | 서버가 재시도한다. `SEND_UNKNOWN`만 `/resend`할 수 있으며 같은 `externalId`를 유지한다. `SEND_FAILED`는 수동 복사 대상이다. |
| 직접 간호기록 | `503`이면 내용을 바꾸지 않고 같은 `clientRecordId`로 재전송한다. 새 ID를 사용하면 중복될 수 있다. |

오류 응답은 Problem Detail이며, 클라이언트는 HTTP 상태뿐 아니라 `code`를 함께 처리한다. 상세 오류 코드와 요청·응답 예제는 Swagger가 기준이다.

## 검증

차팅 API의 정상·오류·멱등·동시성·EMR 재시도와 OpenAPI 경로는 기존 통합 테스트에서 검증한다.

```powershell
Push-Location backend
.\gradlew.bat test --tests "com.ssafy.nightingale.charting.*" --tests "com.ssafy.nightingale.charting.send.*"
.\gradlew.bat build
Pop-Location
```

수동 연동은 `fixtures/capture-create-request.json`을 시작점으로 사용한다. 예제의 `audioAssetId`는 실제 업로드 완료 응답 값으로 교체한다.
