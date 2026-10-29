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

## 환경 변수

| 이름 | 기본 | 설명 |
|---|---|---|
| `VITE_API_BASE` | (빈 값) | REST·WebSocket 기준 주소. 비우면 같은 출처 |
| `VITE_WARD_ID` | `1` | 열 병동 id |
| `VITE_USE_MOCK` | `true` | 목(MSW·가짜 WebSocket) 사용 여부 |
| `DEV_PROXY_TARGET` | `http://localhost:8080` | 개발 서버 프록시 대상. 브라우저로는 안 나간다 |
