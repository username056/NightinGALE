# CI/CD 방식 비교 (GitLab CI·Jenkins)

Jira: S15P31C101-100

SSAFY가 지급하는 EC2 1대에 관제 서버·웹 대시보드·AI·DB를 올리는 기준으로, 빌드·배포 자동화를 GitLab CI(자체 Runner)로 할지 Jenkins로 할지 비교한다. 단일 EC2에서의 배포 방식(Docker Compose, Nginx, HTTPS, 무중단 여부, 비밀값 관리)도 같이 정리한다. 기준 설계는 dev 브랜치 `docs/계획서/프로젝트_계획서_스마트요양병원시스템_초안.md`(4.1, 7.5.4, 7.6, 7.7, 8, 9, 10)이다. 조사일은 2026-10 기준이며, 공식 문서로 확인하지 못한 항목은 "(확인 필요)"로 표시한다.

## 1. 조사 배경

### 1.1 현재 설계

| 항목 | 계획서 내용 |
|---|---|
| 서버 | AWS EC2 1대 (SSAFY 지급, 8장 구매 물품) |
| infra | AWS EC2, Docker Compose, Nginx (9장) |
| backend | 미정. 후보 Spring Boot / NestJS / FastAPI, DB 후보 PostgreSQL, 실시간 WebSocket (9장) |
| frontend | 웹 대시보드. 후보 React, TypeScript (9장) |
| ai | Python, NumPy/Pandas/scikit-learn, GMS GPT API (9장) |
| 외부 입력 | 게이트웨이 브리지(노트북) → HTTPS `POST /api/ingest/lora`, 앵커 Wi-Fi 직접 → `POST /api/ingest/anchor` (7.5.4, 7.6) |
| 실시간 | `/ws/wards/{id}` WebSocket (7.6) |
| 저장소 | SSAFY GitLab `lab.ssafy.com/s15-final/S15P31C101`, 모노레포(ai/ android/ backend/ data/ docs/ embedded/ frontend/ hardware/) |
| 브랜치 | feature → dev (MR), master |

### 1.2 정해야 할 것

- 파이프라인 도구: GitLab CI(자체 Runner) vs Jenkins.
- 모노레포에서 **바뀐 폴더만** 빌드·배포하는 방법.
- 어느 브랜치에 push되면 EC2에 배포하는지.
- 이미지를 EC2에서 바로 빌드할지, 레지스트리를 거칠지.
- HTTPS, WebSocket 프록시, 비밀값(.env) 관리.

### 1.3 SSAFY 환경 전제 (대부분 확인 필요)

| 항목 | 알려진 내용 | 상태 |
|---|---|---|
| EC2 사양 | SSAFY 프로젝트에서 4 vCPU / 16GB급, Ubuntu가 흔하다고 알려져 있다. 공개 자료로는 찾지 못했다 | 확인 필요 (지급 후 `nproc`, `free -h`, `df -h`로 확인) |
| 접속 | 지급된 `.pem` 키로 `ubuntu@` SSH 접속. 키 파일은 권한을 400으로 둔다 | 확인 필요 |
| 포트·보안그룹 | 보안그룹을 팀이 직접 바꿀 수 없고 ufw로만 조절하는 경우가 있다고 알려져 있다. ufw를 켤 때 22번 허용을 먼저 넣지 않으면 SSH가 끊긴다 | 확인 필요 |
| 도메인 | SSAFY가 팀별 도메인(`*.p.ssafy.io` 형태)을 주는 사례가 있다고 알려져 있다 | 확인 필요 (HTTPS 인증서 발급 전제) |
| GitLab 공용 Runner | lab.ssafy.com에서 공용(shared/instance) Runner를 제공하는지 공개 자료로 확인하지 못했다. 팀이 EC2에 Jenkins를 설치하거나 Runner를 직접 등록하는 사례가 일반적이다 | 확인 필요 |
| 프로젝트 Runner 등록 권한 | Settings > CI/CD > Runners 메뉴가 팀원 권한(Maintainer 이상)으로 열리는지 | 확인 필요 |
| Webhook 권한 | Settings > Webhooks 메뉴 접근 권한 | 확인 필요 |
| Container Registry | 자체 설치(self-managed) GitLab은 관리자가 켜야 레지스트리가 활성화된다. lab.ssafy.com에서 켜져 있는지 | 확인 필요 (프로젝트 좌측 메뉴 Deploy > Container Registry 유무) |
| 알림 | SSAFY는 Mattermost를 쓰고, 빌드 결과를 Mattermost Incoming Webhook으로 보내는 팀이 많다 | 확인 필요 (채널 웹훅 생성 권한) |

