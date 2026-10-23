# 모니터링 도구 조사 (Prometheus·Grafana)

Jira: S15P31C101-101

EC2 1대에서 도는 관제 서버·DB·컨테이너와, 병동에 깔린 앵커·센서·게이트웨이의 상태를 어떻게 지켜볼지 조사했다. Prometheus·Grafana 구성, 백엔드 후보별 메트릭 노출 방법, 알림(Mattermost), 로그(Loki), 단일 EC2에서의 자원·보안을 정리하고, 우리 도메인에 맞는 장치 상태 메트릭과 알림 규칙을 제안한다. 기준 설계는 dev 브랜치 `docs/계획서/프로젝트_계획서_스마트요양병원시스템_초안.md`(4.1, 7.5.3, 7.5.4, 7.6, 7.7, 9)이다. 조사일은 2026-10 기준이며, 공식 문서로 확인하지 못한 항목은 "(확인 필요)"로 표시한다.

## 1. 조사 배경

### 1.1 우리 시스템에서 "상태"가 뜻하는 두 가지

| 구분 | 대상 | 보는 사람 | 도구 |
|---|---|---|---|
| 인프라 모니터링 | EC2 CPU·메모리·디스크, 컨테이너, DB, API 응답 시간·오류율, WebSocket 연결 수 | 개발팀 | Prometheus + Grafana (이 문서) |
| 장치 상태 (제품 기능) | 앵커·천장 mmWave·태그·LoRa 게이트웨이의 생존, 전압, 마지막 수신 시각 | 간호사·관리자 | 간호스테이션 웹 대시보드(7.7) |

- 둘은 **같은 원천(수신 패킷·하트비트)** 에서 나오지만 목적이 다르다. Grafana는 개발자용이고 간호사에게 보여주지 않는다. 대시보드의 장치 상태는 서버 DB·API·WebSocket으로 구현한다.
- 이 문서는 인프라 모니터링을 주로 다루고, 장치 메트릭은 "개발자가 수신 품질을 보는 용도"로 Prometheus에도 내보내는 방식을 제안한다(5장).

### 1.2 계획서에서 끌어온 요구

| 계획서 | 내용 | 모니터링 관점 |
|---|---|---|
| 7.5.3 | 거리 패킷 5초, 이벤트 패킷 즉시 + 10초 후 재전송, 하트비트 30초(앵커·센서 생존, 전압), 순번 포함 | 하트비트 누락 → 장치 다운, 순번 공백 → 패킷 손실률 |
| 7.5.4 | 게이트웨이 USB 시리얼 → 브리지(노트북) → `POST /api/ingest/lora` | 브리지 자체가 죽으면 모든 앵커가 동시에 끊긴 것처럼 보인다 |
| 7.6 | `/api/ingest/anchor`, `/ws/wards/{id}` | 수신 처리량, WebSocket 연결 수 |
| 7.7 | 대시보드 "연결 상태" 표시, 실시간 + 스냅샷 폴링 | 제품 기능으로 장치·연결 상태 표시 |
| 5.3 | 낙상 경보 | 낙상 판정 → 대시보드 표시까지 지연 |
| 10장 | 태그 배터리 방전 리스크 | 전압 추세 감시 |

## 2. 개념

### 2.1 Prometheus (pull 모델)

- Prometheus가 설정된 대상(target)의 `/metrics` 같은 HTTP 엔드포인트를 주기적으로 **긁어 온다(scrape)**. 대상이 Prometheus로 밀어 넣지 않는다.
- 같은 Docker 네트워크 안에서 서비스 이름(`backend:8080`)으로 긁으므로 메트릭 포트를 밖에 열 필요가 없다.
- 시계열 DB(TSDB)에 저장하고 PromQL로 조회한다. 알림 규칙은 Prometheus가 평가하고, 발송은 Alertmanager가 한다.

### 2.2 Exporter

