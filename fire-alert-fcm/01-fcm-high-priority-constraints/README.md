# FCM 고우선순위 메시지·전송 제약 조사

Jira: S15P31C101-96

화재 접수 시 서버가 건물 내 인원의 Android 앱을 FCM으로 깨워 전체 화면 알림과 포그라운드 서비스(FGS)를 띄우는 흐름에서, FCM 서버 API·우선순위·할당량·클라이언트 제약을 공식 문서 기준으로 정리한다.
조사일 기준은 2026-10이다. 출처에서 확인하지 못한 항목은 "(확인 필요)"로 표시한다.

## 0. 요약

| 항목 | 결론 |
|---|---|
| 서버 API | HTTP v1 + OAuth2 서비스 계정. 레거시 API는 이미 종료됨 |
| 메시지 형태 | data-only + `android.priority = HIGH` |
| 우선순위 유지 조건 | 고우선순위 메시지마다 사용자에게 보이는 알림을 게시해야 한다. 그렇지 않으면 NORMAL로 강등된다 |
| FGS 시작 | 고우선순위 FCM 수신은 Android 12+ 백그라운드 FGS 시작 예외에 해당한다. 단, 강등되면 예외가 사라진다 |
| FGS 타입 | BLE 광고·UWB 레인징은 `connectedDevice`. `location` 타입은 백그라운드 위치 권한 없이 백그라운드에서 생성할 수 없다 |
| 전체 화면 알림 | Android 14+에서 Play 설치 앱은 통화·알람 앱이 아니면 권한이 회수된다. `canUseFullScreenIntent()` 확인 후 설정 화면 유도 |
| 전달 보장 | FCM은 전달·순서를 보장하지 않는다. 앱의 수신 ACK와 폴링 폴백으로 보완한다 |
| 신규 변경 | 2026-06부터 Android SDK에서 등록 토큰 API가 deprecated되고 FID(Firebase Installation ID) 기반 등록이 권장된다 |

## 1. FCM HTTP v1 API와 Admin SDK

### 1.1 엔드포인트·인증

| 항목 | 내용 |
|---|---|
| 엔드포인트 | `POST https://fcm.googleapis.com/v1/projects/{project_id}/messages:send` |
| 인증 | OAuth2 액세스 토큰(Bearer). 스코프 `https://www.googleapis.com/auth/firebase.messaging` |
| 자격 증명 | 서비스 계정 JSON 키. ADC가 `GOOGLE_APPLICATION_CREDENTIALS` 환경 변수를 먼저 확인한다. 문서는 코드에 경로를 넣는 것보다 환경 변수 방식을 "strongly recommended"로 안내한다 |
| 액세스 토큰 | 단기 토큰이며 만료 시 라이브러리가 자동 갱신한다(구체 수명은 해당 문서에 없음, 일반적으로 1시간 (확인 필요)) |
| 교차 프로젝트 전송 | 대상 프로젝트에 Firebase Cloud Messaging API Admin 역할 필요 |

### 1.2 레거시 API 종료

| 대상 | 일정 |
|---|---|
| 레거시 HTTP/XMPP 전송 API | 2023-06-20 deprecated, 2024-07-22부터 종료 시작(제3자 자료 기준, 공식 페이지에서 직접 확인 못 함 (확인 필요)) |
| 배치 전송 엔드포인트(`sendAll`/`sendMulticast`가 쓰던 batch API) | 레거시와 함께 종료된 것으로 알려짐 (확인 필요). 현재 공식 예제는 `sendEach`/`sendEachForMulticast`만 사용한다 |
| InstanceId 서버 API, 디바이스 그룹 | 2026-09 deprecated, 2027-01-01 이후 신규 사용 불가, 2027-09-29 폐기 |
| Admin SDK 최소 버전(위 폐기 대응) | Java 9.11.0 이상 권장 |

본 프로젝트는 신규 구현이므로 레거시 API는 고려 대상이 아니다. 디바이스 그룹(`notification_key`)도 쓰지 않는다.

### 1.3 메시지 구조: notification vs data

| 구분 | notification 메시지 | data 메시지 |
|---|---|---|
| 백그라운드 수신 | SDK가 시스템 트레이에 표시, `onMessageReceived` 호출 안 됨 | 항상 `onMessageReceived` 호출 |
| 포그라운드 수신 | 콜백에서 처리 | 콜백에서 처리 |
| collapse 여부 | 항상 collapsible, `collapse_key` 무시 | 기본 non-collapsible |
| 앱 제어 | 낮음(FSI, FGS 시작 불가) | 완전 제어 |
| 페이로드 | 4096 B(키+값 합산). 토픽 메시지는 2048 B | 동일 |

