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
                  └─ /api/internal/            → 404 (내부 서비스 전용)

docker 내부망: backend, postgres, rustfs, mock-emr, (ai)   ← 2단계
```

| 경로 | 내용 |
|---|---|
| `server/setup.sh` | 1단계 서버 기본 세팅: ufw 80·443, swap 4 GB, Docker·Compose, Docker 로그 제한, Nginx, `/srv/nightingale/` |
| `server/issue-cert.sh` | HTTPS 인증서 발급(Let's Encrypt, webroot), Nginx HTTPS 전환, 자동 갱신 확인 |
| `nginx/nightingale.conf` | Nginx 사이트 설정 (HTTPS) |
| `nginx/nightingale-bootstrap.conf` | 인증서 받기 전에 쓰는 HTTP 설정 |
| `nginx/snippets/nightingale-proxy.conf` | 백엔드로 넘길 때 붙이는 헤더 |

서버 폴더는 `/srv/nightingale/` 하나로 모은다.

| 경로 | 내용 |
|---|---|
| `/srv/nightingale/frontend/` | 대시보드 빌드 결과(`dist/`) |
| `/srv/nightingale/backups/` | DB 백업 (서버 밖에도 따로 보관한다) |
| `/srv/nightingale/.env` | 운영 비밀값. 권한 600, 커밋하지 않는다 (2단계) |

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

## 서버가 초기화됐을 때

SSAFY 서버는 SSH 차단·공개키 삭제·퍼미션 변경·해킹 시 복구할 수 없고 초기화만 된다. 이때는 위 1단계를 처음부터 다시 실행한다.

- 인증서 실제 발급은 같은 도메인 기준 주 5회로 제한된다. 초기화를 여러 번 반복하면 막힐 수 있다.
- 2단계 이후에는 `.env` 복원(사본 보관자: 오명헌), 서비스 기동, DB 백업 복원 순서가 추가된다.

## 주의

- **ufw 를 끄지 않는다. 22 번을 막지 않는다. `~/.ssh/authorized_keys` 를 지우지 않는다.** 접속이 끊기면 초기화밖에 방법이 없다.
- **Docker 로 공개한 포트는 ufw 를 우회한다.** SSAFY 클라우드 방화벽이 1024~65535 를 열어 두어서, compose 에 `ports: "5432:5432"` 처럼 쓰면 그대로 인터넷에 노출된다. 운영 compose 는 `127.0.0.1:` 에만 공개한다.
- 서버 시간대는 UTC 로 둔다. DB 도 UTC 로 저장한다.
- 인증서는 이메일 없이 등록했다. Let's Encrypt 는 2025-06 부터 만료 알림 메일을 보내지 않으므로 갱신은 `certbot.timer` 와 `certbot renew --dry-run` 으로 확인한다.

## 다음 단계

| 단계 | 내용 |
|---|---|
| 2 | 운영 compose(내부 포트 비공개, `restart: unless-stopped`, 프로젝트 이름 `nightingale` 고정), 백엔드 Dockerfile, 서버 `.env` |
| 3 | GitLab Runner(shell executor), `.gitlab-ci.yml` |