| Exporter | 보는 것 | 기본 포트 | 비고 |
|---|---|---|---|
| node_exporter | 호스트 CPU·메모리·디스크·네트워크 | 9100 | Grafana 대시보드 1860은 `job_name: node`를 전제 |
| cAdvisor | 컨테이너별 CPU·메모리·네트워크 | 8080 | v0.53.0부터 이미지가 `ghcr.io/google/cadvisor`, 그 전은 `gcr.io/cadvisor/cadvisor`. `/`, `/var/run`, `/sys`, `/var/lib/docker` 등을 읽기 전용 마운트하고 `--privileged` 필요. 8080이 백엔드와 겹치므로 컨테이너 내부 포트만 쓴다 |
| postgres_exporter | 연결 수, 트랜잭션, DB 크기 등 | 9187 | `DATA_SOURCE_USER`/`DATA_SOURCE_PASS` + `--datasource.uri` 또는 레거시 `DATA_SOURCE_NAME` |

### 2.3 백엔드 후보별 앱 메트릭

| 후보 | 방법 | 엔드포인트 | 커스텀 메트릭 |
|---|---|---|---|
| Spring Boot | Actuator + `micrometer-registry-prometheus` 의존성. 엔드포인트는 기본 비공개라 `management.endpoints.web.exposure.include=health,prometheus` 필요 | `/actuator/prometheus` | `MeterRegistry`로 Counter·Gauge·Timer 등록 |
| NestJS | `@willsoto/nestjs-prometheus`의 `PrometheusModule.register()` | 기본 `/metrics` | `makeCounterProvider`/`makeGaugeProvider` + `@InjectMetric()`. README는 클라이언트로 `@prometheus-io/client` 설치를 안내한다. 기존 `prom-client`와의 관계(이름 변경 여부)는 확인 필요 |
| FastAPI | `prometheus-fastapi-instrumentator`의 `Instrumentator().instrument(app).expose(app)` | `/metrics` | 기본으로 `http_requests_total`, `http_request_duration_seconds` 등. 커스텀은 `prometheus_client` 사용 (확인 필요) |

- ai 서비스(Python)가 FastAPI로 API를 내면 같은 방식으로 붙인다.
- Spring Boot는 문서에 `metrics_path: "/actuator/prometheus"` scrape 예시가 있다.
- 공개 경로에서 `/actuator`·`/metrics`를 Nginx로 막는다(01 문서 5.3).

### 2.4 Grafana 대시보드 (grafana.com에서 ID로 가져오기)

| ID | 이름 | 데이터 |
|---|---|---|
| 1860 | Node Exporter Full | node_exporter. `--collector.systemd --collector.processes` 권장 |
| 14282 | Cadvisor exporter | cAdvisor (컨테이너별 CPU·메모리·네트워크) |
| 9628 | PostgreSQL Database | postgres_exporter |
| 4701 | JVM (Micrometer) | Spring Boot Micrometer (Spring 선택 시) |

- Grafana > Dashboards > Import에서 ID를 넣는다. 현재 Grafana 버전과의 호환은 가져와 보고 확인한다 (확인 필요).
- 장치·수신 메트릭(5장)은 기성 대시보드가 없으므로 직접 패널을 만든다. 대시보드 JSON을 저장소에 넣고 provisioning으로 자동 로드하면 재설치가 쉽다.

### 2.5 알림 → Mattermost

| 경로 | 방법 | 메모 |
|---|---|---|
| Alertmanager | `mattermost_configs` 수신기가 있다 (`webhook_url` 또는 `webhook_url_file`, `channel`, `username`, `text`) | Prometheus 규칙 파일을 저장소에서 관리하기 좋다. 이 수신기가 들어간 Alertmanager 버전은 확인 필요. 없으면 `slack_configs`로 Mattermost Incoming Webhook에 보낸다(Mattermost는 Slack 형식 payload를 대부분 받아준다) |
| Grafana Alerting | 공식 contact point 목록에 Mattermost는 없고 Slack·Webhook이 있다 | Slack 타입으로 Mattermost 웹훅 URL을 넣는 방식이 흔하다 (확인 필요) |

- 둘 중 하나만 쓴다. 규칙을 YAML로 저장소에 두려면 Alertmanager, UI에서 빠르게 만들려면 Grafana Alerting.
- Mattermost 웹훅 URL은 비밀값으로 다룬다(`webhook_url_file`로 파일에서 읽기).
- 개발용 알림 채널(빌드·서버·장치)과 팀 대화 채널을 분리한다.

