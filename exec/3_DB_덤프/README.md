# 3. DB 덤프

| 파일 | 내용 |
|---|---|
| `nightingale_schema_seed.sql` | 백엔드 PostgreSQL 18 의 최신 스키마와 초기 데이터. Flyway 마이그레이션 `V1`~`V18`(2026-11-18 `dev`)을 빈 DB 에 적용한 뒤 `pg_dump` 로 받았다. 테이블 20개 |
| `nightingale_server_20261118-1402.sql` | **운영 서버 DB 최신본** (2026-11-18 14:02, 1.6 MB). 아래 「운영 DB 덤프 받기」로 받았다. 테이블 21개(`flyway_schema_history` 포함)와 시험·시연 기록: 경보 90건, 방문 64건, 녹음 15건(발화 114개), 위치 기록 약 11,000건, 이동 경로 판정 등. 환자·직원은 Mock EMR 가명 ID 로만 들어 있다. 시험 중 팀원 잡담이 녹음된 4건(발화 45개)은 그 녹음의 초안·초안 칸·근거·후보 태그·음성 파일 정보와 함께 덤프 파일에서만 뺐다(서버 DB 에는 남아 있다) |
| `dump-from-server.sh` | 운영 서버 DB 를 읽기만 해서 이 폴더로 받는 스크립트 |

`nightingale_schema_seed.sql` 에 들어 있는 데이터는 마이그레이션에 넣은 것뿐이다: 병동 `ward-3`·`ward-2`, 환자 태그 `patient-tag-01`~`03`, 실험 방 도면 `lab-2026-11-09-v4` 와 구역. 경보·방문·초안 같은 운영 기록은 없다.

## 복원

백엔드를 띄울 때는 덤프가 필요 없다. 빈 DB 로 띄우면 Flyway 가 이 덤프와 같은 스키마와 초기 데이터를 자동으로 만든다. 이 덤프는 스키마를 확인하거나 DB 도구로 살펴볼 때 쓴다.

덤프에는 `flyway_schema_history` 가 없다. 이 덤프로 복원한 DB 에 백엔드를 붙이면 Flyway 가 V1 부터 다시 적용하려다 실패하니, 백엔드용 DB 와 따로 둔다.

```bash
# 로컬, 살펴보기용 임시 DB (localhost:15432, 레포 최상위에서)
docker run -d --name ng-dump-view -p 127.0.0.1:15432:5432 \
  -e POSTGRES_DB=nightingale -e POSTGRES_USER=nightingale -e POSTGRES_PASSWORD=view postgres:18-alpine
docker exec -i ng-dump-view psql -U nightingale -d nightingale -v ON_ERROR_STOP=1 < exec/3_DB_덤프/nightingale_schema_seed.sql
# 다 보면: docker rm -f ng-dump-view
```

운영 서버 덤프(`nightingale_server_*.sql`)는 `flyway_schema_history` 까지 들어 있어 그대로 복원하면 백엔드가 이어서 쓴다. 서버 안 백업·복원은 [1_빌드_배포_매뉴얼.md](../1_빌드_배포_매뉴얼.md) 6.4절.

## 운영 DB 덤프 받기

서버 SSH 키(`server-key.pem`)가 있는 PC 에서, 레포 최상위에서 실행한다. 서버에는 쓰지 않는다. 키 경로는 Windows 경로를 `/` 로 써서 넘긴다.

```bash
bash exec/3_DB_덤프/dump-from-server.sh C:/Users/<사용자>/server-key.pem
```

- PowerShell 에서 `bash` 는 Git Bash 가 아니라 WSL(Ubuntu)이다. `~` 는 WSL 홈(`/home/...`)이 되고 역슬래시(`\`)는 지워지므로, `~/…`·`C:\…` 대신 `C:/…` 로 쓴다.
- WSL 에서는 스크립트가 키를 권한 600 임시 사본으로 바꿔 쓰고 끝나면 지운다(`/mnt/c` 파일은 권한이 777 로 보여 ssh 가 거부한다).
- Git Bash 에서는 `C:\…`, `C:/…`, `~/server-key.pem` 모두 된다.
- 덤프가 실패하면 빈 파일을 남기지 않는다.

가속도 묶음(`accel_batch`, 50 Hz)과 위치 기록(`position_log`)이 커서 파일이 100 MB 를 넘으면 이 두 테이블의 데이터만 빼고 받는다.

```bash
SKIP_BIG=1 bash exec/3_DB_덤프/dump-from-server.sh C:/Users/<사용자>/server-key.pem
```

PowerShell 에서는 `SKIP_BIG=1 …` 문법이 없으므로 `$env:SKIP_BIG=1; $env:WSLENV='SKIP_BIG/u'; bash exec/3_DB_덤프/dump-from-server.sh C:/Users/<사용자>/server-key.pem` 로 넘긴다.

## Mock EMR

Mock EMR 은 PostgreSQL 이 아니라 H2(볼륨 `nightingale_mock-emr-data`)를 쓴다. 덤프 대신 시드 파일이 원본이다: `backend/mock-emr/src/main/resources/seed/`(`staff.json`, `patients.json`, `nursing-records.json`). DB 가 비어 있으면 켤 때 시드가 들어가고, `POST /admin/reset` 으로 처음 상태로 돌린다.