## 2. GitLab CI (자체 Runner)

### 2.1 구성

- 저장소 루트의 `.gitlab-ci.yml`에 stage·job을 적는다. push·MR이 생기면 GitLab이 파이프라인을 만들고, 등록된 **Runner**가 job을 가져가 실행한다.
- 공용 Runner가 없으면 EC2에 `gitlab-runner`를 설치하고 프로젝트 Runner로 등록한다.
- 현재 등록 방식: GitLab UI에서 프로젝트 Runner를 만들고 받은 **runner authentication token(`glrt-` 접두사)** 으로 `sudo gitlab-runner register --url https://lab.ssafy.com --token glrt-...`를 실행한다. 예전 registration token 방식은 deprecated이고 GitLab 20.0에서 제거 예정이다. lab.ssafy.com 버전에 따라 어느 방식이 열려 있는지 다를 수 있다 (확인 필요).
- `tags`를 붙여 우리 job만 이 Runner에서 돌게 한다.

### 2.2 Executor 선택

| 항목 | shell executor | docker executor |
|---|---|---|
| 실행 위치 | EC2 호스트에서 직접 셸 실행 | job마다 새 컨테이너 |
| 환경 | 이전 clone을 재사용, 깨끗한 환경 보장 없음 | 매번 깨끗한 환경, `image`·`services` 사용 가능 |
| 의존성 | 호스트에 JDK/Node/Python 등 직접 설치 | 이미지에 포함 |
| 보안 | 파일시스템 보호 없음. job이 Runner 토큰·다른 job 캐시·코드에 접근할 수 있다 | 기본적으로 호스트 파일시스템 접근 불가 (설정에 따라 탈출 가능) |
| 상태 | maintenance mode (보안 패치만, 새 기능 없음) | 권장 |
| 단일 EC2 배포 | `docker compose up -d`를 호스트에서 바로 실행. 가장 간단 | 호스트 Docker를 쓰려면 `/var/run/docker.sock` 마운트 필요 (사실상 호스트 root 권한과 같음) |

- 우리 경우 빌드는 Dockerfile 안에서(멀티 스테이지) 하고, Runner는 `docker build`·`docker compose`만 부르면 된다. 그래서 호스트에 언어 런타임을 깔 필요가 없다.
- **추천**: shell executor + `gitlab-runner` 사용자를 `docker` 그룹에 추가. 팀원만 push하는 비공개 저장소라 shell의 격리 부족은 감수할 만하다. 단 Runner 토큰·`.env`가 같은 호스트에 있다는 점은 인지한다.

### 2.3 모노레포 경로 필터 (`rules:changes`)

- `rules:changes`로 특정 경로가 바뀐 경우에만 job을 실행한다.
- 브랜치 파이프라인(push)에서는 **그 브랜치의 이전 커밋과** 비교하고, MR 파이프라인에서는 **대상 브랜치와** 비교한다.
- **주의**: 새 브랜치를 처음 push했을 때나 push 이벤트가 없는 파이프라인(태그, 스케줄, 수동)에서는 `rules:changes`가 **항상 true**가 되어 모든 job이 돈다. 이걸 막으려면 `rules:changes:compare_to`(브랜치명·태그·SHA)를 쓴다.
- 여러 커밋을 한 번에 push하면 비교 기준이 "push 이전 커밋"인지 "직전 커밋"인지가 결과에 영향을 준다. 우리 브랜치 흐름에서는 dev 병합 시점만 배포하므로 큰 문제는 아니지만 실측으로 확인한다 (확인 필요).

### 2.4 비밀값 (CI/CD Variables)