- 예약 키: `from`, `message_type`, `google.`/`gcm.`/`gcm.notification.` 접두사 키는 data에 쓸 수 없다.
- 본 프로젝트 페이로드(`{"type":"INCIDENT","incidentId":12,"anonId":"0001A2B3"}`)는 100 B 미만이라 크기 제약은 문제가 없다. data 값은 문자열이어야 하므로 `incidentId`도 문자열로 보낸다.
- Android Q+ 에서는 HTTP v1로 보낸 notification 메시지가 기본으로 Google Play 서비스에 위임(proxy) 표시된다. data-only 메시지를 쓰면 무관하다.

v1 요청 예시(data-only, 고우선순위):

```json
{
  "message": {
    "token": "<등록 토큰 또는 FID>",
    "data": { "type": "INCIDENT", "incidentId": "12", "anonId": "0001A2B3" },
    "android": { "priority": "HIGH", "ttl": "600s" }
  }
}
```

### 1.4 Firebase Admin SDK (Java)

| 메서드 | 내용 |
|---|---|
| `send(Message)` | 단건. 응답은 `projects/{id}/messages/{id}` 형식 ID |
| `sendEach(List<Message>)` | 서로 다른 메시지 최대 500개. 토큰·FID·토픽 혼합 가능 |
| `sendEachForMulticast(MulticastMessage)` | 같은 메시지를 최대 500개 대상에. 응답 순서가 입력 순서와 같아 실패 대상 매핑 가능 |
| `sendAll`, `sendMulticast` | 구 배치 API 기반으로 deprecated (확인 필요: 정확한 deprecated 버전) |
| 등록 토큰 지정(`setToken`, `addAllTokens`) | 2026 문서에서 FID 지정 방식 대비 deprecated 표시 |

- v1 API를 직접 호출할 경우 토큰마다 별도 HTTP 요청이 필요하다. 다건은 Admin SDK 사용이 권장된다.
- `sendEach*`는 내부적으로 메시지 수만큼 요청을 보내며, 결과의 `BatchResponse`에서 개별 실패를 확인해야 한다.

### 1.5 토픽 메시징

| 항목 | 제한 |
|---|---|
| 조건식(condition) | 최대 5개 토픽 조합 |
| 앱 인스턴스당 구독 | 최대 2,000개 토픽 |
| 토픽당 구독자 | 제한 없음 |
| 동시 팬아웃 | 프로젝트당 1,000개. 초과 시 거부 또는 지연 |
| 팬아웃 속도 | 보장 없음(프로젝트당 10,000 QPS가 드물지 않다고만 기술) |
| 구독 변경 | 프로젝트당 3,000 QPS, 배치 구독/해제 요청당 1,000개 |
| 페이로드 | 2048 B |

건물별 토픽을 쓸 수도 있지만, 팬아웃 지연·구독 관리(입퇴장 시마다 구독 변경) 부담이 있고 서버가 이미 건물 내 인원을 알고 있으므로 토큰(FID) 직접 지정이 적합하다.

## 2. 메시지 우선순위와 전송 제약

### 2.1 HIGH vs NORMAL

| 구분 | NORMAL (기본값) | HIGH |
|---|---|---|
| 전달 | 기기가 깨어 있으면 즉시, Doze 중이면 Doze 해제까지 지연 가능 | 즉시 전달 시도, 잠든 기기를 깨움 |
| 처리 | 수 초 | 수 초(조금 더 길다), "매우 제한된 네트워크 접근" 허용 |
| 추가 작업 | 일반 WorkRequest | 수신 직후 예약한 expedited job은 짧은 예외 적용 |
| FGS 시작 | 불가(Android 12+ 백그라운드) | 예외로 허용 |

설정은 Admin SDK/REST에서 `"android": {"priority": "high"}`. 콘솔 전송은 Android 전용 필드를 지원하지 않는다.

### 2.2 우선순위 강등(deprioritization)

