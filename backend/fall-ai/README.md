# fall-ai

- 낙상 AI 추론 서버. 백엔드 `fall/scoring/HttpFallScorer` 가 부르는 **FD-02 `POST /v1/score`**
- 상태 없음: 창 하나를 받아 점수만 돌려줌. 2창 연속 판정·5초 묶기는 백엔드가 수행([파이프라인 계획서](../../docs/계획서/낙상_백엔드_파이프라인_계획서.md))
- 학습·평가 코드는 [ai/Fall](../../ai/Fall/README.md). 여기는 추론만 하는 독립 프로젝트(mock-emr 처럼 backend 이미지와 따로 빌드)
- **배포: 도커 컨테이너**. 모델 묶음(가중치)은 이미지에 넣지 않고 볼륨으로 연결
- 현재 모델: harnet5 H3 (UK Biobank 자기지도 사전학습 → 공개 데이터 → Our_DataSet P01·P02 파인튜닝), 시드 3개 평균
- 현재 상태: 이 서버 단독 동작 확인까지 완료. **백엔드와 연결해 경보까지 가는 테스트는 아직**(7절)

## 1. 전체 흐름

```
태그 ─BLE─▶ C33 ─FD-01─▶ backend ─FD-02─▶ fall-ai
 50Hz 가속도            │  ① 저장    ② 5초 창    ③ 점수
                        │  ④ 2창 연속·5초 묶기 → 경보
                        └─▶ ⑤ alert 테이블 → WebSocket → 간호사 대시보드
```

- 백엔드 쪽(①②④⑤)은 이미 구현돼 있음(`backend/src/.../fall/`, `safety/`, `realtime/`). 이 서버를 연결하는 일만 남음

| 단계 | 하는 곳 | 내용 |
|---|---|---|
| ① 수신·저장 | `SensorBatchController` → `AccelIngestService` | C33 이 태그별 샘플 묶음을 보냄(`POST /api/internal/sensor-batches`, `X-Service-Key` GATEWAY). 태그당 한 번에 최대 500개(10초). `accel_batch` 에 저장하고 `ackSeq`(받은 마지막 순번) 응답 |
| ② 창 만들기 | `TagStream`, `TagPipeline` | 태그마다 샘플을 이어 붙여 10샘플(0.2초)마다 최근 창 하나를 자름. 창 길이 `nightingale.fall.window` 기본 5초(250샘플) |
| ③ 점수 | `HttpFallScorer` → **이 서버** | 창 하나(250샘플)를 보내고 점수를 받음. 1초 안에 응답이 없거나 실패하면 그 창은 누락 |
| ④ 판정 | `FallAlarmTracker` | 점수 ≥ 임계값인 창이 **2개 연속**이면 경보. 직전 경보 창 끝에서 **5초 안**에 다시 울리면 같은 사건으로 묶어 기존 경보만 갱신. 누락·끊긴 창이 끼면 처음부터 셈 |
| ⑤ 경보·알림 | `FallAlertWriter` → `AlertService` → `RealtimePublisher` | `alert` 에 `FALL_SUSPECT` 저장(환자: 그 시각 태그에 연결된 환자, 병동: 태그 장치의 병동). 저장 직후 `/ws/wards/{wardId}` 로 `SAFETY_EVENT_CREATED` 전송 |

- 이 서버 안(③): 순번 정렬 → 빠진 샘플 보간 → 12Hz 저역 통과 → 30Hz 150샘플 → 시드 3개 확률 평균. 약 14ms
- 판정 예(임계값 0.5)

```
창 점수  0.02  0.03  0.91  0.97   0.99      0.95      0.40  0.10
          ×     ×     1회   2회→경보  같은 사건  같은 사건  리셋
```

- 충격 뒤 경보까지: 2창 연속 조건으로 약 0.2~0.4초 + C33 묶음 전송 간격
- 경보 `payload`: `modelVersion, score(최고), threshold, firstWindowEndAt, lastWindowEndAt, nAlarms, evidence, accelQuality` 등

## 2. 계약

