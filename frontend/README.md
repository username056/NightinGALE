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

### 실험실 모드 (UWB 실측 위치)

목 모드 위에서 지도만 실험실 평면도(`src/mocks/data/lab-layout.json`)로 바꾸고, 박OO 태그(`patient-tag-01`) 위치를 노트북의 ng-relay 가 계산한 실측 위치로 받는다(S15P31C101-619). 재생은 멈춘다.

```bash
ng-relay --alerts-only --pos --pos-ws 8765 --url https://server.example.com --origin https://server.example.com   # 위치 계산·전송
VITE_LAB_POS_URL=ws://localhost:8765 pnpm dev                                                                       # 웹
```

- 받는 메시지: `{"x", "y", "state", "measuredAt"}`(지도 좌표 m, y 위로). 끊기면 위치 미상으로 두고 2초마다 다시 붙는다.
- 도면 JSON 은 ng-relay(`--layout`)도 읽어 벽 통과 검사에 쓴다. 고치면 ng-relay 를 다시 켠다.
- 평면도 표현(`layout.plan`, `features/map/FloorPlanLayer.tsx`)은 도면에 `plan` 이 있을 때만 그린다. 배포 목 지도는 그대로다.

## 환경 변수

| 이름 | 기본 | 설명 |
|---|---|---|
| `VITE_API_BASE` | (빈 값) | REST·WebSocket 기준 주소. 비우면 같은 출처 |
| `VITE_USE_MOCK` | `true` | 목(MSW·가짜 WebSocket) 사용 여부 |
| `VITE_LAB_POS_URL` | (빈 값) | 목 실험실 모드. ng-relay `--pos-ws` 주소(예: `ws://localhost:8765`). 비우면 재생 |
| `DEV_PROXY_TARGET` | `http://localhost:8080` | 개발 서버 프록시 대상. 브라우저로는 안 나간다 |

## 서버 배포

공용 서버(`https://server.example.com`)는 `Dockerfile` 로 빌드한 `dist/` 를 Nginx 가 서빙한다. 절차는 [../infra/README.md](../infra/README.md) 2-2단계. 지금은 목 모드(`VITE_USE_MOCK=true`)로 빌드하고, 실제 모드로 바꾸는 시점은 프론트 담당과 정한다.

MR 을 올리면 CI 가 `Dockerfile` 의 `check` 단계(`pnpm lint`, `format:check`, `test`, `build`)를 돌린다. `dev` 에 머지되면 서버에 자동으로 배포된다.
