# frontend — 작업 안내

간호스테이션 웹 대시보드다. 계획은 `../docs/계획서/웹_대시보드_개발계획서.md`가 기준이다. 작업 전에 읽는다. 협업 규칙은 `../CONTRIBUTING.md`(특히 3·4·4-1·5절)를 따른다.

## 지금 상태

- FE-01(S15P31C101-387) 프로젝트 초기화까지 끝났다. 다음은 FE-02(S15P31C101-388) 기반 모듈이다.
- 백엔드 도메인 API는 아직 없다. `backend/`는 WebSocket `/ws/wards/{wardId}`와 `/actuator/health`만 있다. 화면은 MSW·가짜 WebSocket 목으로 먼저 완성한다(`VITE_USE_MOCK=true`).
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

- 브랜치: `feature/S15P31C101-<키>-frontend-<설명>` (dev에서 만들고 dev로 MR)
- 커밋: `feat(frontend): <요약> [S15P31C101-<키>]`
- 키는 하위 작업 키를 쓴다.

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
- 목 데이터 원본: `../backend/tools/uwb_sim/layouts/sim-layout-01.json`, `../data/sim/room-to-exit-seed1/truth.csv`.