| 항목 | 내용 |
|---|---|
| 요청 | `tagId, bootId, placement, rangeG, samples[{seq, tMs, ax, ay, az}]` (backend `ScoreRequest`) |
| 응답 | `modelVersion, threshold, score, windowEndTMs, evidence, accelQuality{missingRatio, saturatedRatio}` (backend `WindowScore`) |
| 창 길이 | **5초**(50Hz 250샘플) 필요. 짧으면 422 → 백엔드는 그 창을 누락으로 처리 |
| 인증 | 없음. 외부에 열지 않고 백엔드만 접근(compose 내부망) |
| `GET /health` | 모델 버전, 임계값, 입력 규격 |

- 전처리: 순번 정렬·중복 제거 → 50Hz 균일 격자(빠진 샘플 선형 보간) → 12Hz 저역 통과 → 30Hz 150샘플 → ±8g
- `missingRatio`: 순번 기준 빠진 샘플 비율. `saturatedRatio`: 한 축이라도 `rangeG − 0.01g` 이상인 샘플 비율
- `modelVersion`: `harnet5-h3@<manifest 생성 시각>` (예: `harnet5-h3@20261103-1042`)
- 추론 시간: CPU 스레드 1개, 창 하나 약 14ms(전처리 + 시드 3개). HTTP 포함 요청당 약 18ms(로컬 재생 기준)

## 3. 준비

| 항목 | 위치 | 비고 |
|---|---|---|
| 모델 묶음 | `ai/Fall/runs/20261103-1040_harnet_h3/` (`manifest.json`, `harnet5_h3_s*.pt`, 54MB) | 커밋 안 함(CONTRIBUTING 8절). 공유 스토리지로 전달 |
| ssl-wearables | 컨테이너: 이미지에 포함(커밋 `150550e` 고정). 직접 실행: `git clone https://github.com/OxWearables/ssl-wearables` | harnet 모델 정의. 학술용 라이선스라 이 저장소에 복사하지 않음 |

### 3.1 모델 묶음 형태

- zip 이 아니라 **폴더 하나가 모델 하나**. 서버도 폴더 경로(`FALL_AI_BUNDLE`)를 받아 그대로 읽음

```
20261103-1040_harnet_h3/
├── manifest.json        모델 종류, 입력 규격(30Hz·5초·12Hz 저역 통과), 학습 데이터, 참고 임계값, 버전, 파일별 sha256
├── harnet5_h3_s0.pt     가중치(시드 0), 18MB
├── harnet5_h3_s1.pt     가중치(시드 1), 18MB
└── harnet5_h3_s2.pt     가중치(시드 2), 18MB
```

- `.pt`: PyTorch `state_dict`(층별 가중치 숫자만). 모델 구조는 없어 ssl-wearables 의 harnet5 정의로 불러옴
- 서버 시작 시 manifest 의 sha256 으로 `.pt` 확인. 다르면 `파일이 바뀜` 로그와 함께 기동 실패
- 2026-11-03 묶음 해시

| 파일 | sha256 |
|---|---|
| `harnet5_h3_s0.pt` | `32e5c38c625b7fe1ec7e038772c16dddd52250ee3932e4836499e4956d35fdcd` |
| `harnet5_h3_s1.pt` | `8836fd3d583b7300d8912b20ef5c35fab677079adaa0d8e59fda340ed77c0833` |
| `harnet5_h3_s2.pt` | `35b4120f359dbce6ff9a45e7cc655f1566f43b052c3ebf47f5d30fa1ad2607af` |

| 용도 | 형태 |
|---|---|
| 보관(학습 PC) | 폴더 |
| 팀원·공유 스토리지 전달 | 폴더를 zip·tar.gz 하나로 묶음. 파일 이름에 버전(예: `harnet5-h3_20261103-1042.zip`). `.pt` 는 이미 내부가 zip 형식이라 크기는 거의 안 줄어듦(묶는 용도) |
| 서버 | 풀린 폴더를 볼륨으로 연결(7.3) |

## 4. 컨테이너

```bash
cd backend/fall-ai
docker build -t nightingale-fall-ai .                     # 약 1.2GB (대부분 CPU 전용 torch)
docker run -d --name fall-ai -p 127.0.0.1:8000:8000 \
  -e FALL_AI_THRESHOLD=0.5 --memory 1g \
  -v <모델 묶음 폴더>:/models/current:ro \
  nightingale-fall-ai
curl http://127.0.0.1:8000/health
```