| 옵션 | 동작 | 제약 |
|---|---|---|
| Masked | job 로그에 `[MASKED]`로 표시 | 한 줄, 공백 없음, 8자 이상. 변형 출력(이스케이프 등)은 가려지지 않는다. "완전한 보호 수단은 아니다"라고 문서에 명시 |
| Masked and hidden | 마스킹 + 설정 화면에서도 다시 볼 수 없음 | 생성할 때만 지정 가능 |
| Protected | protected 브랜치·태그 파이프라인에서만 주입 | dev·master를 protected로 두면 feature 브랜치 job에서는 못 읽는다 |
| File type | 값이 임시 파일로 쓰이고 변수에는 파일 경로가 들어간다 | `.env` 통째로 넣기에 적합 |

- 운영 `.env`는 File type + Protected 변수(`ENV_FILE`)로 두고, 배포 job에서 `cp "$ENV_FILE" /srv/app/.env`로 쓴다. 또는 EC2에 `.env`를 한 번 손으로 두고 CI에서는 건드리지 않는다(더 단순).

### 2.5 예시 `.gitlab-ci.yml` (shell executor, 경로 필터)

```yaml
stages: [build, deploy]

variables:
  APP_DIR: /srv/app            # EC2의 compose 디렉터리 (예시)

workflow:
  rules:
    - if: $CI_PIPELINE_SOURCE == "merge_request_event"
    - if: $CI_COMMIT_BRANCH == "dev" || $CI_COMMIT_BRANCH == "master"

.backend_changes: &backend_changes
  paths: [backend/**/*]
  compare_to: refs/heads/dev   # 새 브랜치 첫 push에서 전부 도는 것 방지 (MR에서는 대상 브랜치와 비교)

build-backend:
  stage: build
  tags: [s15p31c101-ec2]
  rules:
    - changes: *backend_changes
  script:
    - docker build -t s15/backend:$CI_COMMIT_SHORT_SHA -t s15/backend:latest backend/

build-frontend:
  stage: build
  tags: [s15p31c101-ec2]
  rules:
    - changes: { paths: [frontend/**/*], compare_to: refs/heads/dev }
  script:
    - docker build -t s15/frontend:$CI_COMMIT_SHORT_SHA -t s15/frontend:latest frontend/

deploy:
  stage: deploy
  tags: [s15p31c101-ec2]
  rules:
    - if: $CI_COMMIT_BRANCH == "dev"
      changes: [backend/**/*, frontend/**/*, ai/**/*, infra/**/*]
  environment: { name: demo }
  script:
    - cp "$ENV_FILE" "$APP_DIR/.env"          # File type + Protected 변수
    - cp infra/docker-compose.yml "$APP_DIR/"
    - cd "$APP_DIR" && docker compose up -d --remove-orphans
    - docker image prune -f
  after_script:
    - >
      curl -s -X POST -H 'Content-Type: application/json'
      -d "{\"text\":\"[deploy] $CI_COMMIT_REF_NAME $CI_COMMIT_SHORT_SHA → $CI_JOB_STATUS\"}"
      "$MM_WEBHOOK_URL"
```

- MR 파이프라인에서는 build만 돌아 "빌드 깨짐"을 병합 전에 잡는다. 배포는 dev 병합 후 push 파이프라인에서만 한다.
- `compare_to` 값과 MR 파이프라인을 같이 쓸 때 기대대로 도는지는 실측한다 (확인 필요). 문서는 merged results 파이프라인·포크에서 결과가 예상과 다를 수 있다고 경고한다.
- 모노레포 경로가 `infra/`가 없으면 compose·nginx 설정을 둘 폴더를 정해야 한다 (결정 필요, 4장).

## 3. Jenkins

### 3.1 구성

- 공식 문서는 `jenkins/jenkins` 이미지(현재 LTS, Docker CLI 미포함)를 기반으로 Docker CLI를 추가한 이미지를 만들어 띄우고, `/var/jenkins_home`을 볼륨에 두는 방식을 안내한다. Docker 명령은 `docker:dind` 또는 호스트 소켓 마운트로 실행한다.
- SSAFY 팀 블로그에서는 `docker run -d -p 8081:8080 -p 50000:50000 jenkins/jenkins:lts`처럼 띄우고 Nginx `/jenkins` 경로로 프록시하는 구성이 흔하다.
- 최소 사양은 RAM 256MB, 디스크 1GB(컨테이너로 돌리면 10GB 권장). 소규모 팀 권장은 RAM 4GB 이상, 디스크 50GB 이상이다. 같은 EC2에서 서비스·DB·모니터링과 메모리를 나눠 쓴다는 점이 부담이다.

