# exec · 포팅 매뉴얼

NightinGALE(스마트 요양병원 시스템)를 GitLab 소스에서 빌드·배포·시연하기 위한 문서 묶음이다. 2026-11-18 `dev` 기준.

| 번호 | 문서 | 내용 |
|---|---|---|
| 1 | [1_빌드_배포_매뉴얼.md](1_빌드_배포_매뉴얼.md) | 사용 기술·버전(JVM, 웹서버, IDE 포함), 서버 세팅·배포, CI/CD, 환경 변수, 로컬 실행, 계정·프로퍼티 파일 목록, 포트 |
| 2 | [2_외부_서비스.md](2_외부_서비스.md) | SSAFY GMS(LLM), 서버·도메인, Let's Encrypt, GitLab Runner, Mattermost 웹훅, 빌드 때 받는 외부 저장소 |
| 3 | [3_DB_덤프/](3_DB_덤프/README.md) | PostgreSQL 최신 스키마·초기 데이터 덤프, 운영 DB 덤프 받는 스크립트, 복원 방법 |
| 4 | [4_시연_시나리오.md](4_시연_시나리오.md) | 시연 순서에 따른 화면별·동작별(클릭 위치) 설명, 안 될 때 대체 방법 |
| 5 | [5_빌드_결과물/](5_빌드_결과물/README.md) | 바로 설치·실행하는 간호사 앱 APK, 웹 대시보드 정적 파일(실서버용·목 모드) |

## 구성 한눈에

```
환자 태그(Stella) ─BLE·UWB─▶ 앵커 A·B(C33), C(Stella) ─HTTPS─┐
간호사 앱(Android) ─HTTPS·WSS─────────────────────────────────┤
웹 대시보드(브라우저) ─HTTPS·WSS──────────────────────────────┤
                                                              ▼
           Nginx(443) ── backend(Spring Boot 4.1, Java 21) ── PostgreSQL 18
                     │        ├─ RustFS (녹음 파일, S3 호환)
                     │        ├─ mock-emr (시연용 EMR)
                     │        ├─ fall-ai (낙상 AI, FastAPI·PyTorch)
                     │        └─ Mosquitto ◀▶ positioning (UWB 위치 계산)
                     └─ 대시보드 정적 파일 (React 19, Vite 8)
```

서버의 컨테이너는 모두 `infra/compose.yaml` 하나로 띄운다. 대시보드는 Docker 로 빌드한 정적 파일을 호스트 Nginx 가 서빙한다.

## 실행 방법

### A. 서버에 배포 (Ubuntu 24.04)

자세한 설명은 [1_빌드_배포_매뉴얼.md](1_빌드_배포_매뉴얼.md) 2절. 아래 명령은 공용 서버 `server.example.com` 기준이다. 다른 서버·도메인이면 먼저 2.8절대로 도메인을 바꾼다.

```bash
# 1) PC: 소스와 infra 를 서버로 (Git Bash, 레포 최상위)
git -c core.autocrlf=false archive -o nightingale-src.tar HEAD backend frontend infra embedded/uwb/positioning
scp -i server-key.pem nightingale-src.tar ubuntu@server.example.com:~/

# 2) 서버: 압축 풀기
sudo mkdir -p /srv/nightingale && sudo chown ubuntu:ubuntu /srv/nightingale
rm -rf /srv/nightingale/src && mkdir /srv/nightingale/src
tar -xf ~/nightingale-src.tar -C /srv/nightingale/src

# 3) 서버: 처음 한 번 — 방화벽·Docker·Nginx·certbot, HTTPS 인증서
sudo bash /srv/nightingale/src/infra/server/setup.sh
sudo bash /srv/nightingale/src/infra/server/issue-cert.sh

# 4) 서버: 처음 한 번 — 비밀값 .env 만들기 (GMS 키만 직접 넣는다)
bash /srv/nightingale/src/infra/server/init-env.sh
nano /srv/nightingale/.env          # OPENAI_API_KEY=<SSAFY GMS 키>

# 5) 서버: 낙상 AI 모델 묶음을 /srv/nightingale/models/harnet_h3/ 에 복사 (팀 공유 스토리지, 커밋 안 함)

# 6) 서버: 백엔드(백엔드·DB·저장소·Mock EMR·MQTT·위치 서버·낙상 AI)와 대시보드 배포
bash /srv/nightingale/src/infra/server/deploy-backend.sh
bash /srv/nightingale/src/infra/server/deploy-frontend.sh
```

확인: `https://<도메인>/actuator/health` 가 `UP`, `https://<도메인>/swagger-ui.html` 에 API 문서, `https://<도메인>` 에서 `nurse01` / `demo1234` 로 로그인.

이후에는 `dev` 브랜치에 머지하면 GitLab CI 가 바뀐 쪽만 같은 스크립트로 배포한다.

### B. 로컬에서 실행

필요: JDK 21, Docker Desktop, Node.js 24, pnpm 11.17.0.

```bash
# 백엔드 — backend/compose.yaml 의 PostgreSQL·RustFS·Mock EMR·Mosquitto 를 자동으로 띄운다
cd backend
./gradlew bootRun                 # http://localhost:8080/swagger-ui.html
```

```bash
# 대시보드 — 서버 없이 목 데이터로
cd frontend
pnpm install
pnpm dev                          # http://localhost:5173, nurse01 / demo1234
```

```bash
# 대시보드 — 로컬 백엔드에 붙여서
cd frontend
VITE_USE_MOCK=false pnpm dev
```

간호사 앱, 위치 서버, 낙상 AI, 아두이노 펌웨어는 [1_빌드_배포_매뉴얼.md](1_빌드_배포_매뉴얼.md) 4절.

### C. 빌드 없이 실행

[5_빌드_결과물/](5_빌드_결과물/README.md) 의 APK 를 `adb install -r` 로 설치하고, 목 모드 대시보드 zip 을 풀어 `npx serve -s` 로 띄운다. 실서버용 zip 을 로컬 PC 에서 운영 서버나 로컬 백엔드에 붙이는 방법도 같은 README 에 있다.

## 주요 버전

| 영역 | 버전 |
|---|---|
| 서버 OS / 웹서버 | Ubuntu 24.04 / Nginx (apt), Let's Encrypt |
| JVM / WAS | Java 21 (Eclipse Temurin 21 이미지), 별도 WAS 없이 Spring Boot 4.1.2 내장 Tomcat |
| 빌드 | Gradle 9.8.2 (백엔드), Gradle 9.6.0·AGP 9.4.1 (Android), pnpm 11.17.0·Vite 8 (웹) |
| DB·저장소 | PostgreSQL 18, RustFS 1.0.3, Mosquitto 2.0.22, H2 (Mock EMR) |
| Python | 3.12 (fall-ai, positioning), uv 0.11.2 |
| 프론트엔드 | Node.js 24, React 19, TypeScript 6 |
| Android | Kotlin 2.2.10, compileSdk 37, minSdk 31 |
| IDE | IntelliJ IDEA 2026.2.4 (백엔드), Android Studio 2026.2.2 (앱), VS Code 1.146.0 (웹), Arduino IDE 2.3.10 (펌웨어) |

전체 표는 [1_빌드_배포_매뉴얼.md](1_빌드_배포_매뉴얼.md) 1.2절.