| 환경 변수 | 기본값 | 내용 |
|---|---|---|
| `FALL_AI_BUNDLE` | `/models/current` (이미지) | 모델 묶음 폴더. 이 경로에 볼륨 연결 |
| `FALL_AI_HARNET_REPO` | `/opt/ssl-wearables` (이미지) | ssl-wearables 사본(`hubconf.py` 있는 폴더) |
| `FALL_AI_THRESHOLD` | 0.5 | 응답 `threshold`. 서버 compose 기본값은 0.9(11/09). 운영 값은 참가자를 늘려 다시 정함 |
| `FALL_AI_DEVICE` | cpu | 이미지는 CPU 전용 torch |
| `FALL_AI_THREADS` | 1 | torch CPU 스레드 수 |

- 사용자: 비루트(UID 10002). 볼륨의 모델 파일은 읽기 권한만 있으면 됨
- 헬스체크: 이미지에 포함(`/health`, 10초 간격)
- 접근 로그: 기본 끔(태그마다 0.2초에 한 번 요청). 필요하면 `CMD` 에 `--access-log`
- 메모리: 기동 후 약 300MB. 상한 1GB 권장
- 이 PC 의 도커 자격 증명 도우미(`docker-credential-desktop.exe`) 오류로 이미지를 못 받으면 `DOCKER_CONFIG` 를 빈 폴더로 지정해 빌드

## 5. 직접 실행 (개발용)

```bash
cd backend/fall-ai
uv sync
FALL_AI_BUNDLE=../../ai/Fall/runs/20261103-1040_harnet_h3 \
FALL_AI_HARNET_REPO=<ssl-wearables 사본 경로> \
uv run python -m serve --port 8000
```

## 6. 단독 확인 (이 서버만)

- 수집 세션 재생: 백엔드처럼 0.2초마다 최근 5초를 이 서버에 직접 보내고, 백엔드와 같은 규칙(2창 연속·5초 묶기)으로 경보를 라벨과 비교
- 1절의 ③만 확인. 백엔드(①②④⑤)는 거치지 않음

```bash
uv run python -m serve.replay ../../ai/Fall/data/Our_DataSet/raw/P02_S01 --url http://127.0.0.1:8000
```

- 2026-11-03 결과(임계값 0.5, 직접 실행·컨테이너 같음): P01_S02 14/14, P02_S01 9/10, 구간 밖 경보 0
  - **두 세션 모두 H3 학습에 쓴 데이터** → 동작 확인용이지 성능 아님
  - P02_S01_001 은 충격 순간 태그 재부팅으로 충격 뒤 데이터가 없어 감지 불가

## 7. 연결 테스트 계획 (미진행)

- 목표: 가속도를 실시간으로 받는 중에 낙상을 탐지하면 간호사 대시보드에 알림이 뜨는지 확인(1절 ①~⑤ 전체)
- 백엔드에서 바꿀 값

| 환경 변수 | 로컬 | 서버 | 이유 |
|---|---|---|---|
| `FALL_AI_BASE_URL` | `http://127.0.0.1:8000` | `http://fall-ai:8000` | 비어 있으면 백엔드는 저장만 하고 판정 안 함 |

- 판정 창은 백엔드 기본값이 5초(`nightingale.fall.window`)라 따로 넣지 않는다. 창 길이가 다른 모델로 바꾸면 `NIGHTINGALE_FALL_WINDOW` 를 함께 넣는다(짧으면 이 서버가 422 로 거절)

### 7.1 1단계: 로컬, 녹화 데이터 재생

```
재생 스크립트 ─FD-01R─▶ backend :8080 ─FD-02─▶ fall-ai 컨테이너 :8000
  accel.csv                  └─▶ alert 테이블, WebSocket 알림
```

