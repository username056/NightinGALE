# frontend

간호스테이션 병동 대시보드. 계획은 `../docs/계획서/웹_대시보드_개발계획서.md`.

| 항목 | 선택 |
|---|---|
| 런타임 | Node 24 |
| 패키지 관리 | pnpm 11.17.0 (`package.json`의 `devEngines`) |
| 빌드 | Vite 8 + React 19 + TypeScript 6 |
| 검사 | ESLint 10(typescript-eslint), Prettier |
| 테스트 | Vitest + Testing Library(jsdom) |

TypeScript 7은 아직 typescript-eslint가 지원하지 않아 6.0에 고정했다.

## 패키지 관리자

pnpm만 쓴다. `npm install`은 `EBADDEVENGINES` 오류로 막힌다. 락 파일은 `pnpm-lock.yaml` 하나만 커밋한다.

pnpm이 없으면 한 번 설치한다. 다른 버전의 pnpm이 깔려 있어도 `devEngines`에 적힌 11.17.0을 받아 그 버전으로 실행한다.

```bash
npm install -g pnpm@11.17.0
```

## 빠른 시작

```bash
cd frontend
pnpm install
cp .env.example .env.local   # 필요하면 값 수정
pnpm dev                     # http://localhost:5173
```

개발 서버는 `/api`, `/ws`, `/actuator`를 `DEV_PROXY_TARGET`(기본 `http://localhost:8080`)으로 넘긴다. 백엔드를 띄운 뒤 http://localhost:5173/actuator/health 가 열리면 프록시가 동작하는 것이다.

### 목 모드

백엔드 도메인 API가 나오기 전까지는 `VITE_USE_MOCK=true`(기본)로 쓴다. REST는 MSW가, WebSocket은 가짜 소켓이 받고, 둘 다 `src/mocks/ward.ts`의 메모리 상태를 본다. 시험 계정은 Mock EMR과 같은 `nurse01` / `demo1234` (`src/mocks/seed.ts`).

브라우저 콘솔에서 개발용 API를 부르면 경보·도착이 실시간으로 반영된다.

```js
fetch('/api/dev/events', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ kind: 'fall_suspected', emrPatientId: 'p-kim' }) })
fetch('/api/dev/proximity', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ nurseId: 'nurse-b', emrPatientId: 'p-kim' }) })
```

## 폴더

| 폴더 | 내용 |
|---|---|
| `src/api/` | fetch 래퍼(ProblemDetail → `ApiError`), 엔드포인트, 타입 |
| `src/realtime/` | 봉투 리듀서(seq), 재연결 소켓, 동기화(`WardSync`), Zustand 스토어 |
| `src/platform/` | 소리·클립보드·알림·전체 화면·세션 저장. 브라우저 기능은 여기서만 (ESLint가 막는다) |
| `src/lib/` | 시각·좌표 순수 함수 |
| `src/features/` | 화면 기능별 컴포넌트 (auth, ward, alerts, map, patients, pending, drafts) |
| `src/mocks/` | 목 서버 상태, MSW 핸들러, 가짜 WebSocket, 시드 |
| `src/app/` | 라우터(`/login`, `/wards/:wardId`)와 Provider |

## 명령

```bash
pnpm lint              # ESLint
pnpm format            # Prettier 로 고치기
pnpm format:check      # Prettier 검사만
pnpm test              # Vitest 한 번
pnpm test:watch        # Vitest 감시
pnpm build             # 타입 검사 + 빌드
pnpm add <패키지>       # 의존성 추가 (개발용은 pnpm add -D)
```

### 실험실 모드 (UWB 실측 위치, 기본)

목 모드의 기본 화면이다. 지도를 실험실 평면도(`src/mocks/data/lab-layout.json`)로 바꾸고 환자를 실험 태그(`patient-tag-01`)를 단 박OO 한 명으로 둔다(S15P31C101-619, 635). 위치·앵커 신호·낙상 경보만 실측이고 나머지는 목이다.

| 출처 | 켜는 법 | 받는 것 |
|---|---|---|
| 실제 서버(배포·기본) | 그대로 로그인(`nurse01` / `demo1234`). 같은 계정으로 실제 서버에도 로그인해 병동 WebSocket 을 받는다 | 서버 위치 서버가 계산한 `position.updated`, `uwb.range`(앵커 신호), `safety.event.*`(낙상 → 마커 빨간 세모) |
| 노트북 ng-relay(로컬) | `VITE_LAB_POS_URL=ws://localhost:8765 pnpm dev` + 아래 ng-relay | 같은 것을 ng-relay 가 넘긴다 |

```bash
ng-relay --alerts-only --pos --pos-ws 8765 --url https://server.example.com --origin https://server.example.com   # 위치 계산·전송
```

- 로컬(`localhost:5173`)에서 배포 서버로는 붙지 않는다(운영 서버가 localhost 출처의 REST·WebSocket 을 403 으로 거절). 로컬 확인은 ng-relay 출처를 쓴다.
- 팀 시연용 재생(김OO·박OO·이OO, 305호 → 출입문)은 주소에 `?lab=0`, 다시 실험실은 `?lab=1`. 탭을 닫기 전까지 기억한다.
- 서버 낙상 경보는 서버에서 그 태그에 연결된 환자(또는 환자 미확인) 것만 박OO 경보로 옮기고, 서버에서 닫히면 같이 닫는다.
- 도면 JSON 은 위치 서버(`backend/positioning-service`)·ng-relay 도 읽는다. 고치면 둘 다 다시 띄운다.
- 평면도 표현(`layout.plan`, `features/map/FloorPlanLayer.tsx`)은 도면에 `plan` 이 있을 때만 그린다.

## 환경 변수

| 이름 | 기본 | 설명 |
|---|---|---|
| `VITE_API_BASE` | (빈 값) | REST·WebSocket 기준 주소. 비우면 같은 출처 |
| `VITE_USE_MOCK` | `true` | 목(MSW·가짜 WebSocket) 사용 여부 |
| `VITE_LAB_POS_URL` | (빈 값) | 목 실험실 모드 위치 출처를 노트북 ng-relay `--pos-ws`(예: `ws://localhost:8765`)로. 비우면 실제 서버 병동 WebSocket |
| `DEV_PROXY_TARGET` | `http://localhost:8080` | 개발 서버 프록시 대상. 브라우저로는 안 나간다 |

## 서버 배포

공용 서버(`https://server.example.com`)는 `Dockerfile` 로 빌드한 `dist/` 를 Nginx 가 서빙한다. 절차는 [../infra/README.md](../infra/README.md) 2-2단계. 지금은 목 모드(`VITE_USE_MOCK=true`)로 빌드하고, 실제 모드로 바꾸는 시점은 프론트 담당과 정한다.

MR 을 올리면 CI 가 `Dockerfile` 의 `check` 단계(`pnpm lint`, `format:check`, `test`, `build`)를 돌린다. `dev` 에 머지되면 서버에 자동으로 배포된다.
