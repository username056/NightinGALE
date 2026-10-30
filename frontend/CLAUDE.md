# frontend — 작업 안내

간호스테이션 웹 대시보드다. 계획은 `../docs/계획서/웹_대시보드_개발계획서.md`가 기준이다. 작업 전에 읽는다. 협업 규칙은 `../CONTRIBUTING.md`(특히 3·4·4-1·5절)를 따른다.

## 지금 상태

- 계획서 8절 작업(S15P31C101-382~386, FE-01~12)을 모두 끝냈다: 경보 배너·경보음(`features/alerts/`), 병동 지도(`features/map/`), 환자 카드(`features/patients/`), 미처리·초안 패널(`features/drafts/`), 시연 패널(`features/demo/`), 센서 연결 상태(`features/devices/`). 목은 켜지면 박OO 태그의 truth.csv 재생(305호 → 출입문)을 되풀이한다. 남은 것은 다른 팀원 작업을 기다리는 실제 API 연결(계획서 8절 끝)이다.
- 센서 연결 상태는 상단 바의 요약("센서 9/10 · 끊김 1 · 배터리 부족 1", 20% 미만)을 누르면 장치별 연결·배터리·마지막 수신을 펼친다. 끊긴 장치가 위로 온다. 지도의 앵커·mmWave와 장치 상태는 잇지 않았다(layout id와 deviceId를 잇는 키가 정해지지 않음).
- 경보음은 `useAlertSound`가 새로 열린 경보에만 낸다(처음 화면을 열 때 이미 열린 경보는 울리지 않음). 소리가 잠겨 있으면 배너에 "소리 꺼짐"을 보인다.
- 시연 패널(`features/demo/`)은 `?demo=1`일 때 지도 왼쪽 아래에 뜬다. 시나리오(`scenario.ts`: 낙상 의심 → 도착 → 이탈 접근)를 한 단계씩 보내고, 경보 생성·근접 주입·센서 끊기를 따로 넣고, 리셋한다. 개발용 API만 불러 목과 실제 서버에서 같이 쓴다. 로그인 전에 열면 쿼리(`?demo=1`)도 로그인 뒤 그대로 돌아온다.
- 환자 카드와 지도 마커는 `WardPage`의 고른 환자(`patientId`)를 같이 본다. 마커를 누르면 카드로 스크롤한다.
- 계획서 6절 10/29 추가분(`monitoring.changed`, `patient.changed`)을 반영했다(S15P31C101-427). 감시 상태는 `WardState.monitoring`(스냅샷 `monitoring` + 봉투)이고, 환자 카드는 감시 안 됨일 때만 이유를 회색으로 보인다. `patient.changed`는 리듀서가 `patientsRevision`을 올리고 `usePatients`가 명단을 다시 조회해 `WardBody` 아래 모든 영역에 넘긴다.
- 지도 좌표 변환(y 축 방향)은 `features/map/projection.ts`의 `FLIP_Y` 한 곳에서만 정한다. 지금은 uwb_sim plot처럼 y가 위로 커진다고 가정했다(UWB 팀 확인 전).
- 초안 패널·확인 필요는 `WardPage`의 선택 상태(`features/drafts/selection.ts`)로 오른쪽 열 위에 겹쳐 연다. 초안 패널은 구술 원문과 DAR을 나란히 두려고 `--draft-width`(760px)로 지도 위까지 덮는다.
- 통합 테스트는 `src/test/mockApp.tsx`의 `setupMockApp()`으로 앱 전체를 목과 함께 띄운다.
- 백엔드 도메인 API는 아직 없다. `backend/`는 로그인(`POST /api/auth/login`, `GET /api/auth/me`), WebSocket `/ws/wards/{wardId}`, `/actuator/health`만 있다. 화면은 MSW·가짜 WebSocket 목으로 먼저 완성한다(`VITE_USE_MOCK=true`).
- 로그인·연결 보안(S15P31C101-439, 백엔드 358·360): 로그인 응답의 토큰(13시간)을 세션에 두고 REST는 `Authorization: Bearer`, WebSocket은 서브프로토콜 `['bearer', 토큰]`으로 싣는다(`api/auth.ts`). 서버가 토큰을 받지 않으면(401 `COMMON_UNAUTHORIZED`, 닫기 코드 `4401`) 로그아웃하고 로그인 화면에 만료 안내를 띄운다. 핸드셰이크 거부(401·403)는 브라우저에 그냥 끊김(1006)으로 보이므로, 연결이 열리지도 못하면 `GET /api/auth/me`로 토큰을 확인한다. 만료 시각이 되면 서버보다 먼저 로그아웃한다.
- 병동은 토큰의 병동(`nurse.wardId`) 하나다. `/`와 다른 병동 주소는 내 병동으로 보낸다(`RequireAuth`). `VITE_WARD_ID`는 없앴다(`env.d.ts`, `Dockerfile` 빌드 인자 포함).
- 목 계정은 Mock EMR 시드와 같은 `nurse01`·`nurse02` / `demo1234`(직원 id는 목 간호사 `nurse-a`·`nurse-b`). 목은 서버 local(permit-all)처럼 토큰이 없으면 통과, 틀리거나 만료됐으면 401·연결 거부다. 시험에서 `MockWard.expireTokens()`로 4401 끊김을 낸다.
- 실제 서버로 띄울 때는 개발 서버를 5173에서 연다. 백엔드 CORS·WebSocket 허용 Origin이 `localhost:5173,3000`이라 다른 포트는 프록시를 거쳐도 403(`Invalid CORS request`)이 난다.
- 백엔드 코드는 고치지 않는다. 필요한 API·필드는 계획서 6절 초안에 맞춰 목으로 만들고, 차이는 메모로 남긴다.

