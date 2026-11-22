# frontend — 작업 안내

간호스테이션 웹 대시보드다. 계획은 `../docs/계획서/웹_대시보드_개발계획서.md`가 기준이다. 작업 전에 읽는다. 협업 규칙은 `../CONTRIBUTING.md`(특히 3·4·4-1·5절)를 따른다.

## 지금 상태

- 계획서 8절 작업(S15P31C101-382~386, FE-01~12)을 모두 끝냈다: 경보 배너·경보음(`features/alerts/`), 병동 지도(`features/map/`), 환자 카드(`features/patients/`), 미처리·초안 패널(`features/drafts/`), 센서 연결 상태(`features/devices/`). 목은 켜지면 박OO 태그의 truth.csv 재생(305호 → 출입문)을 되풀이한다. 실제 API 연결도 끝났다(아래 계약 항목).
- 센서 연결 상태는 상단 바의 요약("센서 9/10 · 끊김 1 · 배터리 부족 1", 20% 미만)을 누르면 장치별 연결·배터리·마지막 수신을 펼친다(평소 접힘). 끊긴 장치가 위로 온다. 실측 도면의 앵커 신호(`AnchorSignals`)도 따로 카드로 두지 않고 이 펼침 아래에 넣었다. 환자 태그는 지금 환자에 연결된 것만 센다(`features/devices/inUse.ts`). 서버가 시드로 등록한 여분 태그(patient-tag-02·03)는 아무에게도 달리지 않아 보이지 않는다. 지도의 앵커·mmWave와 장치 상태는 잇지 않았다(layout id와 deviceId를 잇는 키가 정해지지 않음).
- 경보음은 `useAlertSound`가 새로 열린 경보에만 낸다(처음 화면을 열 때 이미 열린 경보는 울리지 않음). 소리가 잠겨 있으면 배너에 "소리 꺼짐"을 보인다.
- 배너·경보음·지도 마커는 아직 대응 전인 경보만 쓴다(`alerts/labels.ts`의 `needsResponse`). 후속 기록만 남은 경보(`awaitingFollowup`)는 환자 카드에 회색 "후속 기록 대기"로만 보이고 배너에는 "후속 기록 대기 n건"만 쓴다. 앱에서 "낙상 맞음"을 누르면 경보가 확인됨(CONFIRMED)이 되어 후속 기록 대기가 된다. 앱이 확인하기 전이라도 간호사가 도착(`arrivedAt`)한 낙상 경보는 후속 기록 대기로 본다(카드: "간호사 B 도착 · 후속 기록 대기"). 서버 미처리도 이 경보를 `unconfirmed_event`에서 뺀다.
- 디자인 v2(S15P31C101-611, 하위 작업 726~728, 브랜치 `feature/S15P31C101-611-frontend-design-v2`): 무대(`app/Stage.tsx`, 기준 크기는 `app/stageSize.ts`) 위에 쿼터뷰 지도를 바닥으로 깔고 상단 바·경보(왼쪽 위)·미처리·환자·범례를 유리 카드로 띄운다. 시점은 `lib/geometry.ts`의 `isoView(회전, 내려다봄)`(기본 25°·50°, `?view=` 로 비교), 환자 이름판만 화면에 세운다(`view.upright`, 겹침은 `features/map/plates.ts`). 대응할 경보가 열리면 다른 카드를 어둡게 한다. 화면 모드는 주간·자동·야간 세 칸 토글, 멀리 보기는 없앴다. 시연 패널(`features/demo/`)은 지웠고 목 `/api/dev/*`만 테스트·콘솔용으로 남겼다. 범례는 실제 서버가 보내는 것만 둔다(패턴 변화 경보·재생 배지 항목은 뺐다).
- 디자인 다듬기(611 하위 작업 805~808, 브랜치 `feature/S15P31C101-611-frontend-design-polish`): 관리자 콘솔이라 모니터 전체 화면을 가정한다.
  - 지도(805): 이름판·지도 글자는 화면 px 기준 고정 크기(`WardMap`의 `unit`, CSS `--u`). 바닥은 공간 쓰임별 색(`features/map/zoneUse.ts`). 방 이름은 면적 없이, 깊은 방은 위쪽 벽 가까이. 시연 목 마커(`demoPositions.ts`)는 앱 `WardLayouts.kt`의 `withDemoPositions`와 같은 규칙이라 바꿀 때 같이 바꾼다.
  - 서랍(806): 환자·미처리·알림은 오른쪽 서랍(`ward/WardTools.tsx`) 하나다. 손잡이와 상자가 한 판으로 오른쪽 끝에서 끌려 나오고, 목록에서 연 상세(환자 EMR·초안·확인 필요)는 서랍이 오른쪽 끝 기준으로 760px 까지 넓어지며 연다("← 목록"·"다음 항목 →"). 화면 왼쪽(경보 카드)은 가리지 않는다. 병동 화면 상자는 모두 반투명 유리이고, 유리 블러가 꺼지지 않게 유리를 감싼 요소에는 opacity 를 걸지 않는다.
  - 경보(807): 경보 카드는 경보 색 머리띠 + 유리 몸통. 알림 이력은 대응 전 경보에만 경보 색.
  - 로그인(808): 앱 로고 벡터를 SVG 로 옮겨 쓴다(`app/Logo.tsx`, `assets/logo/`, `public/favicon.svg`). 로그인 화면은 건물 화면과 같은 사진을 흐리게 깔고, 로그인하면 흐림이 걷히며 건물 화면으로 이어진다. 모노 글꼴은 상단 바 현재 시각에만 쓴다.