| 순서 | 할 일 | 내용 |
|---|---|---|
| ① | fall-ai 켜기 | 4절 컨테이너(볼륨으로 모델 묶음 연결) |
| ② | 백엔드 켜기 | `cd backend && FALL_AI_BASE_URL=http://127.0.0.1:8000 ./gradlew bootRun` (local 프로파일, postgres·rustfs·mock-emr 자동 기동) |
| ③ | 녹화 데이터 보내기 | `accel.csv` 를 FD-01 형식으로 바꿔 실제 시간 간격으로 `POST /api/internal/dev/sensor-batches`(FD-01R, `X-Service-Key` REPLAY, local 전용) |
| ④ | 결과 보기 | 백엔드 로그 `fall suspect alert created ... score=`, `alert` 테이블 `FALL_SUSPECT` 행, 대시보드 또는 `ws://localhost:8080/ws/wards/{wardId}` 알림 |

- **③ 재생 스크립트는 아직 없음**. 6절 `serve.replay` 는 이 서버를 직접 부르는 도구라 백엔드를 거치지 않음
- 재생 규칙
  - 본문은 FD-01 과 같음. `tagId` 는 등록된 태그(`patient-tag-01~03`, V4 마이그레이션에 병동과 함께 등록)
  - `bootId` 는 재생할 때마다 새로 만듦. 같은 `bootId`·순번이면 이미 받은 샘플로 보고 건너뜀
  - 같은 태그는 앞 요청의 응답을 받은 뒤 다음 묶음 전송(태그별 직렬). 묶음은 0.2~1초 분량
- 기대 결과: P01_S02 14/14, P02_S01 9/10, 구간 밖 경보 0 (6절과 같아야 함. 다르면 백엔드 창 자르기·판정 규칙 차이)

### 7.2 2단계: 서버, 실제 태그

```
태그 ─BLE─▶ C33 ─HTTPS FD-01─▶ Nginx ─▶ backend ─내부망─▶ fall-ai
                                          └─▶ 대시보드 (https://server.example.com)
```

| 순서 | 할 일 | 비고 |
|---|---|---|
| ① | 모델 묶음을 서버 `/srv/nightingale/models/harnet_h3/` 에 복사 | scp, 서버 키 필요(7.3). **CI 작업 폴더(`/home/ubuntu/gitlab-runner/builds/...`) 안은 안 됨**: 다음 CI 작업이 `git clean -ffdx` 로 커밋 안 된 파일(`ai/Fall/runs/` 포함)을 지운다 |
| ② | `infra/compose.yaml` 에 `fall-ai` 추가, backend 에 `FALL_AI_BASE_URL` 추가 | 반영됨(아래). 서버 설정이라 **서버 담당과 합의 후 반영**(infra README 규칙) |
| ③ | dev 머지 → CI 배포 | `deploy-backend.sh` 가 fall-ai 까지 빌드해 올림. 첫 빌드는 이미지(약 1.2GB)를 받느라 오래 걸림. fall-ai 빌드 실패·모델 폴더 없음·헬스체크 실패는 경고만 남기고 백엔드 배포는 계속한다([infra README](../../infra/README.md)) |
| ④ | 태그 착용, C33 켜기 → 일상 동작 → 낙상 동작 | 일상 동작 중 오경보 없는지, 낙상 때 대시보드 알림이 뜨는지 |

`infra/compose.yaml` 에 들어간 내용:

```yaml
  backend:
    environment:
      FALL_AI_BASE_URL: http://fall-ai:8000   # 판정 창은 백엔드 기본값 5초

  fall-ai:
    build: ../backend/fall-ai
    image: nightingale-fall-ai
    restart: unless-stopped
    environment:
      TZ: Asia/Seoul
      FALL_AI_THRESHOLD: ${FALL_AI_THRESHOLD:-0.9}
      FALL_AI_THREADS: ${FALL_AI_THREADS:-1}
    volumes:
      - ${FALL_AI_MODEL_DIR:-/srv/nightingale/models/harnet_h3}:/models/current:ro
    mem_limit: 1g
    # ports 없음: 내부망에서 backend 만 접근
```

- 값을 바꾸려면 서버 `/srv/nightingale/.env` 에 `FALL_AI_THRESHOLD`·`FALL_AI_THREADS`·`FALL_AI_MODEL_DIR` 를 넣는다(`infra/.env.example`)
- backend 는 fall-ai 를 기다리지 않는다(`depends_on` 없음). fall-ai 가 죽어도 가속도는 저장되고, 그동안의 창은 판정 누락으로 처리된다