## 규칙

- 스택: Vite + React + TypeScript, React Router, TanStack Query, Zustand, SVG 지도, CSS Modules, Vitest, ESLint, Prettier.
- 패키지 관리자는 pnpm(11.17.0, `package.json`의 `devEngines`)만 쓴다. `npm install`·`package-lock.json`은 쓰지 않는다. 명령은 `pnpm install`, `pnpm add`, `pnpm lint`, `pnpm test`, `pnpm build`.
- 브라우저 기능(소리, 클립보드, 알림, 전체 화면)은 `src/platform/`에서만 쓴다. 화면 코드에서 `window`·`navigator`를 직접 부르지 않는다.
- `src/lib/`에는 순수 함수만 둔다(시각 표시, 좌표 변환).
- 시각은 UTC로 받고 화면에서 Asia/Seoul로 바꾼다.
- 웹은 판정하지 않는다. 서버(또는 목)가 보낸 상태를 그리고, 입력은 REST로만 보낸다.
- 실시간 상태는 스냅샷 + `seq` 순서 봉투로만 만든다(계획서 5절). 리듀서 테스트를 먼저 쓴다.
- 최소 화면 1280×720에서 스크롤 없이 보이게 한다.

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

## 계획서 6절 초안과 다른 점 (백엔드와 맞출 것)

목을 만들며 초안에 없던 것을 정했다. 실제 API가 나오면 `src/api/` 안에서 흡수한다.

- 스냅샷에 `nurses`(확정자 선택용)와 `seq`를 넣었다. `seq`는 S15P31C101-351에 요청한 항목이다.
- 스냅샷 `layout`에 `beds`, `doors`, `mmwaveSensors`, 구역 `kind`·`label`을 넣었다(계획서 2절의 부족 항목).
- 미처리 항목 종류에 `draft_review`(방문 중 구술로 만든 검토 대기 초안)를 더했다. 초안 표의 세 종류만으로는 `charting.draft.ready`를 담을 곳이 없다.
- 초안 확정 요청에도 `version`을 넣었다(PUT과 같은 충돌 처리).
- `POST /api/dictations/{id}/resolve`는 202로 받기만 하고, 초안은 LLM이 만든 뒤 `charting.draft.ready`로 따로 온다고 가정했다. 화면은 고르기 전에 없던 그 환자의 `draft_review`가 미처리에 나타나면 초안 패널을 연다.
- 미처리의 `unconfirmed_event.draftId`가 null이면(도착·구술 전) 열 수 없게 둔다. 목은 근접 주입으로 도착하면 0.8초 뒤 경보 처리 기록 초안을 만들고 `safety.event.updated`(draftId)와 `charting.draft.ready`를 보낸다.
- 확정 조건은 화면에서도 막는다: DAR에 `(확인 필요)`가 남으면 확정 불가, 경보 처리 기록은 낙상 확인 결과 필수, 오경보면 `falseAlarmReason` 필수. 서버도 같은 검사를 하는지 맞춘다.
- 복사 글 형식은 `Focus: … / D: … / A: … / R: …` 네 줄이다(`features/drafts/format.ts`). Mock EMR 입력창 형식이 정해지면 맞춘다.
- 위치 미상(unknown)도 `position.updated`로 보내며 `x`·`y`는 null, `zoneId`는 마지막 구역, `measuredAt`은 마지막 측정 시각이라고 가정했다. stale은 마지막 좌표를 그대로 둔다. 화면은 `measuredAt`으로 "n초 전"을 그린다.
- 시뮬레이터 태그 `patient-tag-01`을 목에서는 305호 박OO에게 달았다(재생 경로가 room-101에서 시작한다).
- 시연 리셋은 `POST /api/dev/reset`(204)으로 가정했다(6절 표에 없음). 서버는 시드로 돌아가고 실시간 연결을 끊는다고 본다. 목은 seq를 0으로 돌리고 가짜 WebSocket을 닫아, 화면이 재연결하며 스냅샷부터 맞춘다. 리셋 전에 예약한 수신·초안 작업은 버린다(`MockWard.later`).
- 센서 시연용 `POST /api/dev/device {deviceId, online, battery?}`를 더했다. `device.status`를 보낸다.
- 개발용 경보 생성(`POST /api/dev/events`)에 `deliver: false`를 더했다. 아무 폰도 받지 못한 경우("전달 안 됨", `deliveryFailed: true`)를 재현한다.
- `monitoring.changed` payload의 값은 노션 명세를 보지 못해 정했다: `status`는 `monitoring`·`not_monitoring`, `reason`은 `position_unknown`·`tag_unlinked`·`insufficient_data`(감시 중이면 null). `patient.changed`의 `reason`은 문자열로만 받고 쓰지 않는다.
- `patient.changed` 뒤 환자 목록 다시 조회는 `GET /api/wards/{id}/patients` → `Patient[]`로 가정했다(6절 REST 표에 없음).
- 목은 재생이 위치 미상 구간에 들어가면 박OO을 감시 안 됨(`position_unknown`)으로 바꾼다. 개발용으로 `POST /api/dev/monitoring {emrPatientId, reason}`(null이면 감시 중), `POST /api/dev/patient {emrPatientId, bedLabel?, fallHighRisk?}`를 더했다.