- 환자 목록과 지도 마커는 `WardPage`의 고른 환자(`patientId`)를 같이 본다. 마커를 누르면 환자 서랍을 열고 그 카드로 스크롤한다.
- 계획서 6절 10/29 추가분(`monitoring.changed`, `patient.changed`)을 반영했다(S15P31C101-427). 감시 상태는 `WardState.monitoring`(스냅샷 `monitoring` + 봉투)이고, 환자 카드는 감시 안 됨일 때만 이유를 회색으로 보인다. `patient.changed`는 리듀서가 `patientsRevision`을 올리고 `usePatients`가 명단을 다시 조회해 `WardBody` 아래 모든 영역에 넘긴다.
- 이상행동 판정(S15P31C101-692, 백엔드 375)을 반영했다. `WardState.patterns`는 `${emrPatientId}:${item}` → `{finding, receivedOn}`(스냅샷 `patterns` + `pattern.detected`)이고, 카드는 `features/patients/patterns.ts`의 `patternsOf`로 항목 순·회복은 받은 날만 보인다. 문구는 서버 `summary` 그대로다(목은 `mocks/patternSummary.ts`가 백엔드 `PatternSummary`와 같은 규칙으로 만든다). 판정 넣기는 목 전용(`POST /api/dev/patterns`)이다.
- 지도 좌표 변환(y 축 방향)은 `features/map/projection.ts`의 `FLIP_Y` 한 곳에서만 정한다. 지금은 uwb_sim plot처럼 y가 위로 커진다고 가정했다(UWB 팀 확인 전).
- 초안 패널·확인 필요는 `WardPage`의 선택 상태(`features/drafts/selection.ts`)로 미처리 서랍 안에 연다. 구술 원문과 DAR을 나란히 두려고 서랍이 760px 로 넓어진다.
- 통합 테스트는 `src/test/mockApp.tsx`의 `setupMockApp()`으로 앱 전체를 목과 함께 띄운다.
- REST·WebSocket 계약은 백엔드에 맞췄다(2026-11-10). `src/api/types.ts`는 백엔드 DTO(`WardSnapshot`, `PendingItemResponse`, `DraftReviewResponse`, `SafetyEventPayload` 등)와 같은 모양이고, 목(`src/mocks/`)도 같은 모양·같은 오류 코드(ProblemDetail `code`)를 낸다. 웹이 부르는 REST는 로그인·내 정보·스냅샷·환자 목록·미처리·초안 조회/필드 저장(`PATCH /api/drafts/{id}/fields`)/확정/복사/다시 보내기·구술 환자 선택이고, `/api/dev/*`만 목 전용이다. 기본은 여전히 목 모드(`VITE_USE_MOCK=true`)다.
- 초안 흐름(백엔드 차팅 v3): 간호사 작성본(`fields`)은 처음에 모두 null이고 편집창은 AI 참고본(`aiFields`)으로 채워 보인다(앱 `mergeFields`와 같음). 저장은 바뀐 칸만 PATCH로 보내고, 확정자는 토큰에서 정한다(확정자 선택 없음). 확정하면 서버가 EMR로 자동 전송한다(`CONFIRMED → SENDING → SENT`). 확실히 실패한 `SEND_FAILED`만 미처리 "전송 실패"로 와서 복사하고, 저장 여부를 모르는 `SEND_UNKNOWN`은 "다시 보내기"를 연다. 전송 중에는 초안을 2초마다 다시 부른다(`useDraft`). 낙상 확인 결과·오경보 사유 입력은 없앴다. 앱은 녹음이 끝나면 구술을 그 낙상 경보의 후속 기록(`FALL_FOLLOWUP`, `alertId`)으로 붙이고, 웹이 그 초안을 확정하면 경보가 낙상 맞음(FALL)으로 닫힌다. "오경보로 종료"는 `/api/alerts/{id}/confirm`에 NOT_FALL 을 보내고, 서버가 같은 트랜잭션에서 그 경보의 후속 초안을 폐기한다. "초안 폐기"(`/discard`)는 초안만 지우고 경보는 그대로 둔다.
- 목 EMR 전송 결과는 `MockWard.emrSend`(`ok`·`fail`·`unknown`)로 바꾼다. 시드의 307호 이OO 기록 하나는 처음부터 전송 실패(복사 대기)다.
- 로그인·연결 보안(S15P31C101-439, 백엔드 358·360): 로그인 응답의 토큰(13시간)을 세션에 두고 REST는 `Authorization: Bearer`, WebSocket은 서브프로토콜 `['bearer', 토큰]`으로 싣는다(`api/auth.ts`). 서버가 토큰을 받지 않으면(401 `COMMON_UNAUTHORIZED`, 닫기 코드 `4401`) 로그아웃하고 로그인 화면에 만료 안내를 띄운다. 핸드셰이크 거부(401·403)는 브라우저에 그냥 끊김(1006)으로 보이므로, 연결이 열리지도 못하면 `GET /api/auth/me`로 토큰을 확인한다. 만료 시각이 되면 서버보다 먼저 로그아웃한다.
- 병동은 토큰의 병동(`nurse.wardId`) 하나다. `/`와 다른 병동 주소는 내 병동으로 보낸다(`RequireAuth`). `VITE_WARD_ID`는 없앴다(`env.d.ts`, `Dockerfile` 빌드 인자 포함).
- 목 계정은 Mock EMR 시드와 같은 `nurse01`·`nurse02` / `demo1234`(직원 id는 목 간호사 `nurse-a`·`nurse-b`). 목은 서버 local(permit-all)처럼 토큰이 없으면 통과, 틀리거나 만료됐으면 401·연결 거부다. 시험에서 `MockWard.expireTokens()`로 4401 끊김을 낸다.
- 실제 서버로 띄울 때는 개발 서버를 5173에서 연다. 로컬 백엔드 CORS·WebSocket 허용 Origin이 `localhost:5173,3000`이라 다른 포트는 프록시를 거쳐도 403(`Invalid CORS request`)이 난다.
- 공용 서버에 붙일 때는 `VITE_USE_MOCK=false`, `DEV_PROXY_TARGET=https://server.example.com`로 띄운다(`.claude/launch.json`의 `frontend-server`, 3000번). 공용 서버는 localhost Origin을 받지 않으므로, `vite.config.ts`가 원격 대상일 때만 프록시 요청의 Origin을 대상 주소로 바꾼다.
- 백엔드 코드는 고치지 않는다. 웹 타입·목은 백엔드 DTO를 기준으로 맞추고, 백엔드에 없는 것은 아래 "백엔드와 아직 다른 점"에 남긴다.