### 2.6 로그 (Loki + Alloy)

- **Promtail은 2026-03-02에 EOL**이 되었고 더 이상 업데이트가 없다. 새로 구성하면 **Grafana Alloy**를 쓴다. Promtail 설정을 Alloy로 바꾸는 변환 도구가 있다.
- Grafana Agent도 2025-11-01에 EOL이 되어 Alloy로 이전하라고 안내된다 (검색 결과로만 확인, 원문 대조 필요).
- Alloy는 `discovery.docker` + `loki.source.docker`로 Docker 소켓(`/var/run/docker.sock`)에서 컨테이너 로그를 읽어 `loki.write`로 Loki에 보낸다.
- **Loki는 기본적으로 로그를 지우지 않는다**(retention 꺼짐). compactor `retention_enabled: true`, `delete_request_store`, `limits_config.retention_period`를 설정해야 한다.
- 대안: 로그 수집을 생략하고 `docker compose logs`로 본다. 컨테이너가 재생성되면 로그가 사라지므로 json-file 드라이버 `max-size`·`max-file`만 걸어 둔다.

## 3. 비교 표

### 3.1 구성 수준

| 수준 | 구성 | 상주 컨테이너 | 얻는 것 | 부담 |
|---|---|---|---|---|
| L0 | 없음 (`docker stats`, `docker compose logs`) | 0 | 없음 | 장애를 사람이 발견 |
| L1 | Prometheus + Grafana + node_exporter + cAdvisor | 4 | 호스트·컨테이너 자원, 앱 메트릭 | 낮음 |
| L2 | L1 + postgres_exporter + 커스텀 장치 메트릭 + Alertmanager(Mattermost) | 6 | 장치 하트비트·손실률 알림, DB 상태 | 중간 |
| L3 | L2 + Loki + Alloy | 8 | 로그 검색·메트릭과 같은 화면 | 디스크·메모리 증가, retention 설정 필수 |

### 3.2 단일 EC2 자원·보존

- Prometheus 디스크 추정식: `필요 디스크 = 보존 시간(초) × 초당 수집 샘플 수 × 샘플당 바이트(평균 1–2바이트)`.
- 보존 기본값은 `15d`. `--storage.tsdb.retention.time`과 `--storage.tsdb.retention.size` 중 먼저 걸리는 쪽이 적용된다. 우리는 `retention.time=15d`, `retention.size=5GB` 정도로 상한을 둔다(수치는 디스크 확인 후 조정).
- 각 컨테이너의 실제 메모리 사용량은 공식 수치를 찾지 못했다. L2 구성 후 `docker stats`로 측정해 이 문서에 적는다 (확인 필요).
- scrape 간격은 15초를 기본으로 한다. 장치 하트비트가 30초라 그보다 촘촘할 필요가 없다.
- 컨테이너마다 `mem_limit`을 걸어 모니터링이 서비스 메모리를 잡아먹지 않게 한다.

### 3.3 보안

| 대상 | 원칙 |
|---|---|
| Prometheus 9090, Alertmanager 9093, exporter들 | 외부 포트 공개 없음. compose `expose`만 사용 |
| Grafana 3000 | 공개하지 않고 SSH 터널(`ssh -L 3000:localhost:3000 ubuntu@<EC2>`)로 접속, 또는 Nginx `/grafana/` + basic auth + Grafana 로그인 |
| Grafana admin | 초기 비밀번호를 `.env`로 바꾸고 익명 접근 끔 |
| 앱 `/actuator`, `/metrics` | Nginx에서 `deny all` |
| cAdvisor·Alloy | 호스트 경로·Docker 소켓을 마운트하므로 외부 노출 금지 |

- Grafana를 서브패스로 두면 `GF_SERVER_ROOT_URL`, `GF_SERVER_SERVE_FROM_SUB_PATH` 설정이 필요하다 (확인 필요).

## 4. 설정 예시

### 4.1 `prometheus.yml`

