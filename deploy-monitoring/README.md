# 배포·모니터링 환경 조사

Jira: [S15P31C101-84] [Infra] 배포·모니터링 환경 조사 (에픽 S15P31C101-78 관제 서버)

SSAFY가 지급하는 AWS EC2 1대에 관제 서버·웹 대시보드·AI·DB를 올리고 지켜보는 방법을 조사했다. 빌드·배포 자동화 도구(GitLab CI vs Jenkins)와 단일 EC2 배포 구성(01), 서버·장치 상태 모니터링(02)으로 나눴다. 기준 설계는 dev 브랜치 `docs/계획서/프로젝트_계획서_스마트요양병원시스템_초안.md`(4.1, 7.5.3, 7.5.4, 7.6, 7.7, 8, 9, 10)이고, 각 문서 끝에 그 설계와 맞춘 결론을 적었다. 조사일 기준 2026-10. SSAFY 환경(EC2 사양, 도메인, lab.ssafy.com Runner·Registry 제공 여부)은 공개 자료로 확인하지 못해 "(확인 필요)"로 남겼다.

| 폴더 | 하위 작업 | 한 줄 결론 |
|---|---|---|
| [01-cicd-gitlab-ci-jenkins](01-cicd-gitlab-ci-jenkins/README.md) | S15P31C101-100 CI/CD 방식 비교 (GitLab CI·Jenkins) | EC2에 GitLab Runner(shell)를 직접 등록해 `rules:changes`로 바뀐 폴더만 빌드하고, dev 병합 시 Docker Compose로 배포한다. Runner 등록이 막히면 Jenkins로 간다. Nginx가 HTTPS와 `/ws` Upgrade를 처리하고, 무중단 배포 대신 시연 중 배포 동결 |
| [02-monitoring-prometheus-grafana](02-monitoring-prometheus-grafana/README.md) | S15P31C101-101 모니터링 도구 조사 (Prometheus·Grafana) | Prometheus + Grafana + node_exporter·cAdvisor·postgres_exporter + Alertmanager→Mattermost. 앵커 하트비트·순번 공백을 커스텀 메트릭으로 내보내 90초 누락 알림. Promtail은 EOL이라 로그는 Alloy. 장치 상태는 제품 대시보드에 따로 보여준다 |

## 계획서에 반영할 것 (요약)

| 대상 | 내용 | 근거 |
|---|---|---|
| 9장 infra | AWS EC2, Docker Compose, Nginx에 GitLab CI(EC2 자체 Runner, 대안 Jenkins), Let's Encrypt, Prometheus·Grafana·Alertmanager(Mattermost)를 추가. Loki + Alloy는 선택 | 01, 02 |
| 9장 협업 | 브랜치별 배포 규칙: MR은 빌드 검증만, dev 병합 시 EC2 배포, master는 시연 확정 태그. 시연 당일 배포 동결 | 01 |
| 7.5.4 | 브리지·앵커가 올리는 주소를 `https://<도메인>/api/ingest/...`로 고정. 앵커가 HTTPS 직접 전송이 가능한지는 확인 필요 | 01 |
| 7.6 API | `/ws/wards/{id}`는 Nginx를 거치므로 60초 무응답 끊김에 대비해 서버 ping 또는 `proxy_read_timeout`. `GET /api/wards/{id}/devices`, WebSocket `device.status` 이벤트 추가 | 01, 02 |
| 7.6 데이터 모델 | `Tag/Anchor/Sensor`에 `last_seen_at`, `voltage`, `status` 추가. ingest가 DB와 메트릭을 같이 갱신 | 02 |
| 7.7 대시보드 | 병동 메인에 장치 상태(정상/지연/끊김, 배터리), 병동 설정에 끊김 임계값. 끊긴 앵커 기반 위치는 "확인 불가"로 표시 | 02 |
| 7.5.1 비교 항목 | LoRa vs Wi-Fi 수신률을 `ingest_packets_total`·`ingest_seq_gap_total`로 측정 | 02 |
| 10장 리스크 | "lab.ssafy.com Runner 등록 불가 → Jenkins", "시연 중 배포로 끊김 → 배포 동결", "태그 배터리 → 전압 메트릭·경고" | 01, 02 |

## 결정 필요