- 고우선순위 메시지가 사용자에게 보이는 알림으로 이어지지 않으면 FCM이 NORMAL로 강등하거나 Play 서비스로 프록시할 수 있다.
- 판단 기준은 최근 7일 동작이며 앱 인스턴스별로 독립 평가한다.
- 사용자가 알림을 꺼서 알림이 게시되지 않는 경우도 강등 사유가 된다. 즉 POST_NOTIFICATIONS 거부, 채널 차단 시 강등 위험이 있다.
- Android 13부터 standby bucket이 고우선순위 FCM 개수를 결정하지 않는다. 대신 알림 없는 고우선순위 메시지를 반복하면 강등한다. Android 12 이하는 bucket별 할당량이 있었다(minSdk 31이므로 Android 12 기기는 해당).
- 강등된 메시지를 받은 상태에서 FGS를 시작하면 `ForegroundServiceStartNotAllowedException`이 발생한다. 공식 문서는 `message.priority == RemoteMessage.PRIORITY_HIGH` 확인 후 try-catch로 시작하고, 실패 시 WorkManager로 우회하라고 안내한다.

본 프로젝트 영향: `CONFIRMED`, `INCIDENT_CLOSED`도 고우선순위로 보낸다면 매번 알림(갱신 포함)을 게시해야 한다. 알림 없이 상태만 바꾸는 메시지는 NORMAL로 보낸다.

### 2.3 Doze / App Standby / Restricted bucket

| 상태 | 영향 |
|---|---|
| Doze | 네트워크·잡·알람 지연. 유지보수 창에서만 처리. 고우선순위 FCM은 깨워서 전달 |
| App Standby bucket (Active~Rare) | Android 13+에서는 FCM 고우선순위 개수에 무관, 잡/알람 빈도에 영향 |
| Restricted bucket | 잡 하루 1회(10분 배치 세션), 알람 하루 1회. FCM 고우선순위 수치는 문서에서 확인 못 함 (확인 필요) |
| FGS 실행 중 Doze | FGS 프로세스의 네트워크 접근 유지 여부 (확인 필요, 실기기 측정 대상) |

### 2.4 할당량·속도 제한

| 항목 | 값 |
|---|---|
| 프로젝트 다운스트림 | 기본 분당 600,000 메시지(요청 수가 아닌 메시지 수). 4xx 오류도 집계(429 제외). 분 경계는 시계 정렬 아님 |
| 초과 시 | HTTP 429 `RESOURCE_EXHAUSTED`(QUOTA_EXCEEDED) |
| 기기당(Android) | 분당 240, 시간당 5,000 메시지. 상한 근처를 상시 사용하면 남용으로 표시될 수 있음 |
| collapsible 메시지 | 기기·앱당 버스트 20개, 3분마다 1개 보충. ttl=0 메시지는 이 제한 미적용 |
| 증설 | 5분 이상 80% 이상 사용 등 조건 충족 시 콘솔에서 +25%까지 요청 가능 |

본 프로젝트 규모(건물 1개, 수십~수백 명)에서는 프로젝트 할당량 문제는 없다. 기기당 제한도 사건당 메시지 2~3개 수준이라 여유가 크다.

### 2.5 TTL

| 항목 | 내용 |
|---|---|
| 범위 | 0 ~ 2,419,200초(28일) |
| 기본값 | 미지정 시 최대 4주 |
| ttl=0 | 즉시 전달할 수 없으면 저장하지 않고 폐기. 지연은 가장 짧지만 오프라인·일시 단절 기기는 못 받음 |
| 의미 | 기기가 오프라인일 때 FCM이 저장하며 재전달을 시도하는 최대 기간 |

### 2.6 collapse key

- collapsible 메시지는 미전달 상태에서 같은 키의 새 메시지로 대체된다. non-collapsible은 각각 전달된다.
- 기기당 서로 다른 collapse key는 동시에 4개까지 저장된다. 초과 시 어떤 4개가 남을지 보장 없다.
- Android 기본 collapse key는 패키지명이다.
- non-collapsible은 기기당 저장 100개 제한이 있고, 초과 시 저장분이 폐기되며 기기에 별도 알림 메시지가 온다(`onDeletedMessages()` 콜백 (확인 필요: 해당 페이지에 콜백명 미기재)).
- 순서는 보장되지 않는다. `CONFIRMED`가 `INCIDENT`보다 먼저 도착할 수 있다고 가정해야 한다.

### 2.7 전달 보장·관측

| 수단 | 내용 |
|---|---|
| 전달 보장 | 없음. 순서도 보장 안 됨 |
| BigQuery export | 메시지별 로그(백엔드 수락, 기기 SDK 전달). Google Analytics 필요, 앱 레벨 기본 비활성. Android는 `setDeliveryMetricsExportToBigQuery(true)`로 opt-in. 초기 반영 최대 48시간 |
| Aggregated delivery data (FCM Data API) | 샘플링·반올림된 집계 지표. Analytics 불필요. 실시간 판단용이 아님 |
| 권장 | 앱이 수신 즉시 서버에 ACK(상태 업로드)하고, 서버가 ACK 미수신 인원을 관제 화면에 표시 |