```yaml
global:
  scrape_interval: 15s
  evaluation_interval: 15s

rule_files: [/etc/prometheus/rules/*.yml]

alerting:
  alertmanagers:
    - static_configs: [{ targets: ["alertmanager:9093"] }]

scrape_configs:
  - job_name: node
    static_configs: [{ targets: ["node-exporter:9100"] }]
  - job_name: cadvisor
    static_configs: [{ targets: ["cadvisor:8080"] }]
  - job_name: postgres
    static_configs: [{ targets: ["postgres-exporter:9187"] }]
  - job_name: backend                     # Spring 선택 시
    metrics_path: /actuator/prometheus    # NestJS·FastAPI면 /metrics
    static_configs: [{ targets: ["backend:8080"] }]
  - job_name: ai
    metrics_path: /metrics
    static_configs: [{ targets: ["ai:8000"] }]
```

### 4.2 `alertmanager.yml` (Mattermost)

```yaml
route:
  receiver: mm-dev
  group_by: [alertname, anchor]
  group_wait: 30s
  repeat_interval: 2h
receivers:
  - name: mm-dev
    mattermost_configs:                      # 지원 버전 확인 필요. 없으면 slack_configs + api_url
      - webhook_url_file: /etc/alertmanager/mm_webhook_url
        channel: s15p31c101-alert            # 채널 이름(표시 이름 아님)
        username: alertmanager
```

## 5. 도메인 메트릭: 서버·장치 상태

### 5.1 제안 커스텀 메트릭 (ingest 서비스에서 노출)

| 메트릭 | 타입 | 라벨 | 만드는 방법 |
|---|---|---|---|
| `anchor_last_heartbeat_timestamp_seconds` | Gauge | `anchor`, `path`(lora/wifi) | 하트비트(30초) 수신 시 서버 수신 시각(epoch)으로 설정 |
| `anchor_voltage_volts` | Gauge | `anchor` | 하트비트의 전압 필드 |
| `sensor_last_seen_timestamp_seconds` | Gauge | `sensor`(mmWave ID) | 하트비트·이벤트의 센서 생존 정보 |
| `tag_last_seen_timestamp_seconds` | Gauge | `tag`(익명 ID) | 거리 패킷에 태그가 포함될 때 |
| `tag_battery_volts` | Gauge | `tag` | 태그가 BLE 광고에 전압을 싣는지 미정 (확인 필요, embedded 협의) |
| `ingest_packets_total` | Counter | `anchor`, `type`(range/event/heartbeat), `path` | 수신 1건마다 +1. `rate()`로 초당 패킷 |
| `ingest_seq_gap_total` | Counter | `anchor` | 순번 공백 수만큼 + (재전송·중복은 제외) |
| `ingest_crc_error_total` | Counter | `anchor` | CRC8 실패 |
| `ingest_duplicate_total` | Counter | `anchor` | 이벤트 재전송(10초 후) 등 중복 제거 수 |
| `bridge_last_seen_timestamp_seconds` | Gauge | `gateway` | 브리지 노트북이 보내는 요청·자체 하트비트 (7.5.4) |
| `ws_connected_clients` | Gauge | `ward` | `/ws/wards/{id}` 연결·해제 시 증감 |
| `alert_pipeline_latency_seconds` | Histogram | `kind`(fall/exit/pattern) | 장치 이벤트 시각(보정 후) → WebSocket 전송 시각. 장치 시계 오차가 섞이므로 서버 수신 → 전송 구간도 따로 잰다 |

- 손실률은 `rate(ingest_seq_gap_total[5m]) / (rate(ingest_packets_total{type="range"}[5m]) + rate(ingest_seq_gap_total[5m]))`로 근사한다. LoRa와 Wi-Fi 비교(7.5.1) 실측에도 그대로 쓸 수 있다.
- 라벨에 환자 ID·이름을 넣지 않는다. 장치 ID(앵커 2, 센서 수 개, 태그 2)만 써서 시계열 수가 작고, 개인정보도 Prometheus로 새지 않는다.
- 시각을 "몇 초 전" Gauge로 내보내면 scrape 사이에 값이 바뀌지 않으므로, **마지막 수신 시각(epoch)** 을 내보내고 PromQL에서 `time() -`로 계산한다. 서버가 죽으면 `up == 0`이 따로 잡는다.

