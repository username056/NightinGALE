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

`VITE_USE_MOCK=true`(기본)면 서버 없이 화면을 띄운다. REST는 MSW가, WebSocket은 가짜 소켓이 받고, 둘 다 `src/mocks/ward.ts`의 메모리 상태를 본다. 응답 모양·오류 코드는 백엔드와 같다. 시험 계정은 Mock EMR과 같은 `nurse01` / `demo1234` (`src/mocks/seed.ts`). 박OO 태그가 305호에서 출입문까지 가는 위치 재생을 되풀이한다.

`?demo=1` 시연 패널(목 전용 `/api/dev/*`)로 경보·도착·센서 끊기·판정을 넣고 리셋한다. 실제 서버 모드에서는 패널이 뜨지 않는다.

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

### 공용 서버에 붙이기 (실측)

센서·위치·경보·초안은 실제 서버에서 본다. 로컬 개발 서버를 공용 서버로 프록시한다.

```bash
VITE_USE_MOCK=false DEV_PROXY_TARGET=https://server.example.com pnpm dev --port 3000
```

- 공용 서버는 localhost 출처를 CORS 로 막는다. `vite.config.ts` 가 원격 대상일 때만 프록시 요청의 Origin 을 대상 주소로 바꿔 보낸다.
- 지도는 서버에 등록된 배치(`GET /api/wards/{id}/snapshot` 의 `layout`)로 그린다. 공통 도면 `src/mocks/data/lab-layout.json` 은 백엔드 기본 배치·위치 서버·ng-relay 가 같이 읽으니 지우지 않는다.
- 평면도 표현(`layout.plan`, `features/map/FloorPlanLayer.tsx`)은 도면에 `plan` 이 있을 때만 그린다.

## 환경 변수

| 이름 | 기본 | 설명 |
|---|---|---|
| `VITE_API_BASE` | (빈 값) | REST·WebSocket 기준 주소. 비우면 같은 출처 |
| `VITE_USE_MOCK` | `true` | 목(MSW·가짜 WebSocket) 사용 여부 |
| `DEV_PROXY_TARGET` | `http://localhost:8080` | 개발 서버 프록시 대상. 브라우저로는 안 나간다 |

## 서버 배포

공용 서버(`https://server.example.com`)는 `Dockerfile` 로 빌드한 `dist/` 를 Nginx 가 서빙한다. 절차는 [../infra/README.md](../infra/README.md) 2-2단계. 배포는 실서버 모드(`VITE_USE_MOCK=false`)로 빌드한다(`infra/server/deploy-frontend.sh`). 로컬 `pnpm dev` 기본값은 여전히 목 모드다.

MR 을 올리면 CI 가 `Dockerfile` 의 `check` 단계(`pnpm lint`, `format:check`, `test`, `build`)를 돌린다. `dev` 에 머지되면 서버에 자동으로 배포된다.