## 3. Android 클라이언트 측 제약

### 3.1 onMessageReceived 실행 시간

- `FirebaseMessagingService` 레퍼런스: 20초 내 완료해야 하며, 넘으면 이후 메시지 처리에도 영향을 줄 수 있다.
- 메시지 우선순위 문서: "수 초"이며 알림 렌더링 정도만 하라고 안내한다.
- 따라서 핸들러에서는 (1) 알림 게시(FSI 포함) (2) FGS 시작까지만 하고, 네트워크 업로드·BLE·UWB 초기화는 FGS 안에서 수행한다.

### 3.2 백그라운드 FGS 시작 (Android 12+, targetSdk 31+)

- 백그라운드에서 `startForegroundService()` 호출 시 `ForegroundServiceStartNotAllowedException`이 원칙이다.
- 예외 목록 중 본 프로젝트 관련 항목:

| 예외 | 활용 |
|---|---|
| 고우선순위 FCM 수신 | 주 경로. 강등 시 무효 |
| 알림 상호작용 | 사용자가 알림/FSI를 탭하면 FGS 시작 가능(보조 경로) |
| 배터리 최적화 해제 | 사용자가 앱 배터리 최적화를 끄면 예외. 설치 온보딩에서 유도할 가치가 있음 |
| `SYSTEM_ALERT_WINDOW` | targetSdk 35는 보이는 오버레이 창도 필요하여 부적합 |

- while-in-use 권한(위치·카메라·마이크·신체 센서)이 필요한 FGS는 위 예외를 만족해도 백그라운드에서 생성할 수 없다. targetSdk 34+는 생성 시점에 `SecurityException`. `checkSelfPermission()`은 백그라운드에서도 GRANTED를 반환하므로 판단에 쓸 수 없다.
- 단, `location` 타입은 `ACCESS_BACKGROUND_LOCATION`이 있으면 백그라운드에서도 생성 가능하다.

### 3.3 FGS 타입 (Android 14+, targetSdk 34+ 필수)

| 타입 | 매니페스트 권한 | 런타임 전제 | 본 프로젝트 적합성 |
|---|---|---|---|
| `connectedDevice` | `FOREGROUND_SERVICE_CONNECTED_DEVICE` | `BLUETOOTH_ADVERTISE`/`BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT`/`UWB_RANGING` 중 하나 승인 등 | BLE 광고 + UWB 레인징에 적합. while-in-use 제한 대상 아님 |
| `location` | `FOREGROUND_SERVICE_LOCATION` | 위치 서비스 켜짐 + COARSE/FINE 승인. 백그라운드 생성은 `ACCESS_BACKGROUND_LOCATION` 필요 | GPS를 쓰지 않으면 불필요. 쓰면 백그라운드 위치 권한 필요(Play 심사 부담) |
| `shortService` | 없음 | 없음 | 약 3분 제한. 부적합 |
| `dataSync` | `FOREGROUND_SERVICE_DATA_SYNC` | 없음 | 30초 업로드 자체는 맞지만, Android 15에서 실행 시간 제한(24시간 중 6시간)이 있다 (확인 필요: 해당 페이지에 미기재) |
| `remoteMessaging` | `FOREGROUND_SERVICE_REMOTE_MESSAGING` | 없음 | 메시지 앱 용도. 부적합 |

- 여러 타입을 비트 OR로 함께 선언할 수 있다. 업로드는 `connectedDevice` 서비스 안에서 수행해도 된다.
- BLE 스캔에서 위치 추론을 하지 않으면 `BLUETOOTH_SCAN`에 `neverForLocation` 플래그를 쓴다. 광고만 하면 `BLUETOOTH_ADVERTISE`로 충분하다.
- `UWB_RANGING`은 "근처 기기" 런타임 권한 그룹이다 (확인 필요: 그룹 소속).
- Android 14부터 `setOngoing(true)` 알림도 잠금 해제 상태에서는 사용자가 스와이프로 닫을 수 있다(잠금 화면, 모두 지우기에서는 유지). 알림을 닫아도 FGS는 계속 실행된다 (확인 필요).

### 3.4 전체 화면 인텐트(USE_FULL_SCREEN_INTENT)