### 5.2 알림 규칙 예시 (`rules/device.yml`)

```yaml
groups:
  - name: device
    rules:
      - alert: AnchorHeartbeatMissing
        expr: time() - anchor_last_heartbeat_timestamp_seconds > 90   # 하트비트 30초 × 3회 누락
        for: 0m
        labels: { severity: warning }
        annotations:
          summary: "앵커 {{ $labels.anchor }} 하트비트 90초 이상 없음 ({{ $labels.path }})"
      - alert: AllAnchorsSilent                       # 브리지·네트워크 장애 의심
        expr: count(time() - anchor_last_heartbeat_timestamp_seconds > 90) == count(anchor_last_heartbeat_timestamp_seconds)
        for: 1m
        labels: { severity: critical }
      - alert: AnchorPacketLossHigh
        expr: |
          rate(ingest_seq_gap_total[10m])
            / (rate(ingest_packets_total{type="range"}[10m]) + rate(ingest_seq_gap_total[10m])) > 0.2
        for: 10m
        labels: { severity: warning }
      - alert: AnchorLowVoltage
        expr: anchor_voltage_volts < 3.3          # 임계값은 전원 구성 확인 후 정함 (확인 필요)
        for: 5m
  - name: infra
    rules:
      - alert: TargetDown
        expr: up == 0
        for: 1m
      - alert: DiskAlmostFull
        expr: (1 - node_filesystem_avail_bytes{mountpoint="/"} / node_filesystem_size_bytes{mountpoint="/"}) > 0.85
        for: 10m
```

- 서버가 막 재시작되면 Gauge가 비어 있어 규칙이 조용하다. 앵커 목록을 DB에서 읽어 시작 시 0(=1970년)으로 초기화하면 "한 번도 안 들어온 앵커"도 잡힌다.
- 90초는 하트비트 3회 누락이다. LoRa 실측 손실률을 보고 조정한다.

### 5.3 제품 대시보드의 장치 상태 (7.7)와의 관계

| 항목 | Grafana (개발자) | 간호스테이션 대시보드 (제품) |
|---|---|---|
| 데이터 원천 | ingest가 내보낸 Prometheus 메트릭 | 같은 ingest가 DB `Anchor`/`Sensor`에 `last_seen`, `voltage` 갱신 |
| 표현 | 손실률·지연 그래프, 추세 | 도면 위 앵커 아이콘 색(정상/지연/끊김), "마지막 수신 n초 전", 배터리 경고 |
| 알림 | Mattermost 개발 채널 | 대시보드 배너 (경보와 구분되는 "장치 점검" 표시) |
| 임계값 | 규칙 파일 | 관리자 설정 화면(7.7 병동 설정)에서 조정 가능하게 |

- 대시보드에 Grafana를 임베드하지 않는다. 간호사 화면에 개발 지표가 섞이고 인증도 복잡해진다.
- 장치 끊김은 "환자 위치가 멈춘 것"으로 오해될 수 있으므로, 대시보드에서 해당 앵커 기반 위치를 "추정/확인 불가"로 표시하는 규칙이 필요하다 (계획서 6.5와 연결, 결정 필요).

## 6. 결론

1. **L2 구성**(Prometheus + Grafana + node_exporter + cAdvisor + postgres_exporter + 커스텀 장치 메트릭 + Alertmanager→Mattermost)을 기본으로 한다. Loki(L3)는 자원 여유를 확인한 뒤 붙인다.
2. 로그 수집기를 붙이면 Promtail(EOL)이 아니라 **Alloy**를 쓰고, Loki retention을 반드시 켠다.
3. 모니터링 포트는 하나도 공개하지 않는다. Grafana는 SSH 터널 또는 Nginx basic auth 뒤.
4. 장치 상태는 **ingest 한 곳에서 DB와 메트릭에 동시에 기록**하고, 제품 기능(대시보드 장치 상태)과 개발 도구(Grafana)를 분리한다.
5. 핵심 알림은 `AnchorHeartbeatMissing`(90초), `AllAnchorsSilent`(브리지 장애), `TargetDown`, 디스크 85%.