- `deploy-backend.sh` 의 헬스체크·되돌리기는 backend 만 대상. fall-ai 를 넣을지 정해야 함
- 서버는 재생 API(dev) 꺼짐(`NIGHTINGALE_DEV_ENABLED=false`). 서버에서 녹화 데이터를 재생하려면 따로 정해야 함
- CI: `backend/**` 규칙이라 이 폴더 변경에도 backend 검사·배포가 돎
- 2단계에서 처음 확인하는 것
  - 실제 전송 지연(C33 묶음 간격 + 네트워크)
  - 학습에 없던 사람·상황에서의 오경보·놓침(임계값 0.5 는 임시값)
  - 충격 순간 태그 재부팅이 실시간에서도 나오는지

### 7.3 서버에 모델 올리기

- 방식: 서버 폴더에 scp 로 복사 → compose 에서 그 폴더를 `/models/current` 에 읽기 전용 연결. zip 불필요
- `/srv/nightingale/` 은 ubuntu 계정 소유(`infra/server/setup.sh`) → sudo 불필요

**① 복사 (학습 PC, 레포 루트)**

```bash
KEY=<키 경로>/server-key.pem
SERVER=ubuntu@server.example.com

ssh -i $KEY $SERVER 'mkdir -p /srv/nightingale/models/harnet_h3'
scp -i $KEY ai/Fall/runs/20261103-1040_harnet_h3/* $SERVER:/srv/nightingale/models/harnet_h3/
```

**② 확인 (서버)**

```bash
ssh -i $KEY $SERVER 'ls -l /srv/nightingale/models/harnet_h3 && sha256sum /srv/nightingale/models/harnet_h3/*.pt'
```

- 해시가 3.1 표와 같아야 함
- 권한: 다른 사용자 읽기 가능(`-rw-rw-r--` 등). 컨테이너가 UID 10002 로 읽기 때문

**③ compose 연결**: 7.2 예시의 `volumes` 가 ① 폴더를 가리킴. dev 머지 → CI 배포

**④ 기동 확인 (서버)**

```bash
docker ps --filter name=fall-ai            # STATUS (healthy)
docker logs nightingale-fall-ai-1 | head   # 모델 불러온 로그. 파일이 깨졌으면 '파일이 바뀜'
docker exec nightingale-fall-ai-1 python -c "import urllib.request; print(urllib.request.urlopen('http://127.0.0.1:8000/health').read().decode())"
```

- `/health` 의 `modelVersion` 이 `harnet5-h3@20261103-1042` 면 완료
- fall-ai 는 포트를 열지 않아 서버 호스트에서 바로 `curl` 불가 → 컨테이너 안에서 확인

**모델 교체**

```bash
# 서버: 이전 모델을 남겨 둠(되돌리기용)
cp -a /srv/nightingale/models/harnet_h3 /srv/nightingale/models/harnet_h3.prev
# 학습 PC: 새 묶음 덮어쓰기 (같은 폴더의 이전 .pt 가 남지 않게 먼저 비움)
ssh -i $KEY $SERVER 'rm -f /srv/nightingale/models/harnet_h3/*'
scp -i $KEY ai/Fall/runs/<새 묶음>/* $SERVER:/srv/nightingale/models/harnet_h3/
# 서버: 재시작(이미지 재빌드 불필요)
docker restart nightingale-fall-ai-1
```

- 되돌리기: `harnet_h3.prev` 내용을 `harnet_h3` 로 다시 복사하고 재시작

## 8. 한계

- 학습은 세션 전체에 저역 통과, 서버는 5초 창 하나에 적용 → 창 가장자리 값 차이. 학습 데이터를 창 단위로 다시 만들면 해소
- 임계값: 참가자마다 크게 다름(블록 CV recall 95% 기준 P01 0.34, P02 0.9994). 0.5 는 임시값
- 재부팅·긴 공백 뒤 첫 판정까지 5초(백엔드가 창을 다시 채우는 시간)
- 충격 순간 태그 재부팅(P02 에서 10번 중 2번) → 충격 뒤 데이터가 없으면 감지 불가
- 학습 근거: 참가자 2명, 낙상 22건, 일상 약 7분. 모델 선택 근거는 [ai/Fall/model/README.md](../../ai/Fall/model/README.md)·Our_DataSet 추가 수집 후 다시 확인