| 항목 | 내용 |
|---|---|
| Android 13 이하 | 기본 허용 |
| Android 14 (AOSP) | 설치 시 기본 허용 상태 |
| Google Play | 통화·알람이 핵심 기능이 아닌 앱은 설치 시 권한 회수. Play Console 선언 필요. 시행 일정은 2024-05-31(Android 문서)과 2025-01-22(Play 도움말)로 출처마다 다름 |
| 확인 API | `NotificationManager.canUseFullScreenIntent()` |
| 설정 유도 | `Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT` + `package:` URI |
| 사용자 철회 | 설정 > 특수 앱 접근 > 전체 화면 인텐트 관리 |
| 권한 없이 FSI 게시 | 전체 화면 대신 헤드업 알림. 화면 꺼짐/AOD에서는 화면이 켜지고 헤드업이 60초 표시 |

- 본 프로젝트는 시연용으로 APK를 직접 설치(사이드로드)할 가능성이 높다. 이 경우 Play 회수 대상이 아니므로 기본 허용일 것으로 보이나, 공식 문서는 사이드로드를 직접 언급하지 않는다 (확인 필요). Samsung이 OEM 차원에서 별도 정책을 두는지도 (확인 필요).
- 재난 경보 앱은 Play의 자동 허용 범주(통화·알람)에 들지 않으므로, Play 배포 시에는 사용자 동의 화면이 필요하다.

### 3.5 알림 권한·채널·방해 금지

| 항목 | 내용 |
|---|---|
| POST_NOTIFICATIONS | Android 13+ 런타임 권한. 미승인 시 알림·FSI 모두 표시 안 됨 → 우선순위 강등 사유 |
| 채널 중요도 | 헤드업/FSI는 `IMPORTANCE_HIGH` 채널 필요. 채널 생성 후 앱이 중요도를 올릴 수 없고 사용자만 변경 가능 (확인 필요: FSI 동작과 중요도 관계) |
| 알림 카테고리 | `CATEGORY_ALARM` 사용 시 방해 금지 모드에서 "알람 허용" 설정에 따라 표시될 수 있음 (확인 필요) |
| DND 우회 | `NotificationChannel.setBypassDnd(true)`는 최종적으로 사용자 설정이 우선하며, 앱 단독으로 강제할 수 없음 (확인 필요). `ACCESS_NOTIFICATION_POLICY` 특수 권한으로 DND 정책 접근 가능 (확인 필요) |

### 3.6 강제 종료·제조사 배터리 정책

- 설정에서 강제 종료(force stop)된 앱은 사용자가 다시 실행할 때까지 FCM 메시지를 받지 못한다(Firebase Flutter 문서 명시). 최근 앱 화면에서 스와이프로 닫는 것은 강제 종료와 다르다 (확인 필요: Samsung 기기 동작).
- Samsung One UI "백그라운드 사용 제한"(설정 > 배터리(및 디바이스 케어) > 백그라운드 사용 제한):

| 목록 | 공식 설명 | 영향 |
|---|---|---|
| 절전 앱(Sleeping) | 백그라운드에서 간헐적으로 실행, 업데이트·알림 지연 가능 | 푸시 지연 위험 |
| 완전 절전 앱(Deep sleeping) | 백그라운드에서 실행되지 않고 열었을 때만 동작, 알림은 앱을 연 뒤에만 | 사실상 푸시 불가 |
| 절전 예외 앱(Never sleeping) | 자동 절전 대상에서 제외 | 권장 설정 |
| 사용하지 않는 앱 절전 | 일정 기간 미사용 앱 자동 절전(사용자 보고 기준 30일, 공식 수치 아님) | 평소 앱을 열지 않는 사용자에게 치명적 |

- 화재 대비 앱은 평소 거의 실행되지 않으므로 자동 절전/완전 절전으로 떨어질 위험이 크다. 온보딩에서 "절전 예외 앱" 등록과 배터리 최적화 해제(`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`)를 안내해야 한다.
- 고우선순위 FCM이 "절전 앱" 상태에서도 즉시 전달되는지는 공식 근거가 없다 (확인 필요). dontkillmyapp.com은 조사 시점에 접속되지 않아 내용을 확인하지 못했다.

## 4. 토큰(등록 식별자) 수명 주기

### 4.1 2026년 변경: 등록 토큰 → FID