계획서 반영 위치:

| 계획서 | 반영 내용 |
|---|---|
| 9장 infra | "+ Prometheus, Grafana, Alertmanager(Mattermost), (선택) Loki + Alloy" |
| 7.6 데이터 모델 | `Tag/Anchor/Sensor`에 `last_seen_at`, `voltage`, `status` 필드 추가. ingest에서 갱신 |
| 7.6 API | `GET /api/wards/{id}/devices`(장치 상태), WebSocket 이벤트 `device.status` |
| 7.7 대시보드 | 병동 메인에 장치 상태 표시, 병동 설정에 하트비트 끊김 임계값 |
| 7.5.1 비교 항목 | LoRa vs Wi-Fi 수신률을 `ingest_packets_total`·`ingest_seq_gap_total`로 측정 |
| 10장 리스크 | "태그 배터리" 대응에 전압 메트릭·경고 추가 |

## 7. 확인 필요

- [ ] L2·L3 구성 시 각 컨테이너 메모리·CPU 실측 (`docker stats`)
- [ ] 사용할 Alertmanager 버전에 `mattermost_configs`가 있는지, 없으면 `slack_configs`로 Mattermost에 보내기 실측
- [ ] Grafana Slack contact point로 Mattermost 웹훅 전송 가능 여부
- [ ] 대시보드 1860·14282·9628·4701 현재 Grafana 버전 호환
- [ ] NestJS 선택 시 `@prometheus-io/client`와 `prom-client` 관계
- [ ] Grafana 서브패스(`/grafana/`) 설정과 Nginx basic auth 조합
- [ ] 태그 전압을 BLE 광고에 싣는지 (embedded)
- [ ] 앵커 전압 저전압 임계값 (전원 구성에 따라)
- [ ] 하트비트 누락 임계값 90초가 LoRa 실측 손실률에서 오탐 없이 맞는지
- [ ] 낙상 이벤트 장치 시각과 서버 시각 차이 (지연 메트릭 신뢰도)

## 8. 참고

- Prometheus storage (retention, 디스크 추정식): https://prometheus.io/docs/prometheus/latest/storage/
- Alertmanager configuration (`mattermost_configs` 등 수신기): https://prometheus.io/docs/alerting/latest/configuration/
- Spring Boot Actuator metrics (Prometheus): https://docs.spring.io/spring-boot/reference/actuator/metrics.html
- @willsoto/nestjs-prometheus: https://github.com/willsoto/nestjs-prometheus
- prometheus-fastapi-instrumentator: https://github.com/trallnag/prometheus-fastapi-instrumentator
- cAdvisor: https://github.com/google/cadvisor
- postgres_exporter: https://github.com/prometheus-community/postgres_exporter
- Grafana dashboard 1860 Node Exporter Full: https://grafana.com/grafana/dashboards/1860-node-exporter-full/
- Grafana dashboard 14282 Cadvisor exporter: https://grafana.com/grafana/dashboards/14282
- Grafana dashboard 9628 PostgreSQL Database: https://grafana.com/grafana/dashboards/9628-postgresql-database/
- Grafana dashboard 4701 JVM (Micrometer): https://grafana.com/grafana/dashboards/4701-jvm-micrometer/
- Grafana contact points: https://grafana.com/docs/grafana/latest/alerting/configure-notifications/manage-contact-points/
- Promtail (EOL 안내): https://grafana.com/docs/loki/latest/send-data/promtail/
- Loki retention: https://grafana.com/docs/loki/latest/operations/storage/retention/
- Alloy `loki.source.docker`: https://grafana.com/docs/alloy/latest/reference/components/loki/loki.source.docker/
- Grafana Agent cAdvisor exporter (Agent EOL 안내): https://grafana.com/docs/agent/latest/flow/reference/components/prometheus.exporter.cadvisor/
- Mattermost Incoming Webhooks (Slack 호환): https://docs.mattermost.com/developers/integrate/webhooks/incoming
