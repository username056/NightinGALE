# infra

공용 서버(`server.example.com`) 설정과 배포. 결정 배경과 단계별 계획은 노션 「서버 구축 계획 및 확인 사항」, 팀원 접속 방법은 「서버 접속 방법 (팀원용)」, 주소 규칙은 「서버 주소·경로 규칙 (팀원용)」을 본다.

| 항목 | 값 |
|---|---|
| 서버 | AWS Lightsail xlarge (4 vCPU 버스트형, 15 GiB, 309 GB), Ubuntu 24.04, 시간대 UTC |
| 접속 | `ssh -i server-key.pem ubuntu@server.example.com` (키는 레포 밖에 둔다) |
| 담당 | 오명헌. 방화벽·Nginx·compose 를 바꿀 때는 미리 알린다 |
| 외부 개방 포트 | 22, 80, 443 만. 나머지는 서버 안(127.0.0.1)이나 docker 내부망 |

## 구성

```
인터넷 ── 443 ──▶ Nginx (호스트)
                  ├─ /                         → /srv/nightingale/frontend (대시보드)
                  ├─ /api/, /ws/               → 127.0.0.1:8080 (backend)
                  ├─ /swagger-ui, /v3/api-docs → 127.0.0.1:8080
                  ├─ /actuator/health          → 127.0.0.1:8080
                  ├─ /recordings/              → 127.0.0.1:9000 (RustFS, 녹음 업로드·재생. 백엔드가 서명한 URL, GET·PUT 만)
                  ├─ /mock-emr/                → 127.0.0.1:8091 (시연용 Mock EMR 화면·API, 비밀번호)
                  ├─ /api/internal/sensor-batches → 127.0.0.1:8080 (병동 게이트웨이 C33, 서비스 키)
                  ├─ /api/internal/uwb-ranges     → 127.0.0.1:8080 (게이트웨이 UWB 거리, 서비스 키)
                  ├─ /api/internal/mmwave         → 127.0.0.1:8080 (앵커 A mmWave 변화, 서비스 키)
                  └─ /api/internal/            → 404 (내부 서비스 전용)

docker 내부망: backend, postgres, rustfs, mock-emr   ← 2단계
              ai                                    ← 5단계
```