| 항목 | 내용 |
|---|---|
| Android SDK | firebase-messaging 25.1.0(2026-06-16)에서 FID 기반 등록 추가, `getToken`/`deleteToken`/`onNewToken` deprecated |
| 사용 방법 | 매니페스트 `firebase_messaging_installation_id_enabled=true`, `FirebaseMessagingService.onRegistered(installationId)` 오버라이드, 자동 초기화를 끈 경우 `FirebaseMessaging.getInstance().register()` |
| 서버 | Admin SDK에서 FID 대상 지정 권장, 토큰 지정 deprecated 표시 |
| 주의 | FID API와 토큰 API를 한 앱에서 혼용하지 말 것(Flutter 문서). 토큰 종료일은 공지되지 않음 |
| 백업 복원 | 백업 복원된 인스턴스가 같은 FID를 공유하면 한쪽 등록이 다른 쪽을 지워 404 발생. `PersistedInstallation*.json`을 백업에서 제외 권장 |

본 프로젝트는 신규 구현이므로 FID 방식을 우선 검토하되, 학습 자료·예제가 대부분 토큰 기반이므로 팀 결정이 필요하다. 이하 "토큰"은 토큰/FID를 통칭한다.

### 4.2 갱신·만료

| 항목 | 내용 |
|---|---|
| 신선도 | FCM은 앱 인스턴스가 1개월 연결하지 않으면 stale로 본다 |
| 만료 | Android에서 270일 비활성 시 만료·삭제, 이후 전송 거부 |
| 타임스탬프 | 토큰 업로드 때마다 서버에 타임스탬프와 함께 저장(강력 권장) |
| 갱신 주기 | 레거시 토큰: 월 1회 갱신 권장, 주 1회보다 잦은 갱신은 이득 없음. FID+자동 초기화: SDK가 처리 |
| 토픽 | 토큰 변경 시 재구독, 1개월(또는 자체 기준) 비활성 인스턴스는 구독 해제 |

### 4.3 오류 코드와 처리

| 코드 | HTTP | 처리 |
|---|---|---|
| `UNREGISTERED` | 404 | 토큰 삭제, 재전송 금지 |
| `INVALID_ARGUMENT` | 400 | 페이로드 확인. 페이로드가 정상임이 확실하면 토큰 무효로 보고 삭제 |
| `SENDER_ID_MISMATCH` | 403 | 다른 프로젝트 토큰. 설정 확인 |
| `QUOTA_EXCEEDED` | 429 | 전송률 감소, 지수 백오프(프로젝트·토픽 초과 시 최소 1분부터) |
| `UNAVAILABLE` | 503 | 재시도. `Retry-After` 준수, 지수 백오프(1s, 2s, 4s...), 다건이면 지터 |
| `INTERNAL` | 500 | `UNAVAILABLE`과 동일 백오프, 지속 시 상태 대시보드 확인 |
| `THIRD_PARTY_AUTH_ERROR` | 401 | APNs/웹푸시 인증 문제. Android 전용이면 해당 없음 |

화재 알림은 시간이 핵심이므로 `UNAVAILABLE`/`INTERNAL` 재시도는 짧은 백오프로 수회(예: 총 30초 이내)만 수행하고, 이후는 폴링 폴백과 관제 화면의 미수신 표시에 맡긴다.

## 5. 대안·보완 채널 비교

| 수단 | 장점 | 한계 | 판단 |
|---|---|---|---|
| FCM 고우선순위 | 앱 미실행 상태에서도 깨움, 배터리 효율 | 전달 보장 없음, 강등·제조사 절전 영향 | 주 채널 |
| 폴링(앱 실행 중) | 서버 상태를 확실히 반영 | 앱/FGS가 살아 있어야 함. WorkManager 주기 작업은 최소 15분 | FGS 실행 후 30초 상태 업로드 응답으로 상태 동기화(설계 반영됨) |
| MQTT/WebSocket 상시 연결 | 낮은 지연 | 평시 상시 FGS 필요, 배터리 소모, Doze 영향 | 평시 사용 부적합 |
| 재난문자(CBS) | 앱 불필요, 지역 단위 일괄 | 행정기관 발송 채널로 프로젝트에서 사용 불가, 개인 식별·anonId 전달 불가 | 범위 외. 비교 언급만 |

## 6. 결론: 설계 반영

기준은 dev 브랜치 `docs/개발_계획서_초안.md`다.

