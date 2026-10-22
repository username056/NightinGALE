# 화재 알림(FCM) 조사

Jira: [S15P31C101-82] [BE] 화재 알림(FCM) 조사 (에픽 S15P31C101-78 관제 서버)

화재 신고가 들어왔을 때 관제 서버가 건물 안 앱 사용자에게 FCM 푸시를 보내는 방식을 조사했다. FCM 자체의 우선순위·전송 제약과 앱이 푸시로 깨어날 때의 Android 제약(01), 그리고 "누구에게 보낼지"를 서버가 정하는 방식(02)으로 나눴다. 기준 설계는 dev 브랜치 `docs/개발_계획서_초안.md`(5.1 FR-01·FR-02, 8.5 AP2, 8.6 B2·B9, 9.7, 10.1, 18.4)이고, 각 문서 끝에 그 설계와 맞춘 결론을 적었다. 조사일 기준 2026-10.

| 폴더 | 하위 작업 | 한 줄 결론 |
|---|---|---|
| [01-fcm-high-priority-constraints](01-fcm-high-priority-constraints/README.md) | S15P31C101-96 FCM 고우선순위 메시지·전송 제약 | data-only + HIGH로 보내되 매번 보이는 알림을 게시해야 강등을 피한다. FGS는 `connectedDevice`, TTL은 짧게, 전달 보장이 없으니 첫 상태 업로드를 ACK로 쓴다 |
| [02-building-targeted-alert](02-building-targeted-alert/README.md) | S15P31C101-97 건물 내 사용자 대상 알림 발송 방식 | "남은 인원"을 세려면 서버가 대상 목록을 가져야 한다. 데모는 건물 등록 + 서버 토큰 목록 발송, 실서비스는 지오펜스로 보강. 토픽은 쓰지 않는다 |

## 계획서에 반영할 것 (요약)

| 대상 | 내용 | 근거 |
|---|---|---|
| 5.1 FR-01, 10.1 total 식 | "반경 안 앱 사용자"를 "그 건물에 등록한 앱 사용자"로 바꾼다. 위치 권한 없이 대상 목록을 서버가 쥔다 | 02 |
| 5.1 FR-02, 9.7 | 등록 API에 `buildingId`를 추가하고 `PUT/DELETE /api/persons/me/building`을 둔다. `response`에 "건물 밖에 있음"을 추가하고 관제자가 결과 5로 처리한다 | 02 |
| 9.7 푸시 메시지 | 3종 모두 data-only + `priority=HIGH`. TTL INCIDENT 600s / CONFIRMED 300s / INCIDENT_CLOSED 3600s, ttl=0 금지. 앱은 메시지 순서가 아니라 서버 상태 조회(`/api/persons/me/state`)로 상태를 정한다 | 01 |
| 8.6 B9 | 토픽 대신 토큰 목록을 `sendEachForMulticast`(500개 단위)로 보낸다. `UNREGISTERED` 토큰은 비활성화, `UNAVAILABLE`·`INTERNAL`은 지수 백오프 재시도 | 01, 02 |
| 8.5 AP2 | `onMessageReceived`에서 우선순위 확인 → 전체 화면 알림 게시 → `connectedDevice` FGS 시작(try-catch). 실패하면 알림 탭으로 시작 | 01 |
| 13.1 SCR-A2, 17.3 | 설치 확인에 `canUseFullScreenIntent()`, 알림 채널 `IMPORTANCE_HIGH`, 삼성 절전 예외를 넣는다 | 01 |
| 결정 필요 | firebase-messaging 25.1.0(2026-06)부터 등록 토큰 API가 deprecated되고 FID 기반 등록이 권장된다. 새로 만드는 앱이니 FID로 갈지 정한다 | 01 |
| 18.4 | 데모는 위치 권한을 쓰지 않는다고 명시. 실서비스에서 지오펜스·위치 판정을 쓰면 백그라운드 위치 권한, Play 위치 권한 선언, 위치정보법 동의·신고가 필요하다 | 02 |
