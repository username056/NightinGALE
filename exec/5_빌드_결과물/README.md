# 5. 빌드 결과물

소스를 빌드하지 않고 바로 설치·실행할 수 있는 파일이다. 간호사 앱은 2026-11-22 `dev`(커밋 `65d736b`), 웹 대시보드는 2026-11-18 `dev`(커밋 `fbc3e43`)에서 빌드했다.

| 파일 | 크기 | 내용 |
|---|---|---|
| `nightingale-staff.apk` | 73 MB | 간호사 앱(`com.nightingale.staff`, 1.0). debug 빌드, arm64-v8a 만, Android debug 키로 서명 |
| `dashboard-server.zip` | 0.8 MB | 웹 대시보드 정적 파일, 실서버용(`VITE_USE_MOCK=false`). API 는 같은 출처의 `/api`, `/ws` 로 보낸다 |
| `dashboard-mock.zip` | 0.8 MB | 웹 대시보드 정적 파일, 목 모드(`VITE_USE_MOCK=true`). 서버 없이 브라우저 안의 가짜 서버로 동작 |

SHA-256:

```
5f865b3ba0a8acce57f6c2d002c0501cb29d5773bed010f3f54547509711ee47  nightingale-staff.apk
b1c08f4fe57a18ffeb24926377b8f2e7df89ff8067f195ed664686988faa0df0  dashboard-server.zip
eadb267d12dae2a1565ad001ef41e6dacce7bc478b77d13bb6550a4b921e974a  dashboard-mock.zip
```

## 간호사 앱 설치

Android 12(API 31) 이상, arm64 폰. 에뮬레이터(x86_64)에서는 음성 처리 라이브러리가 없어 실행되지 않으니 소스에서 `assembleDebug` 로 빌드한다.

```bash
adb install -r exec/5_빌드_결과물/nightingale-staff.apk
```

- 설치 뒤 온디바이스 STT 모델을 따로 넣어야 녹음이 글자로 바뀐다. 모델은 APK 에 없다: [1_빌드_배포_매뉴얼.md](../1_빌드_배포_매뉴얼.md) 4.6절의 `ai/stt-eval` 명령.
- 서버 주소 기본값은 `https://server.example.com`. 앱 설정 탭에서 바꾸거나 앱 안 가짜 서버로 돌릴 수 있다.
- 로그인: `nurse01` / `demo1234` (Mock EMR 시드 계정).
- 같은 PC 의 debug 키로 서명한 앱이 이미 설치돼 있으면 데이터를 유지한 채 덮어쓴다. 다른 PC 에서 빌드한 앱이 깔려 있으면 서명이 달라 먼저 지운다(`adb uninstall com.nightingale.staff`).

## 웹 대시보드 실행

화면 이동을 브라우저 안에서 처리하므로(`/login`, `/wards/ward-3` 등) 모르는 경로를 `index.html` 로 돌려주는 정적 서버가 필요하다. `file://` 로 열면 동작하지 않는다.

목 모드, 서버 없이:

```bash
unzip exec/5_빌드_결과물/dashboard-mock.zip -d dashboard-mock
npx serve -s dashboard-mock -l 4173      # http://localhost:4173, nurse01 / demo1234
```

실서버용(`dashboard-server.zip`)은 API 를 같은 출처의 `/api`, `/ws` 로 보낸다. 정적 파일만 띄우면 서버에 닿지 않으므로 `/api`, `/ws`, `/actuator` 를 백엔드로 넘겨 주는 곳에서 서빙한다.

### 로컬 PC 에서 실서버·로컬 백엔드에 붙이기

레포의 `frontend` 에서 `vite preview` 로 띄우면 `vite.config.ts` 의 프록시를 그대로 쓴다. 붙을 서버는 `DEV_PROXY_TARGET` 으로 고른다. 필요: Node.js 24, pnpm 11.17.0.

```bash
cd frontend
pnpm install --frozen-lockfile
unzip ../exec/5_빌드_결과물/dashboard-server.zip -d ../dashboard-server
```

| 붙을 서버 | 실행 (`frontend` 에서) | 열 주소 |
|---|---|---|
| 운영 서버 | `DEV_PROXY_TARGET=https://server.example.com pnpm exec vite preview --outDir ../dashboard-server --port 3000` | http://localhost:3000 |
| 로컬 백엔드 (`localhost:8080`, 1_빌드_배포_매뉴얼 4.1절로 띄움) | `pnpm exec vite preview --outDir ../dashboard-server --port 3000` | http://localhost:3000 |

- 운영 서버는 CORS 허용 출처가 `https://server.example.com` 뿐이다. 프록시가 원격 서버로 보낼 때만 `Origin` 을 그 서버 주소로 바꿔서 POST·WebSocket 이 403 으로 막히지 않는다. 그래서 운영 서버에는 프록시 없이 직접 붙을 수 없다.
- 로컬 백엔드의 허용 출처는 `http://localhost:5173`, `http://localhost:3000` 이다(`application.yaml` 의 `CORS_ALLOWED_ORIGINS`).
- PowerShell 에서는 `$env:DEV_PROXY_TARGET='https://server.example.com'; pnpm exec vite preview --outDir ../dashboard-server --port 3000`.
- 소스를 고치며 볼 때는 빌드 없이 `pnpm dev` 로 같은 일을 한다(1_빌드_배포_매뉴얼 4.5절 표).

### 서버에 올리기

운영 서버는 `infra/server/deploy-frontend.sh` 가 같은 방식으로 빌드한 결과를 `/srv/nightingale/frontend` 에 넣고, Nginx 가 `try_files $uri $uri/ /index.html` 로 서빙한다(`infra/nginx/nightingale.conf`). 이 zip 으로 바꿔 넣을 때(이전 버전은 `frontend.prev` 에 남긴다):

```bash
rm -rf /srv/nightingale/frontend.next && unzip dashboard-server.zip -d /srv/nightingale/frontend.next
rm -rf /srv/nightingale/frontend.prev && mv /srv/nightingale/frontend /srv/nightingale/frontend.prev
mv /srv/nightingale/frontend.next /srv/nightingale/frontend
```

## 다시 빌드하는 방법

```bash
# 간호사 앱 — app/build/outputs/apk/debug/app-debug.apk (arm64·x86_64, 약 110 MB)
cd android/staff-app
./gradlew :app:assembleDebug
```

주의: Android Studio 의 Run 이나 `-Pandroid.injected.*` 속성으로 만든 APK(`app/build/intermediates/apk/`)는 매니페스트에 `android:testOnly="true"` 가 들어가, 폰의 설치 화면과 `adb install` 이 거부한다(`INSTALL_FAILED_TEST_ONLY`). 배포할 APK 는 명령줄 `assembleDebug` 의 `app/build/outputs/apk/debug/` 결과를 쓴다. 확인: `aapt2 dump xmltree --file AndroidManifest.xml <apk> | grep testOnly` 가 아무것도 찍지 않아야 한다.

이 폴더의 APK 는 위 결과에서 `lib/x86_64/` 를 빼고 `zipalign -P 16 4` 로 정렬한 뒤 `apksigner` 로 같은 debug 키에 다시 서명했다. 실기기에 필요한 arm64 라이브러리와 코드는 그대로다.

```bash
# 웹 대시보드 — frontend/dist/
cd frontend
pnpm install --frozen-lockfile
VITE_USE_MOCK=false pnpm build     # 실서버용
VITE_USE_MOCK=true pnpm build      # 목 모드
```