### 3.2 GitLab 연동

- **GitLab Plugin**: GitLab Webhook을 `https://JENKINS_URL/project/<JOB>`로 보낸다. `/job/.../build` URL은 플러그인을 우회하므로 쓰지 않는다.
- 인증은 job별 Secret Token(job 설정 Advanced에서 생성 → GitLab Webhook Secret Token 칸에 입력) 또는 Jenkins 사용자 API 토큰.
- Jenkinsfile에서 `triggers { gitlab(triggerOnPush: true, triggerOnMergeRequest: true, ...) }`를 쓰려면 **job을 한 번 수동 실행**해야 트리거 설정이 반영된다.
- `gitlabCommitStatus`로 빌드 결과를 GitLab 커밋·MR에 표시할 수 있다. SCM checkout 뒤에 둬야 400 오류를 피한다.
- 플러그인은 GitLab·CloudBees가 공식 지원하지 않는 커뮤니티 플러그인이다. 2026-09에 보안 권고가 나온 적이 있어 최신 버전으로 유지한다.
- lab.ssafy.com에서 EC2 Jenkins로 Webhook이 나가려면 EC2의 Jenkins 포트(또는 443 `/jenkins`)가 lab.ssafy.com에서 접근 가능해야 한다 (확인 필요).

### 3.3 모노레포 경로 필터

- Declarative Pipeline의 `when { changeset "backend/**" }`로 stage를 거른다. 비교 기준은 Jenkins가 기억하는 직전 빌드 이후 변경분이다(첫 빌드는 변경분이 비어 있을 수 있다) (확인 필요).

### 3.4 예시 Jenkinsfile

```groovy
pipeline {
  agent any
  triggers { gitlab(triggerOnPush: true, triggerOnMergeRequest: false, branchFilterType: 'NameBasedFilter', includeBranchesSpec: 'dev') }
  environment { APP_DIR = '/srv/app' }
  stages {
    stage('Backend') {
      when { changeset 'backend/**' }
      steps { sh 'docker build -t s15/backend:latest backend/' }
    }
    stage('Frontend') {
      when { changeset 'frontend/**' }
      steps { sh 'docker build -t s15/frontend:latest frontend/' }
    }
    stage('Deploy') {
      steps {
        withCredentials([file(credentialsId: 'app-env', variable: 'ENV_FILE')]) {
          sh 'cp "$ENV_FILE" $APP_DIR/.env && cp infra/docker-compose.yml $APP_DIR/'
          sh 'cd $APP_DIR && docker compose up -d --remove-orphans && docker image prune -f'
        }
      }
    }
  }
  post {
    always {
      withCredentials([string(credentialsId: 'mm-webhook', variable: 'MM')]) {
        sh """curl -s -X POST -H 'Content-Type: application/json' -d '{"text":"[jenkins] ${env.JOB_NAME} #${env.BUILD_NUMBER} ${currentBuild.currentResult}"}' "\$MM" """
      }
    }
  }
}
```

- 비밀값은 Jenkins Credentials(Secret file, Secret text)에 두고 `withCredentials`로 꺼낸다.

## 4. 비교 표