| 대상 | 내용 |
|---|---|
| 9.7 푸시 데이터 메시지 | 3종 모두 data-only. `incidentId`는 문자열. `INCIDENT`: `priority=HIGH`, `ttl=600s`, collapse key 없음(non-collapsible). `CONFIRMED`: `HIGH`(알림 갱신을 반드시 게시), `ttl=300s`, collapse key `inc-{id}-state`. `INCIDENT_CLOSED`: `HIGH`, `ttl=3600s`, collapse key `inc-{id}-state`. 사용 키 수는 사건당 1개라 4개 제한 내 |
| 9.7 TTL 근거 | ttl=0은 Doze 해제 직전·일시 단절 기기가 영구히 못 받으므로 사용하지 않는다. 화재 상황은 수십 분 지속되므로 `INCIDENT`는 10분 내 재연결 시에도 의미가 있다. 너무 길면(기본 4주) 종료된 사건 경보가 뒤늦게 울리므로, 앱은 수신 시 서버에 사건 상태를 조회한 뒤 알람을 띄운다 |
| 9.7 순서 비보장 | `CONFIRMED`가 `INCIDENT`보다 먼저 오거나 `INCIDENT_CLOSED`만 올 수 있다. 앱은 메시지 순서가 아닌 서버 상태 조회 결과로 상태를 결정한다 |
| 8.6 B9 푸시 | 건물 내 다수 기기는 `sendEachForMulticast`(500개 단위 분할). `BatchResponse`를 순회하여 `UNREGISTERED`·(페이로드 정상 시)`INVALID_ARGUMENT` 토큰은 즉시 비활성화. `UNAVAILABLE`/`INTERNAL`은 짧은 지수 백오프+지터로 30초 이내 재시도. 토픽은 사용하지 않음 |
| 8.6 B9 수신 확인 | FCM 전달 보장이 없으므로 앱의 첫 상태 업로드를 ACK로 간주하고, 일정 시간(예: 60초) 미수신 인원을 관제 화면에 "미응답"으로 표시 |
| 8.5 AP2 푸시 깨우기 | `onMessageReceived`에서 (1) `priority == PRIORITY_HIGH` 확인 (2) FSI 알림 게시 (3) `connectedDevice` FGS 시작(try-catch). 실패 시 알림 탭으로 FGS 시작하도록 PendingIntent 구성. 업로드·BLE·UWB 초기화는 FGS 내부에서 수행 |
| 8.5 AP2 FGS 타입 | `connectedDevice` 단일 타입(BLE 광고·UWB). GPS를 쓰지 않으면 `location` 타입 미사용. 쓰려면 `ACCESS_BACKGROUND_LOCATION` 필요 |
| 11 튜닝 파라미터 | 푸시 TTL(INCIDENT 600s, CONFIRMED 300s, INCIDENT_CLOSED 3600s)과 미응답 표시 기준(60초)을 서버 .env 파라미터로 추가 |
| 9.10 비밀값 | 서비스 계정 JSON은 환경 변수(`GOOGLE_APPLICATION_CREDENTIALS` 또는 키 내용 주입)로만 제공, 저장소 커밋 금지. anonId는 사건별 발급이며 4 KB 제한·로그 노출을 고려해 최소 정보만 담음 |
| 8.6 B9, 18.4 토큰 관리 | 토큰/FID를 업로드 시각과 함께 저장하고 앱 실행 시마다 갱신. 30일 이상 미갱신은 stale, 270일은 만료로 정리. FID 방식(firebase-messaging 25.1.0+) 채택 여부를 결정. 18.4의 "마지막 접속 후 90일 삭제"가 270일 만료보다 짧으므로 90일 기준을 그대로 쓴다 |
| 13.1 SCR-A2, 17.3 권한·설치 확인 | 설치 시 순서: POST_NOTIFICATIONS → 근처 기기(BLUETOOTH_ADVERTISE, UWB_RANGING) → `canUseFullScreenIntent()` 확인 후 설정 유도 → 배터리 최적화 해제 → Samsung 절전 예외 앱 등록 안내. 알림 채널은 `IMPORTANCE_HIGH`로 최초 생성 |
| 12 예외·오류 시나리오 | 강등(알림 미게시 7일 이력), 강제 종료, Samsung 완전 절전, FSI 권한 회수(Play 배포 시)를 리스크로 명시. 시연은 사이드로드 APK 기준으로 진행하고 Play 배포는 범위 외로 둠 |

## 7. 확인 필요