| 경로 | 내용 |
|---|---|
| `server/setup.sh` | 1단계 서버 기본 세팅: ufw 80·443, swap 4 GB, Docker·Compose, Docker 로그 제한, Nginx, `/srv/nightingale/` |
| `server/issue-cert.sh` | HTTPS 인증서 발급(Let's Encrypt, webroot), Nginx HTTPS 전환, 자동 갱신 확인 |
| `nginx/nightingale.conf` | Nginx 사이트 설정 (HTTPS) |
| `nginx/nightingale-bootstrap.conf` | 인증서 받기 전에 쓰는 HTTP 설정 |
| `nginx/snippets/nightingale-proxy.conf` | 백엔드로 넘길 때 붙이는 헤더 |
| `compose.yaml` | 2단계 운영 compose: backend·postgres·rustfs·mock-emr·fall-ai·mosquitto. 백엔드는 `127.0.0.1:8080`, RustFS S3 API 는 `127.0.0.1:9000`, Mock EMR 은 `127.0.0.1:8091` 에만 연다. fall-ai·mosquitto 는 포트를 열지 않는다 |
| `mosquitto/` | 위치 MQTT 브로커 이미지: 설정, 토픽 권한(`acl`), 기동 때 `.env` 비밀번호로 계정을 만드는 `entrypoint.sh`. 아래 「위치 MQTT 브로커」 |
| `.env.example` | 서버 `.env` 에 들어갈 이름. 값은 `server/init-env.sh` 가 채운다 |
| `server/init-env.sh` | 서버 `.env` 를 만든다. 이미 있으면 `.env.example` 에 새로 생긴 항목만 덧붙인다. 비밀번호·서비스 키·JWT 키는 무작위 |
| `server/deploy-backend.sh` | 백엔드 배포: 빌드 → 기동 → 헬스체크. 실패하면 백엔드 로그를 출력하고 배포 전 이미지로 되돌린다. fall-ai 의 빌드 실패·모델 없음·헬스체크 실패는 배포를 막지 않고 경고(종료 코드 3)로 끝난다. 3단계 CI 도 쓴다 |
| `server/deploy-frontend.sh` | 대시보드 배포: `frontend/Dockerfile` 로 빌드해 `dist/` 만 꺼내 `/srv/nightingale/frontend` 를 바꾼다. 서버에 Node 불필요. 3단계 CI 도 쓴다 |
| `server/setup-runner.sh` | 3단계 CI Runner 설치: GitLab Runner(shell executor, job 1개씩, ubuntu 계정), JDK 21 |
| `server/notify-failure.sh` | 3단계 배포 실패 알림: MM 알림 채널에 머지한 사람을 @멘션한다. 웹훅 주소는 서버 `/srv/nightingale/mm-webhook` 에서 읽는다 |
| `../.gitlab-ci.yml` | CI 설정 (레포 루트). MR 검사, `dev` 머지 배포 |

서버 폴더는 `/srv/nightingale/` 하나로 모은다.

| 경로 | 내용 |
|---|---|
| `/srv/nightingale/frontend/` | 대시보드 빌드 결과(`dist/`). 바로 전 버전은 `frontend.prev/` |
| `/srv/nightingale/backups/` | DB 백업 (서버 밖에도 따로 보관한다) |
| `/srv/nightingale/.env` | 운영 비밀값. 권한 600, 커밋하지 않는다. 사본은 오명헌이 따로 보관 |
| `/srv/nightingale/logs/` | 백엔드 로그 파일. 재배포해도 남는다 (14일, 합계 1 GB 까지) |
| `/srv/nightingale/src/` | 수동 배포용 소스 (`backend/`, `frontend/`, `infra/`). CI 는 Runner 작업 폴더(`~/gitlab-runner/builds/`)에 따로 받는다 |

## 1단계: 서버 기본 세팅

방화벽을 건드리므로 **서버에 SSH 창을 하나 더 열어 두고** 진행한다(SSAFY 안내). 접속이 막혀도 열린 창으로 되돌릴 수 있다.

1. PC 에서 `infra/` 를 서버로 복사한다 (레포 루트에서, 키 경로는 각자).

   ```bash
   scp -i <키 경로>/server-key.pem -r infra ubuntu@server.example.com:~/
   ```

2. 서버에서 기본 세팅을 실행한다.

   ```bash
   sudo bash ~/infra/server/setup.sh
   ```

3. **새 SSH 창으로 접속되는지 확인한다.** 된 뒤에 다음으로 넘어간다.
4. 인증서를 받는다. 연습 실행이 통과해야 실제로 발급한다.

   ```bash
   sudo bash ~/infra/server/issue-cert.sh
   ```

5. 확인한다.

| 확인 | 명령 | 기대 결과 |
|---|---|---|
| 방화벽 | `sudo ufw status` | 22, 80/tcp, 443/tcp 만 ALLOW |
| swap | `swapon --show` | `/swapfile` 4G |
| Docker | `docker run --rm hello-world` (다시 로그인 후) | `Hello from Docker!` |
| HTTPS | 브라우저에서 `https://server.example.com` | 자물쇠 표시, "NightinGALE 서버 준비 중" |
| HTTP | `curl -I http://server.example.com` | `301` → https |
| 자동 갱신 | `systemctl list-timers certbot.timer` | 다음 실행 시각이 보인다 |

두 스크립트 모두 여러 번 실행해도 결과가 같다. 설정을 고쳤으면 다시 복사해서 다시 실행하면 된다.

## 2단계: 백엔드 배포

방화벽은 건드리지 않는다. PC 는 Git Bash 를 쓴다.

1. PC 에서 소스를 묶어 서버로 보낸다 (레포 루트에서). **커밋된 내용만** 묶인다. Windows 의 `core.autocrlf=true` 가 줄 끝을 CRLF 로 바꾸지 않게 끄고 묶는다 (CRLF 면 서버의 포맷 검사가 실패한다).

   ```bash
   git -c core.autocrlf=false archive -o nightingale-src.tar HEAD backend frontend infra embedded/uwb/positioning
   scp -i <키 경로>/server-key.pem nightingale-src.tar ubuntu@server.example.com:~/
   rm nightingale-src.tar
   ```

2. 서버에서 소스를 푼다.

   ```bash
   rm -rf /srv/nightingale/src && mkdir /srv/nightingale/src
   tar -xf ~/nightingale-src.tar -C /srv/nightingale/src && rm ~/nightingale-src.tar
   ```

3. **처음 한 번만**: 운영 비밀값 파일을 만들고 GMS 키를 넣는다.

   ```bash
   bash /srv/nightingale/src/infra/server/init-env.sh
   nano /srv/nightingale/.env     # OPENAI_API_KEY= 뒤에 GMS 키를 넣고 저장 (Ctrl+O, Enter, Ctrl+X)
   ```

   만든 뒤 사본을 PC 의 개인 폴더(레포 밖)에 받아 둔다. 서버가 초기화되면 이 사본으로 되돌린다.

   ```bash
   scp -i <키 경로>/server-key.pem ubuntu@server.example.com:/srv/nightingale/.env <개인 폴더>/nightingale.env
   ```

4. 배포한다. 처음에는 이미지 빌드로 몇 분 걸린다.

   ```bash
   bash /srv/nightingale/src/infra/server/deploy-backend.sh
   ```

5. 확인한다.

| 확인 | 명령 | 기대 결과 |
|---|---|---|
| 헬스체크 | `curl https://server.example.com/actuator/health` | `{"status":"UP",...}` |
| Swagger | 브라우저에서 `https://server.example.com/swagger-ui.html` | API 문서. Servers 주소가 `https://` |
| WebSocket | 아래 명령 | `HTTP/1.1 101` |
| 녹음 저장소 | `curl -s https://server.example.com/recordings/` | RustFS 의 `<Error><Code>AccessDenied</Code>...` (서명이 없어서). 대시보드 HTML 이 나오면 Nginx 설정이 적용되지 않은 것 |
| 내부 포트 | PC PowerShell 에서 `Test-NetConnection server.example.com -Port 5432` (8080, 8091, 9000, 9001 도) | `TcpTestSucceeded : False` |
| 로그 파일 | 서버에서 `tail /srv/nightingale/logs/backend.log` | 기동 로그. 다시 배포해도 앞 내용이 남는다 |

```bash
curl -si --http1.1 -m 5 -H "Connection: Upgrade" -H "Upgrade: websocket" \
  -H "Sec-WebSocket-Version: 13" -H "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==" \
  https://server.example.com/ws/wards/1 | head -1
```

코드를 바꿔 다시 배포할 때는 1, 2, 4 만 다시 한다.

**서버에서 자주 쓰는 명령**

```bash
cd /srv/nightingale/src/infra
docker compose --env-file /srv/nightingale/.env ps                # 상태 (모두 healthy 인지)
docker compose --env-file /srv/nightingale/.env logs -f backend   # 지금 컨테이너 로그
tail -f /srv/nightingale/logs/backend.log                         # 재배포 전 기록까지 남은 로그 파일
docker compose --env-file /srv/nightingale/.env restart backend   # 백엔드만 재시작 (.env 는 다시 읽지 않는다)
docker compose --env-file /srv/nightingale/.env up -d backend      # .env 값을 바꾼 뒤. 컨테이너를 새로 만들어 반영한다
```

운영 `.env` 의 `NIGHTINGALE_SECURITY_PERMITALL` 은 `false` 다. 이때 로그인(`POST /api/auth/login`)·헬스체크·API 문서 외 API 와 WebSocket 은 로그인 토큰이 있어야 한다. Swagger·curl 로 장치 등록이나 환자–태그 연결을 할 때도 먼저 로그인해 토큰을 붙인다(배치 등록은 수간호사 계정).

**DB·RustFS 콘솔 보기 (SSH 터널)**: 둘 다 서버 안(`127.0.0.1`)에만 열려 있다. PC 에서 터널을 연 채로 `localhost` 로 붙는다. 계정은 서버 `.env` 값이다.

```bash
ssh -i <키 경로>/server-key.pem -L 15432:127.0.0.1:5432 -L 19001:127.0.0.1:9001 ubuntu@server.example.com
# DB 도구: localhost:15432 / RustFS 콘솔: http://localhost:19001/rustfs/console/
```

## 2-2단계: 대시보드 배포

1. 소스를 서버에 올린다 (2단계 1, 2 와 같다).
2. 배포한다. 처음에는 의존성 설치로 몇 분 걸린다.

   ```bash
   bash /srv/nightingale/src/infra/server/deploy-frontend.sh
   ```

3. 확인한다.

| 확인 | 방법 | 기대 결과 |
|---|---|---|
| 대시보드 | 브라우저에서 `https://server.example.com` | 로그인 화면. Mock EMR 간호사 계정(`nurse01` / `demo1234` 등)으로 병동 화면까지 들어간다 |
| 새로고침 | `/login`, `/wards/1` 에서 새로고침 | 404 없이 같은 화면 |
| 캐시 | `curl -sI https://server.example.com/` 와 `/assets/` 아래 파일 | `index.html` 은 `no-cache`, assets 는 `immutable` |

**실서버 모드**: `VITE_USE_MOCK=false`(기본)로 빌드한다. 화면은 같은 도메인의 `/api/`·`/ws/`(Nginx → 백엔드)에서 실제 데이터를 받는다(S15P31C101-708). 목 시연 패널(`?demo=1`)은 실서버 모드에서 뜨지 않는다. 브라우저 안 가짜 데이터로 한 번만 올릴 때는 `VITE_USE_MOCK=true bash deploy-frontend.sh`.

**되돌리기**: 바로 전 버전으로 돌린다.

```bash
cd /srv/nightingale && mv frontend frontend.bad && mv frontend.prev frontend && rm -rf frontend.bad
```

## 3단계: CI/CD

| 언제 | 하는 일 | 기준 |
|---|---|---|
| MR 을 올리거나 커밋을 더 올릴 때 | backend `./gradlew build`(포맷·테스트), frontend lint·format·test·build(Docker 안에서) | 바뀐 폴더만. `.gitlab-ci.yml` 이 바뀌면 둘 다 |
| `dev` 에 머지될 때 | `deploy-backend.sh`, `deploy-frontend.sh` 로 서버에 배포 | `backend/`·`infra/compose.yaml` 이 바뀌면 백엔드, `frontend/` 가 바뀌면 대시보드 |

- Runner 는 이 서버의 shell executor 하나이고 한 번에 job 1개만 돈다. MR 이 몰리면 차례를 기다린다.
- backend 검사는 Gradle 빌드 캐시(`backend/gradle.properties`)를 쓴다. job 마다 작업 폴더의 `build/` 는 지워지지만 `~/.gradle/caches/build-cache-1` 은 남아서, 바뀌지 않은 컴파일·포맷 검사·테스트를 건너뛴다. 7일 동안 안 쓴 항목은 Gradle 이 지운다. 캐시가 잘못된 것 같으면 서버에서 `rm -rf ~/.gradle/caches/build-cache-1` 로 비운다.
- Runner 는 ubuntu 계정으로 돈다. 수동 배포와 같은 권한(docker, `/srv/nightingale`)이 필요해서다.
- 배포 job 은 `dev` 에서만 돈다. 비밀값은 GitLab 변수에 두지 않고 서버 `.env` 를 그대로 쓴다.

**설치 (처음 한 번)**

1. 소스를 서버에 올린다 (2단계 1, 2 와 같다).
2. JDK 21 과 Runner 를 설치한다.

   ```bash
   sudo bash /srv/nightingale/src/infra/server/setup-runner.sh
   ```

3. GitLab 프로젝트 → Settings → CI/CD → Runners → New project runner. Tags 는 `nightingale`, Run untagged jobs·Protected 는 체크하지 않는다. 만들면 `glrt-` 로 시작하는 토큰이 나온다.
4. 서버에서 등록한다. 토큰은 채팅·레포에 올리지 않는다.

   ```bash
   sudo gitlab-runner register    # URL https://lab.ssafy.com, 토큰, 이름 example-server, executor shell
   sudo gitlab-runner verify
   ```

5. 배포 실패 알림: MM 에 팀 비공개 알림 채널을 만들고 팀원을 모두 초대한다. 멘션은 채널 멤버에게만 울린다. 통합 → Incoming Webhooks 에서 그 채널로 웹훅을 만들고, 주소를 서버 파일에 넣는다. 주소는 채팅·레포·GitLab 변수에 올리지 않는다.

   ```bash
   install -m 600 /dev/null /srv/nightingale/mm-webhook
   nano /srv/nightingale/mm-webhook    # 주소 한 줄
   ```

   시험 메시지를 보내 확인한다. 아이디 자리에 본인 GitLab 아이디를 넣는다. MM 아이디와 같아야 멘션이 울린다.

   ```bash
   GITLAB_USER_LOGIN=<아이디> CI_COMMIT_TITLE=알림시험 CI_COMMIT_MESSAGE=알림시험 CI_PIPELINE_URL=https://lab.ssafy.com \
     bash /srv/nightingale/src/infra/server/notify-failure.sh
   ```

   GitLab 의 Mattermost notifications 연동은 켜지 않는다. 켜면 같은 실패가 두 번 올라온다.

**실패했을 때**

| 무엇이 | 보는 곳 | 서버 |
|---|---|---|
| MR 검사 | MR 화면의 파이프라인 → 실패한 job 로그 | 영향 없음 |
| 백엔드 배포 | `deploy-backend` job 로그. 컨테이너 상태와 백엔드 로그 끝부분이 찍힌다 | 배포 전 이미지로 자동으로 되돌린다 |
| 백엔드 배포 경고(주황) | `deploy-backend` job 로그 끝의 `경고` 목록. fall-ai 빌드 실패, 모델 폴더(`/srv/nightingale/models/harnet_h3`) 없음, fall-ai 헬스체크 실패 중 하나다 | 백엔드는 새 버전으로 돈다. 낙상 판정만 멈춘다(가속도는 저장). MM 알림은 가지 않는다 |
| 대시보드 배포 | `deploy-frontend` job 로그 | 빌드가 실패하면 바꾸지 않는다. 바꾼 뒤 문제가 보이면 2-2단계 되돌리기 |

- 배포가 실패하면 `notify-failure` job 이 MM 알림 채널에 머지한 사람을 @멘션하고 파이프라인 링크를 남긴다. 어느 job 이 실패했는지는 링크에서 본다. MR 검사 실패는 채널에 올리지 않는다. MR 화면과 GitLab 메일로 본인이 안다.

- 백엔드에 필수 환경 변수가 새로 생기면 배포가 기동 실패로 되돌아간다 (2026-10-30 `JWT_SECRET` 이 그랬다). `compose.yaml` 의 backend `environment` 와 `.env.example` 에 추가해 머지하고, 서버에서 `bash <소스>/infra/server/init-env.sh` 를 다시 돌려 빠진 값을 채운다. 값을 바꾼 뒤에는 PC 의 `.env` 사본도 다시 받아 둔다.
- 수동 배포(2단계·2-2단계 방법)도 그대로 쓸 수 있다. CI 가 막혔을 때 쓴다.
- Runner 상태는 `sudo gitlab-runner status`, 로그는 `journalctl -u gitlab-runner -f`.

## 위치 MQTT 브로커

백엔드가 앵커에게 받은 UWB 거리를 토픽 `nightingale/ranges` 로 넘기면, 파이썬 위치 서버(compose 의 `positioning`, `backend/positioning-service`)가 위치를 계산해 `nightingale/positions` 로 발행하고, 백엔드가 구독해 대시보드·앱으로 보낸다(POS-02, 서버 위치 계산 S15P31C101-625, 설계 `docs/위치추정/서버_위치계산_설계.md`). 브로커는 compose 의 `mosquitto`(Mosquitto 2.0.22)다. 포트를 열지 않아 같은 compose 의 컨테이너만 `mosquitto:1883` 으로 붙는다. 익명 접속은 막는다.

| 계정 | 쓰는 곳 | 권한 | 비밀번호(`.env`) |
|---|---|---|---|
| `backend` | 백엔드 | `nightingale/positions` 읽기, `nightingale/ranges` 쓰기 | `MQTT_BACKEND_PASSWORD` |
| `positioning` | 파이썬 위치 서버 | `nightingale/ranges` 읽기, `nightingale/positions` 쓰기 | `MQTT_POSITIONING_PASSWORD` |

- 비밀번호는 `init-env.sh` 가 무작위로 만든다. 브로커는 기동할 때마다 이 값으로 해시 비밀번호 파일을 컨테이너 안에 새로 만든다. 해시는 커밋하지 않는다.
- 권한 파일(`mosquitto/acl`)에 없는 토픽·계정은 모두 막힌다. 막힌 발행은 오류 없이 버려지고, 막힌 구독은 아무것도 받지 못한다.
- 설정·권한 파일은 이미지에 들어간다. `mosquitto/` 를 바꿔 dev 에 머지하면 CI 가 이미지를 다시 만들고 컨테이너도 새로 띄운다.
- 저장하지 않는다(`persistence false`). 위치는 최신 값만 의미가 있어, 브로커가 재시작하면 전달 못 한 메시지는 버린다.

서버에서 확인할 때(서버 안에서 실행. 비밀번호는 화면에 나오지 않게 `.env` 에서 읽는다):

```bash
# 브로커 상태와 백엔드 연결
docker ps --filter name=mosquitto --format "table {{.Names}}\t{{.Status}}"   # (healthy)
docker logs nightingale-backend-1 2>&1 | grep "MQTT" | tail -3                 # MQTT subscribed nightingale/positions, publish UWB ranges
docker logs nightingale-positioning-1 2>&1 | tail -3                             # MQTT connected … subscribe nightingale/ranges, new tag …

# 지금 오가는 위치 보기 (읽기 전용 계정. Ctrl+C 로 끈다)
docker exec -it nightingale-mosquitto-1 sh -c 'mosquitto_sub -h 127.0.0.1 -u backend -P "$MQTT_BACKEND_PASSWORD" -t nightingale/positions -v'
# 백엔드가 넘기는 거리 보기 (positioning 계정만 읽을 수 있다)
docker exec -it nightingale-mosquitto-1 sh -c 'mosquitto_sub -h 127.0.0.1 -u positioning -P "$MQTT_POSITIONING_PASSWORD" -t nightingale/ranges -v'
```

시험 위치 하나 보내기(위치 서버 대신. 형식은 UWB 계획서 6.2). 받은 태그는 `GET /api/devices/patient-tag-01` 의 `online` 이 `true` 가 되고 `lastSeenAt` 이 찍힌다:

```bash
docker exec nightingale-mosquitto-1 sh -c 'mosquitto_pub -h 127.0.0.1 -u positioning -P "$MQTT_POSITIONING_PASSWORD" -t nightingale/positions -q 1 -m "{\"target_id\":\"patient-tag-01\",\"target_kind\":\"patient_tag\",\"x_m\":1.0,\"y_m\":3.5,\"zone_id\":\"room-101\",\"state\":\"valid\",\"measured_at_ms\":$(date +%s)000}"'
```

| 증상 | 원인과 대처 |
|---|---|
| 백엔드 로그에 `MQTT subscribed` 가 없다 | 브로커가 안 떴거나 비밀번호가 다르다. `docker logs nightingale-mosquitto-1` 에 `not authorised` 가 있으면 비밀번호 문제다. `.env` 를 고쳤으면 다시 배포해 두 컨테이너가 같은 값을 받게 한다 |
| 위치가 안 나온다(거리는 들어옴) | `nightingale/ranges` 에 앵커 3개(A 는 `c33-02`) 거리가 모두 오는지 본다. 하나라도 빠지면 계산하지 않는다. 위치 서버 로그에 `new tag` 가 없으면 거리를 못 받는 것이다 |
| 발행했는데 백엔드가 못 받는다 | 계정·토픽 권한을 본다. `positioning` 계정으로 `nightingale/positions` 에만 발행할 수 있다. 백엔드 로그에 `위치 버림(...)`(형식 오류, 장치 테이블에 없는 태그, 병동 없는 태그. 같은 대상은 한 번만) 이나 `MQTT position message ignored (JSON 아님)` 이 있으면 받기는 했지만 버린 것이다 |
| 배포가 「설정 확인」에서 멈춘다 | `.env` 에 `MQTT_*_PASSWORD` 가 없다. `bash <소스>/infra/server/init-env.sh` 로 채운다 |

## 시연 입구 (이상행동 판정 등)

개발·시연용 API(`/api/internal/dev/**`)는 운영에서 기본으로 꺼져 있다(`NIGHTINGALE_DEV_ENABLED=false`). 켜면 새벽 2시 이상행동 판정을 기다리지 않고 웹 환자 카드의 이상 패턴을 바로 만들 수 있다(S15P31C101-745). 재생 위치·가짜 경보·Mock EMR 조작 입구도 같이 열린다.

- Nginx 는 `/api/internal/` 을 밖에 열지 않는다(센서 입구 3개만 예외). PC 의 Swagger·curl 로 부르면 404 다. 서버에 SSH 로 들어가 `127.0.0.1:8080` 으로 부른다.
- 서비스 키는 `REPLAY_SERVICE_KEY` 다. 켰는데 이 키가 비어 있으면 백엔드가 뜨지 않는다(`REPLAY 서비스 키가 설정되지 않았습니다`). 끈 상태에서는 비어 있어도 된다.
- 시연으로 만든 하루 기록·판정은 운영 DB 에 남는다. 판정에는 재생(REPLAY) 표시가 붙는다.

켜기(서버 안에서. 키는 화면에 나오지 않는다):

```bash
ENV_FILE=/srv/nightingale/.env
sed -i '/^REPLAY_SERVICE_KEY=$/d' "$ENV_FILE"                     # 빈 줄이 있으면 지운다
grep -q '^REPLAY_SERVICE_KEY=' "$ENV_FILE" || echo "REPLAY_SERVICE_KEY=$(openssl rand -hex 32)" >> "$ENV_FILE"
sed -i 's/^NIGHTINGALE_DEV_ENABLED=.*/NIGHTINGALE_DEV_ENABLED=true/' "$ENV_FILE"
```

그다음 백엔드를 새로 만든다. GitLab 의 dev 최신 파이프라인에서 `deploy-backend` 를 다시 실행(Retry)하면 된다. 배포가 서버 `.env` 를 다시 읽고, 기동에 실패하면 이전 이미지로 되돌린다. `/srv/nightingale/src` 의 compose 로 직접 `up -d backend` 할 때는 그 소스가 이 변경 뒤 것인지 먼저 본다. 옛 compose 는 `REPLAY_SERVICE_KEY` 를 넘기지 않아 백엔드가 뜨지 않는다.

켜졌는지 확인하고 부르기(서버 안에서):

```bash
curl -s http://127.0.0.1:8080/v3/api-docs | grep -o '/api/internal/dev/behavior/[a-z-]*' | sort -u   # scenario·run·daily-mobility 가 나오면 켜진 것
KEY=$(grep '^REPLAY_SERVICE_KEY=' /srv/nightingale/.env | cut -d= -f2-)
# 정상 10일 + 11일째부터 걸음이 느려지는 14일 기록을 넣고 바로 판정한다. 웹 환자 카드에 이상 패턴이 뜬다
curl -s -X POST http://127.0.0.1:8080/api/internal/dev/behavior/scenario -H "X-Service-Key: $KEY" -H "Content-Type: application/json" \
  -d '{"tagId":"patient-tag-01","emrPatientId":"P-0003","days":14,"declineFromDay":11}'
```

끄기: `.env` 의 `NIGHTINGALE_DEV_ENABLED=false` 로 되돌리고 같은 방법으로 백엔드를 새로 만든다. 키는 남겨 둬도 된다(끈 상태에서는 쓰이지 않는다).

## Nginx 설정을 바꿀 때

CI 는 Nginx 설정을 배포하지 않는다. `nginx/` 를 바꿔 머지했으면 팀에 미리 알리고 서버에서 직접 적용한다. 소스는 2단계 1, 2 로 올린다.

```bash
sudo install -m 644 /srv/nightingale/src/infra/nginx/snippets/nightingale-proxy.conf /etc/nginx/snippets/nightingale-proxy.conf
sudo install -m 644 /srv/nightingale/src/infra/nginx/nightingale.conf /etc/nginx/sites-available/nightingale
sudo nginx -t && sudo systemctl reload nginx
```

`nginx -t` 가 실패하면 reload 하지 않으므로 이전 설정이 그대로 돈다. 파일을 고쳐 다시 올린다.

## Mock EMR 화면 (팀원용, 비밀번호)

시연용 Mock EMR 의 명단·환자 화면과 API 문서를 팀원이 브라우저로 본다.

- 화면: https://server.example.com/mock-emr/
- API 문서: https://server.example.com/mock-emr/swagger-ui.html

Mock EMR 은 인증이 없어(환자 수정, 초기화 API `POST /admin/reset` 가능. 화면 버튼은 없다) Nginx 가 비밀번호(Basic 인증)를 건다. 아이디는 `team` 하나를 같이 쓴다. 비밀번호는 팀 채널로만 공유하고 저장소·노션에 적지 않는다.

처음 한 번(또는 비밀번호를 바꿀 때) 서버에서 비밀번호 파일을 만든다. 비밀번호는 입력 창에서 두 번 묻는다.

```bash
printf 'team:%s\n' "$(openssl passwd -apr1)" | sudo tee /etc/nginx/nightingale-mock-emr.htpasswd >/dev/null
sudo chown root:www-data /etc/nginx/nightingale-mock-emr.htpasswd
sudo chmod 640 /etc/nginx/nightingale-mock-emr.htpasswd
```

그다음 위 「Nginx 설정을 바꿀 때」로 설정을 올린다. 파일을 만들기 전에 설정부터 올려도 `nginx -t` 는 통과하고, 그동안 화면은 열리지 않는다(401·403). 비밀번호만 바꿀 때는 reload 하지 않아도 된다.

| 증상 | 확인 |
|---|---|
| 비밀번호를 맞게 넣어도 403 | 비밀번호 파일이 없거나 Nginx(www-data)가 읽을 수 없다. 위 세 줄을 다시 실행한다 |
| 502 | Mock EMR 이 꺼져 있거나 8091 이 안 열려 있다. `docker compose ... ps mock-emr`, 배포가 이 compose 로 다시 만들었는지 본다 |
| 화면은 뜨는데 표가 비고 오류 | 브라우저 개발자 도구에서 요청 주소가 `/mock-emr/api/...` 인지 본다. `/api/...` 로 가면 Mock EMR 화면 코드가 옛 버전이다 |

## 서버가 초기화됐을 때

SSAFY 서버는 SSH 차단·공개키 삭제·퍼미션 변경·해킹 시 복구할 수 없고 초기화만 된다. 이때는 위 1단계를 처음부터 다시 실행한다.

- 인증서 실제 발급은 같은 도메인 기준 주 5회로 제한된다. 초기화를 여러 번 반복하면 막힐 수 있다.
- 2단계는 `init-env.sh` 대신 보관해 둔 `.env` 사본을 `/srv/nightingale/.env` 로 올리고, 배포한 뒤 DB 백업을 복원한다. PC 를 거친 사본은 줄 끝이 CRLF 로 바뀌어 있을 수 있다. 그대로 두면 비밀번호 끝에 `\r` 이 붙어 DB 에 못 붙으므로 먼저 맞춘다.

  ```bash
  sed -i 's/\r$//' /srv/nightingale/.env && chmod 600 /srv/nightingale/.env
  ```

- 3단계는 `setup-runner.sh` 를 다시 돌리고 Runner 를 새로 등록한다. GitLab Runners 화면에 남은 옛 Runner 는 지운다.

## 주의

- **ufw 를 끄지 않는다. 22 번을 막지 않는다. `~/.ssh/authorized_keys` 를 지우지 않는다.** 접속이 끊기면 초기화밖에 방법이 없다.
- **Docker 로 공개한 포트는 ufw 를 우회한다.** SSAFY 클라우드 방화벽이 1024~65535 를 열어 두어서, compose 에 `ports: "5432:5432"` 처럼 쓰면 그대로 인터넷에 노출된다. 운영 compose 는 `127.0.0.1:` 에만 공개한다.
- **`docker compose down -v` 를 쓰지 않는다.** `-v` 는 DB·저장소 볼륨까지 지운다. 내리기만 할 때는 `down`.
- **`.env` 의 `POSTGRES_PASSWORD` 만 바꾸지 않는다.** DB 비밀번호는 DB 를 처음 만들 때 정해져서, 파일만 바꾸면 백엔드가 DB 에 못 붙는다.
- 서버 시간대는 UTC 로 둔다. DB 도 UTC 로 저장한다.
- 인증서는 이메일 없이 등록했다. Let's Encrypt 는 2025-06 부터 만료 알림 메일을 보내지 않으므로 갱신은 `certbot.timer` 와 `certbot renew --dry-run` 으로 확인한다.

## 다음 단계

| 단계 | 내용 |
|---|---|
| 3-2 | 보류. Dozzle(컨테이너 로그 웹 화면). 지금은 job 로그·MM 알림·로그 파일로 충분하다. 로그를 자주 보게 되면 127.0.0.1 에만 열고 SSH 터널로 본다 |
| 5 | AI 추론 서버 |