## 규칙

- 스택: Vite + React + TypeScript, React Router, TanStack Query, Zustand, SVG 지도, CSS Modules, Vitest, ESLint, Prettier.
- 패키지 관리자는 pnpm(11.17.0, `package.json`의 `devEngines`)만 쓴다. `npm install`·`package-lock.json`은 쓰지 않는다. 명령은 `pnpm install`, `pnpm add`, `pnpm lint`, `pnpm test`, `pnpm build`.
- 브라우저 기능(소리, 클립보드, 알림, 전체 화면)은 `src/platform/`에서만 쓴다. 화면 코드에서 `window`·`navigator`를 직접 부르지 않는다.
- `src/lib/`에는 순수 함수만 둔다(시각 표시, 좌표 변환).
- 시각은 UTC로 받고 화면에서 Asia/Seoul로 바꾼다.
- 웹은 판정하지 않는다. 서버(또는 목)가 보낸 상태를 그리고, 입력은 REST로만 보낸다.
- 실시간 상태는 스냅샷 + `seq` 순서 봉투로만 만든다(계획서 5절). 리듀서 테스트를 먼저 쓴다.
- 기준 화면은 시연 화면 1296×864(3:2, 배율 1)다. 다른 크기에서는 무대가 비율대로 줄고 늘며, 1280×720에서도 스크롤 없이 보여야 한다. 무대 실제 크기가 필요하면 `useStage()`를 쓴다(지도 글자 크기 `unit`). 건물 사진 자르기(`photoFloors.ts`의 `VIEW`)도 3:2 다.