| 항목 | 선택지 | 제안 |
|---|---|---|
| CI 도구 | GitLab CI + 자체 Runner / Jenkins | lab.ssafy.com에서 Runner 생성이 되는지 먼저 보고, 되면 GitLab CI |
| 배포 브랜치 | dev 병합 시 배포 / master 병합 시만 배포 | 서버가 하나라 dev 배포를 기본으로, master는 태그 |
| 배포 설정 위치 | 모노레포에 `infra/` 추가 / `backend/deploy/` | 최상위 `infra/`(compose, nginx, prometheus 설정) |
| 모니터링 범위 | L1 / L2 / L3(Loki) | L2. Loki는 EC2 여유 확인 후 |
| 알림 경로 | Alertmanager / Grafana Alerting | 규칙을 저장소에 두는 Alertmanager |
| 백엔드 스택 | Spring Boot / NestJS / FastAPI | 이 조사로는 결정 근거가 약하다. 메트릭 노출은 셋 다 가능 (02 2.3) |

## 팀 공유용 요약

S15P31C101-102 "조사 결과 정리 및 팀 공유" 용도. 각자 알아야 할 것만 적는다.

### 모두

- 서버는 EC2 1대, 모든 서비스는 Docker Compose 컨테이너로 돈다. 외부에 열리는 포트는 22, 80, 443뿐이다. 나머지는 Nginx를 거친다.
- **비밀값을 git에 올리지 않는다.** `.env`, `*.pem`, GMS API 키, Mattermost 웹훅 URL. 저장소에는 키 이름만 적은 `.env.example`을 둔다. 실수로 올렸으면 이력 삭제보다 키 재발급이 먼저다.
- 배포 흐름: feature → dev MR(빌드 검증) → dev 병합(자동 배포) → master(시연 확정). 시연 당일에는 dev 병합을 멈춘다.
- 빌드·배포·서버·장치 알림은 Mattermost 개발 알림 채널로 온다 (채널 이름 결정 필요).

### backend · ai

- 서비스 폴더에 **Dockerfile**을 둔다(멀티 스테이지로 빌드까지 포함). 설정은 환경변수로 받는다.
- 헬스체크 엔드포인트와 메트릭 엔드포인트를 연다. Spring은 `/actuator/health`·`/actuator/prometheus`, NestJS·FastAPI는 `/metrics`. 외부에서는 Nginx가 막는다.
- ingest 담당은 02 5.1의 장치 메트릭(하트비트 시각, 전압, 패킷 수, 순번 공백, WebSocket 연결 수, 경보 지연)을 넣는다. 라벨에 환자 정보를 넣지 않는다.
- WebSocket은 60초 이상 조용하면 Nginx가 끊는다. 서버 ping을 보낸다.

### frontend

- Dockerfile에서 빌드 결과를 nginx 이미지로 서빙한다. API 주소는 상대 경로(`/api`, `/ws`)로 쓴다.
- 배포·네트워크로 WebSocket이 끊길 수 있으므로 재연결 + 스냅샷(`/api/wards/{id}/snapshot`) 재조회를 꼭 넣는다.
- 장치 상태(앵커·센서 끊김, 배터리)는 대시보드 기능으로 따로 구현한다. Grafana를 붙이지 않는다.

### embedded · android

- 서버 주소는 `https://<도메인>/api/ingest/...`로 고정된다(도메인 확인 필요). 앵커가 HTTPS를 직접 쓸 수 있는지 확인해 알려 준다.
- 하트비트(30초)에 전압을 꼭 싣는다. 태그 전압을 BLE 광고에 실을 수 있는지 알려 준다.

### 대시보드·도구 위치

| 도구 | 접속 | 비고 |
|---|---|---|
| 서비스 | `https://<도메인>/` | 간호스테이션 대시보드 |
| Grafana | SSH 터널 `ssh -L 3000:localhost:3000 ubuntu@<EC2>` 후 `http://localhost:3000` (또는 `/grafana/` + basic auth) | 개발자용. 계정은 별도 공유 |
| 파이프라인 | GitLab 프로젝트 > Build > Pipelines (Jenkins 선택 시 `/jenkins/`) | MR 화면에 빌드 결과 표시 |
| 로그 | `docker compose logs -f <서비스>` (Loki 도입 시 Grafana Explore) | |

## 하위 문서 공통 확인 필요 (SSAFY 환경)

- [ ] 지급 EC2 사양·OS·열린 포트, 팀 도메인
- [ ] lab.ssafy.com 프로젝트 Runner 생성 권한, 공용 Runner, Container Registry 활성화 여부
- [ ] Mattermost 채널 Incoming Webhook 생성 권한