| 기준 | GitLab CI + 자체 Runner | Jenkins (EC2 Docker) |
|---|---|---|
| 초기 설정 | Runner 설치·등록 1회 + `.gitlab-ci.yml` | Jenkins 컨테이너, 초기 비밀번호, 플러그인, Credentials, Webhook, job 생성 |
| 전제 권한 | 프로젝트 Runner 생성 권한 (확인 필요) | Webhook 설정 권한 + lab.ssafy.com → EC2 접근 (확인 필요) |
| 상시 자원 | `gitlab-runner` 프로세스 하나 (가벼움, 수치 확인 필요) | JVM 상주. 소규모 팀 권장 RAM 4GB 이상 |
| 노출 포트 | 없음 (Runner가 GitLab으로 polling) | Jenkins UI (8080/8081 또는 Nginx `/jenkins`) |
| 모노레포 경로 필터 | `rules:changes` + `compare_to`, 문서화 잘 됨 | `when { changeset }`, 첫 빌드·다중 커밋 동작 확인 필요 |
| 결과 표시 | MR·커밋에 기본 표시 | `gitlabCommitStatus` 설정 필요 |
| 비밀값 | CI/CD Variables (masked/hidden/protected/file) | Credentials + `withCredentials` |
| 설정 위치 | 저장소 안 YAML (MR로 리뷰 가능) | Jenkinsfile은 저장소, job·플러그인·Credentials는 Jenkins UI |
| 학습 비용 | YAML 문법만 | Jenkins UI + Groovy + 플러그인 |
| SSAFY 관행 | 사례는 있으나 적은 편 (확인 필요) | 블로그·포팅 매뉴얼 사례가 많다. 컨설턴트가 익숙할 가능성 (확인 필요) |
| 실패 위험 | lab.ssafy.com에서 Runner 등록이 막혀 있으면 불가 | 메모리 부족, 플러그인 버전 충돌 |

## 5. 단일 EC2 배포 방식

### 5.1 이미지 빌드 위치

| 방식 | 내용 | 평가 |
|---|---|---|
| EC2에서 빌드 (레지스트리 없음) | Runner/Jenkins가 같은 EC2에서 `docker build` → `docker compose up` | 가장 단순. 빌드 중 CPU·메모리를 서비스와 나눠 쓴다 |
| GitLab Container Registry | 빌드 후 push, EC2에서 pull | lab.ssafy.com에서 켜져 있는지 확인 필요. 서버가 하나라 이점이 작다 |
| Docker Hub | 공개 저장소면 무료 (비공개 정책 확인 필요) | 이미지가 공개될 수 있어 비밀값이 들어가지 않게 주의 |

- 서버가 1대이므로 **EC2에서 직접 빌드**를 기본으로 한다. 롤백용으로 `:커밋SHA` 태그를 함께 남기고, `docker image prune`으로 디스크를 관리한다.
- 프론트엔드 빌드(Node)·Spring 빌드(Gradle)는 메모리를 많이 쓸 수 있다. 서비스와 동시에 돌 때 영향은 실측한다 (확인 필요).

### 5.2 docker-compose 골격 (예시)

```yaml
services:
  nginx:
    image: nginx:stable
    ports: ["80:80", "443:443"]
    volumes:
      - ./nginx/conf.d:/etc/nginx/conf.d:ro
      - ./certbot/www:/var/www/certbot:ro
      - ./certbot/conf:/etc/letsencrypt:ro
    depends_on: [backend, frontend]
    restart: unless-stopped
  backend:
    image: s15/backend:latest
    env_file: .env
    expose: ["8080"]               # 외부 공개 없음, nginx만 접근
    depends_on:
      postgres: { condition: service_healthy }
    restart: unless-stopped
  frontend:
    image: s15/frontend:latest     # 빌드 결과를 nginx 이미지로 서빙
    expose: ["80"]
    restart: unless-stopped
  ai:
    image: s15/ai:latest
    env_file: .env
    expose: ["8000"]
    restart: unless-stopped
  postgres:
    image: postgres:16             # 버전은 팀이 정한다
    env_file: .env
    volumes: [pgdata:/var/lib/postgresql/data]
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U $${POSTGRES_USER}"]
      interval: 10s
      retries: 5
    restart: unless-stopped
volumes:
  pgdata:
```

- 외부에 여는 포트는 22, 80, 443만 둔다. DB 5432, 백엔드 8080, Prometheus 9090, Grafana 3000은 열지 않는다 (02 문서 참고).
- 컴포즈 파일·nginx 설정을 저장소 어디에 둘지 정한다. 모노레포 최상위 폴더 목록에 `infra/`가 없으므로 추가하거나 `backend/deploy/` 등에 둔다 (결정 필요).

### 5.3 Nginx 리버스 프록시 + HTTPS + WebSocket