## 브랜치·커밋

- 브랜치는 스토리 단위로 하나: `feature/S15P31C101-<스토리 키>-frontend-<설명>` (dev에서 만들고 dev로 MR)
- 커밋은 하위 작업 단위로 나눈다: `feat(frontend): <요약> [S15P31C101-<하위 작업 키>]`

| 하위 작업 | 키 | 스토리 |
|---|---|---|
| FE-01 프로젝트 초기화 | 387 | 382 |
| FE-02 기반 모듈 | 388 | 382 |
| FE-03 실시간 통로 | 389 | 382 |
| FE-04 목 환경과 화면 뼈대 | 390 | 382 |
| FE-05 미처리 목록·확인 필요 | 391 | 383 |
| FE-06 초안 패널 | 392 | 383 |
| FE-07 도면 SVG | 393 | 384 |
| FE-08 환자 마커·위치 재생 | 394 | 384 |
| FE-09 경보 배너·경보음 | 395 | 385 |
| FE-10 환자 카드·지도 연동 | 396 | 385 |
| FE-11 시연 패널·목 시나리오 | 397 | 386 |
| FE-12 센서 연결 상태 | 398 | 386 |

## 환경 메모

- Windows 저장소라 작업 트리가 CRLF다. 리눅스 쪽 git으로 상태를 보면 모든 파일이 바뀐 것처럼 보일 수 있으니 `git -c core.autocrlf=true`로 확인한다.
- 목 데이터 원본: `../backend/tools/uwb_sim/layouts/sim-layout-01.json`, `../data/sim/room-to-exit-seed1/truth.csv`. 둘 다 `src/mocks/data/`에 복사해 쓴다(Vite 개발 서버가 frontend 밖 파일을 서빙하지 않는다). 원본이 바뀌면 다시 복사한다.
- 위치 재생: `src/mocks/replay.ts`가 truth.csv의 앵커별 행을 sequence 하나의 위치로 묶고, 표시 확인용으로 일부 구간을 degraded·stale·unknown으로 바꾼다(`ROOM_TO_EXIT_WINDOWS`). `MockWard.startReplay`가 이를 `position.updated`로 보낸다. 실제로는 위치 상태를 서버가 정한다.
- 목 구조: `src/mocks/ward.ts`의 `MockWard`가 메모리 상태를 들고, MSW 핸들러(REST)와 가짜 WebSocket(`createMockSocketFactory`)이 같은 상태를 본다. 테스트도 같은 것을 `msw/node`로 쓴다(`src/app/app.test.tsx`). 목 시험 계정은 `src/mocks/seed.ts`.
- MSW는 3.x다. 2.x와 달리 `onUnhandledRequest` 대신 `onUnhandledFrame`이고, worker 스크립트는 `msw/vite` 플러그인이 서빙하므로 `public/`에 두지 않는다.

## 백엔드와 아직 다른 점·목 가정

계약은 백엔드에 맞췄다. 아래는 백엔드가 아직 보내지 않거나 목만 하는 것이다.