- [ ] S24+/S21+에서 화면 꺼짐·Doze 상태(`adb shell dumpsys deviceidle force-idle`)에서 HIGH data 메시지 수신 지연 측정
- [ ] 같은 조건에서 `onMessageReceived` 내 FGS(`connectedDevice`) 시작 성공 여부
- [ ] 사이드로드 설치 시 One UI(Android 14/15)에서 `canUseFullScreenIntent()` 기본값
- [ ] 잠금 화면·화면 꺼짐에서 FSI 액티비티 표시 여부, 권한 없을 때 헤드업 동작
- [ ] Samsung "절전 앱" / "완전 절전 앱" / "사용하지 않는 앱 절전" 상태별 HIGH 메시지 수신 여부
- [ ] 최근 앱 스와이프 종료 후 수신 여부, 설정 강제 종료 후 미수신 확인
- [ ] FGS 실행 중 Doze 진입 시 30초 주기 업로드의 네트워크 유지 여부
- [ ] 방해 금지 모드에서 `CATEGORY_ALARM` 알림·FSI 표시 여부
- [ ] Android 15(targetSdk 35)에서 `connectedDevice` FGS 실행 시간 제한 유무
- [ ] `UWB_RANGING` 권한 그룹과 요청 UI
- [ ] FID 기반 등록(`onRegistered`)과 Admin SDK Java FID 전송 API 실제 메서드명
- [ ] 레거시 API·배치 엔드포인트 종료일 공식 출처 확인
- [ ] 고우선순위 메시지 7일 이력 강등이 테스트 반복(알림 미게시 디버그 메시지)으로 유발되는지 여부

## 8. 참고

- Firebase, Set and manage Android message priority: https://firebase.google.com/docs/cloud-messaging/android-message-priority
- Firebase, FCM Throttling and Quotas: https://firebase.google.com/docs/cloud-messaging/throttling-and-quotas
- Firebase, Best practices for FCM registration token management: https://firebase.google.com/docs/cloud-messaging/manage-tokens
- Firebase, FCM Error Codes: https://firebase.google.com/docs/cloud-messaging/error-codes
- Firebase, Troubleshooting & FAQ: https://firebase.google.com/docs/cloud-messaging/troubleshooting
- Firebase, Authorize send requests: https://firebase.google.com/docs/cloud-messaging/auth-server
- Firebase, Send a message using Firebase Admin SDK: https://firebase.google.com/docs/cloud-messaging/send-message
- Firebase, Message types: https://firebase.google.com/docs/cloud-messaging/customize-messages/set-message-type
- Firebase, Non-collapsible and collapsible messages: https://firebase.google.com/docs/cloud-messaging/customize-messages/collapsible-message-types
- Firebase, Set the lifespan of a message: https://firebase.google.com/docs/cloud-messaging/customize-messages/setting-message-lifespan
- Firebase, Topic messaging: https://firebase.google.com/docs/cloud-messaging/topic-messaging
- Firebase, Understanding message delivery: https://firebase.google.com/docs/cloud-messaging/understand-delivery
- Firebase, Get started on Android: https://firebase.google.com/docs/cloud-messaging/android/get-started
- Firebase, FirebaseMessagingService reference: https://firebase.google.com/docs/reference/android/com/google/firebase/messaging/FirebaseMessagingService
- Firebase, Receive messages in Flutter apps (강제 종료 동작): https://firebase.google.com/docs/cloud-messaging/flutter/receive
- Firebase, Android SDK Release Notes: https://firebase.google.com/support/release-notes/android
- Android, Restrictions on starting a foreground service from the background: https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- Android, Foreground service types: https://developer.android.com/develop/background-work/services/fgs/service-types
- Android, Behavior changes: Apps targeting Android 14: https://developer.android.com/about/versions/14/behavior-changes-14
- Android, Behavior changes: all apps (Android 14): https://developer.android.com/about/versions/14/behavior-changes-all
- Android, Behavior changes: all apps (Android 13): https://developer.android.com/about/versions/13/behavior-changes-all
- Android, Power management resource limits: https://developer.android.com/topic/performance/power/power-details
- Android, Receive messages reliably: https://developer.android.com/social-and-messaging/guides/communication/receiving-messages
- AOSP, Full-screen intent limits: https://source.android.com/docs/core/permissions/fsi-limits
- Google Play, Understanding foreground service and full-screen intent requirements: https://support.google.com/googleplay/android-developer/answer/13392821
- Samsung, Sleeping apps on your Galaxy device: https://www.samsung.com/us/support/answer/ANS10003442/
- 레거시 API 종료일(제3자): https://www.airship.com/docs/whats-new/2024-01-11-fcm-http-v1-api-support/