```nginx
map $http_upgrade $connection_upgrade { default upgrade; '' close; }

server {
  listen 80;
  server_name example.p.ssafy.io;                  # 지급 도메인 (확인 필요)
  location /.well-known/acme-challenge/ { root /var/www/certbot; }
  location / { return 301 https://$host$request_uri; }
}

server {
  listen 443 ssl;
  server_name example.p.ssafy.io;
  ssl_certificate     /etc/letsencrypt/live/example.p.ssafy.io/fullchain.pem;
  ssl_certificate_key /etc/letsencrypt/live/example.p.ssafy.io/privkey.pem;

  location /api/ { proxy_pass http://backend:8080; proxy_set_header Host $host;
                   proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
                   proxy_set_header X-Forwarded-Proto $scheme; }
  location /ws/  { proxy_pass http://backend:8080;
                   proxy_http_version 1.1;
                   proxy_set_header Upgrade $http_upgrade;
                   proxy_set_header Connection $connection_upgrade;
                   proxy_read_timeout 300s; }
  location /actuator/ { deny all; }                 # 메트릭은 내부망에서만
  location / { proxy_pass http://frontend:80; }
}
```

- `Upgrade`·`Connection`은 hop-by-hop 헤더라 `proxy_set_header`로 명시해야 백엔드까지 간다. nginx 1.29.7 이전은 `proxy_http_version 1.1`도 필요하다.
- 프록시된 서버가 **60초 동안 데이터를 보내지 않으면 연결이 끊긴다**(기본값). 대시보드는 경보가 없을 때 조용할 수 있으므로 `proxy_read_timeout`을 늘리거나 서버가 주기적으로 ping을 보낸다. 7.7 "실시간 갱신 + 스냅샷 폴링 대체"와 함께 재연결 로직을 둔다.
- 인증서: certbot webroot 방식 `certbot certonly --webroot -w /var/www/certbot -d <도메인>`. 갱신은 `certbot renew`를 cron/timer로 돌리고 nginx를 reload한다. Certbot 4.0부터는 수명의 1/3 이하가 남으면 갱신한다.
- 도메인이 없으면 Let's Encrypt 발급이 어렵다. certbot에 IP 주소 인증서 옵션이 생겼지만 검증 방식·조건은 확인하지 못했다 (확인 필요). 앵커(C33 Wi-Fi)가 HTTPS로 직접 올릴 때 인증서 검증·TLS 부하가 펌웨어 쪽 이슈가 될 수 있다 (확인 필요, embedded와 협의).

### 5.4 무중단 배포

| 방식 | 내용 | 우리에게 |
|---|---|---|
| 재시작 배포 | `docker compose up -d`로 바뀐 컨테이너만 재생성 | 수 초에서 수십 초 끊김 (Spring 기동 시간에 좌우, 확인 필요). WebSocket 끊김 → 대시보드 재연결 |
| 블루-그린 | `backend-blue`/`backend-green` 두 벌을 두고 새 쪽 헬스체크 통과 후 nginx upstream을 바꿔 `nginx -s reload` | 메모리 2배(배포 순간), 스크립트·헬스체크 필요 |

- 시연은 정해진 시간에 하므로 **시연 중 배포 금지 규칙**이 블루-그린보다 싸다. 블루-그린은 일정 여유가 있을 때 선택 과제로 둔다.
- 대신 프론트·앱이 WebSocket 끊김을 견디도록(재연결 + 스냅샷 재조회) 만드는 것이 필수다. 이는 배포뿐 아니라 네트워크 불안정에도 필요하다.

### 5.5 비밀값

- `.env`, 인증서, `.pem`, GMS API 키는 git에 올리지 않는다. 루트 `.gitignore`에 `.env`, `*.pem`을 넣고 `.env.example`(키 이름만)을 올린다.
- EC2의 `.env`는 권한 600으로 두고, CI 쪽 사본은 Protected + File type 변수(또는 Jenkins Secret file)로만 둔다.
- 커밋에 비밀값이 섞이면 이력에서 지우기보다 **키를 즉시 재발급**한다.

## 6. 결론