- 경보 `arrivedBy`와 방문 `nurseName`(이름이 없을 때)에는 사번이 온다. 화면은 `nurseName`으로 이름을 찾는다. 경보 `emrPatientId`는 환자 미확인이면 null이고, 병실·침상이 비면 배너는 환자 명단의 병실·침상을 쓴다. `confirmedOnSite`(현장 방문 뒤 확인했는지)는 받기만 한다.
- 경보에는 수신 폰 수·"전달 안 됨"이 없다(서버가 앱 수신 확인을 하지 않음). 웹·목에서도 지웠다. `zoneId`는 서버가 늘 null, `evidence`는 패턴 변화(판정 `summary`)만 있다. 장소는 `roomLabel` + `bedNo`("n번 침상")로 보이고, 비면 환자 명단의 병실·침상을 쓴다(`features/alerts/labels.ts`의 `eventPlace`).
- 미처리의 `unconfirmed_event`는 현장 확인 전(open) 경보이고 `draftId`는 늘 null이라 웹에서 열지 않는다. 앱이 현장 확인하면 목록에서 빠지고, 후속 기록 초안이 `draft_review`로 따로 온다. 목은 근접 주입으로 도착하면 도착만 남기고(경보는 OPEN), 0.8초 뒤 구술이 그 경보의 `FALL_FOLLOWUP` 초안(`alertId`)으로 붙은 것처럼 만든다. 이탈 접근은 서버에 없는 목 경보라 도착하면 닫고 라운딩 초안을 만든다.
- `binding_needed.nurseName`에는 서버가 이름 대신 사번을 싣는다. 화면은 스냅샷 `nurses`에서 이름을 찾는다(`features/drafts/format.ts`의 `nurseName`).
- 백엔드는 `pending.changed`를 초안 폐기 때만 보낸다. 그래서 웹은 초안 확정·복사·다시 보내기 직후 미처리를 바로 다시 부르고(`refreshPending`), 연결돼 있는 동안 15초마다도 다시 부른다(`usePending`의 `PENDING_POLL_MS`). EMR 전송 실패(`SEND_FAILED`)는 이 주기로 잡힌다. 목은 바뀔 때마다 보낸다.
- 스냅샷 `layout`이 null(배치 미등록)이면 빈 배치(`EMPTY_LAYOUT`)로 그린다. `emrStale`·`emrFetchedAt`은 받기만 하고 아직 보이지 않는다.
- 확정 조건은 서버와 같다: 필수 칸(Focus)이 비거나 환자 미정(`REVIEW_REQUIRED`)이면 확정 불가. 예전 목의 `(확인 필요)` 표시·검사는 서버가 쓰지 않아 지웠다.
- 복사 글은 서버 `copyText`(SEND_FAILED·COPIED 일 때 서버가 만듦)만 쓴다. 웹에서 따로 만들지 않는다.
- 스냅샷 `emrStale`이면 배너가 "전원 감시 중" 대신 "EMR 연결 안 됨 · 환자 명단 HH:MM 기준"을 보인다. 값은 스냅샷에만 있어 재연결 때 바뀐다.
- 목 실험실 모드(목 화면에 서버·ng-relay 실측을 끌어오던 것)는 지웠다. 센서→서버 연결이 되어 실측은 실제 서버 모드로 본다. 목은 시드 + 위치 재생만 한다. 공통 도면 `src/mocks/data/lab-layout.json`은 백엔드 기본 배치·위치 서버·ng-relay가 읽으므로 남긴다.
- 위치 미상(unknown)도 `position.updated`로 보내며 `x`·`y`는 null, `zoneId`는 마지막 구역, `measuredAt`은 마지막 측정 시각이라고 가정했다. stale은 마지막 좌표를 그대로 둔다. 화면은 `measuredAt`으로 "n초 전"을 그린다.
- 시뮬레이터 태그 `patient-tag-01`을 목에서는 305호 박OO에게 달았다(재생 경로가 room-101에서 시작한다).
- 시연 리셋 `POST /api/dev/reset`(204)은 목 전용이다. 서버 재시작처럼 본다. 목은 seq를 0으로 돌리고 가짜 WebSocket을 닫아, 화면이 재연결하며 스냅샷부터 맞춘다. 리셋 전에 예약한 현장 확인·초안·전송 작업은 버린다(`MockWard.later`).
- 센서 시연용 `POST /api/dev/device {deviceId, online, battery?}`를 더했다. `device.status`를 보낸다.
- `monitoring.changed`의 `status`(`monitoring`·`not_monitoring`)·`reason`(`position_unknown`·`tag_unlinked`·`insufficient_data`, 감시 중이면 null)은 백엔드 enum과 같다. `patient.changed`의 `reason`은 문자열로만 받고 쓰지 않는다.
- 목은 재생이 위치 미상 구간에 들어가면 박OO을 감시 안 됨(`position_unknown`)으로 바꾼다. 개발용으로 `POST /api/dev/monitoring {emrPatientId, reason}`(null이면 감시 중), `POST /api/dev/patient {emrPatientId, bedLabel?, fallHighRisk?}`를 더했다.