1. **1순위 GitLab CI + EC2 자체 Runner(shell executor)**. 상주 자원이 작고, 외부 포트를 열 필요가 없고, 설정이 저장소 안 YAML이라 MR로 리뷰된다. 모노레포 경로 필터(`rules:changes` + `compare_to`)가 문서화되어 있다.
2. **대안 Jenkins**. lab.ssafy.com에서 프로젝트 Runner 등록이 막혀 있거나 컨설턴트가 Jenkins를 요구하면 쓴다. 이 경우 Jenkins UI는 Nginx `/jenkins` 뒤에 두고 8080을 직접 열지 않는다.
3. 배포 규칙: MR → 빌드 검증만, **dev 병합 → EC2 배포(유일한 시연 환경)**, master는 시연 확정 버전 태그. 시연 당일은 배포 동결.
4. 이미지는 EC2에서 빌드하고 `:SHA` 태그로 롤백한다. 레지스트리는 쓰지 않는다.
5. Nginx 한 곳에서 HTTPS 종료, `/api`·`/ws`·`/` 분기, `/ws`는 Upgrade 헤더와 긴 `proxy_read_timeout`.

계획서 반영 위치:

| 계획서 | 반영 내용 |
|---|---|
| 9장 infra | "AWS EC2, Docker Compose, Nginx" → "+ GitLab CI(EC2 자체 Runner, 대안 Jenkins), Let's Encrypt, Mattermost 배포 알림" |
| 9장 협업 | 브랜치별 배포 규칙(MR 빌드 검증, dev 배포, master 태그) |
| 7.6 API | `/ws/wards/{id}`는 Nginx를 거친다. 서버 ping 주기 또는 timeout 값을 명시 |
| 7.5.4 | 브리지 노트북·앵커가 올리는 주소를 `https://<도메인>/api/ingest/...`로 고정 |
| 10장 리스크 | "SSAFY GitLab Runner 등록 불가" → Jenkins 대안, "시연 중 배포로 끊김" → 배포 동결 |

## 7. 확인 필요

- [ ] 지급 EC2 사양(vCPU, RAM, 디스크), OS 버전, 보안그룹 열린 포트
- [ ] 팀 도메인 지급 여부와 이름 (HTTPS 전제)
- [ ] lab.ssafy.com 프로젝트에서 Runner 생성 메뉴 접근 가능 여부, 공용 Runner 존재 여부
- [ ] lab.ssafy.com GitLab 버전 (runner authentication token 방식 지원 여부)
- [ ] lab.ssafy.com Container Registry 활성화 여부
- [ ] Webhook 생성 권한, lab.ssafy.com → EC2 접근 가능 여부 (Jenkins 선택 시)
- [ ] `rules:changes` + `compare_to` 동작 실측 (새 브랜치, MR, dev 다중 커밋 push)
- [ ] EC2에서 Gradle·Node 빌드 시 메모리 피크와 서비스 영향
- [ ] 백엔드 재시작 배포 시 끊김 시간
- [ ] 앵커(C33)가 HTTPS로 직접 POST 가능한지 (인증서 검증, 메모리)
- [ ] Mattermost 채널 Incoming Webhook 생성 권한

## 8. 참고

- GitLab CI/CD YAML 문법 `rules:changes`, `compare_to`: https://docs.gitlab.com/ci/yaml/
- GitLab job rules (`compare_to`로 빈 브랜치 건너뛰기): https://docs.gitlab.com/ci/jobs/job_rules/
- GitLab CI/CD variables (masked, hidden, protected, file): https://docs.gitlab.com/ci/variables/
- GitLab Runner executors 비교: https://docs.gitlab.com/runner/executors/
- GitLab Runner 등록 (`glrt-` 토큰, registration token deprecated): https://docs.gitlab.com/runner/register/
- GitLab Container Registry 관리 (self-managed 기본 비활성): https://docs.gitlab.com/administration/packages/container_registry/
- Jenkins Docker 설치·사양: https://www.jenkins.io/doc/book/installing/docker/
- Jenkins GitLab Plugin: https://plugins.jenkins.io/gitlab-plugin/
- nginx WebSocket proxying: https://nginx.org/en/docs/http/websocket.html
- Certbot 사용법 (webroot, renew): https://eff-certbot.readthedocs.io/en/stable/using.html
- Mattermost Incoming Webhooks: https://docs.mattermost.com/developers/integrate/webhooks/incoming
- SSAFY 팀 사례 (EC2 Jenkins + GitLab Webhook, 개인 블로그): https://velog.io/@comet_strike/CICD-Apache-Kafka-Redis-기술-공유
