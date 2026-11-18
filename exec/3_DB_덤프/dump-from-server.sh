#!/usr/bin/env bash
# 운영 서버 PostgreSQL 을 읽기만 해서 이 폴더에 덤프 파일로 받는다. 서버에는 아무것도 쓰지 않는다.
# 레포 최상위에서 실행한다. Git Bash, WSL, PowerShell(→ WSL bash) 어디서든 된다.
#   bash exec/3_DB_덤프/dump-from-server.sh C:/Users/<사용자>/server-key.pem
# PowerShell 에서 부르면 bash 가 WSL 이라 역슬래시(\)가 지워지므로 경로는 / 로 쓴다.
# 가속도 묶음(accel_batch)·위치 기록(position_log)이 크면 데이터를 빼고 받는다: SKIP_BIG=1 bash ...
set -euo pipefail

KEY="${1:?사용법: bash exec/3_DB_덤프/dump-from-server.sh C:/Users/<사용자>/server-key.pem}"
HOST="${HOST:-ubuntu@server.example.com}"
OUT_DIR="$(cd "$(dirname "$0")" && pwd)"
OUT="$OUT_DIR/nightingale_server_$(date +%Y%m%d-%H%M).sql"

is_wsl() { grep -qi microsoft /proc/version 2>/dev/null; }

# Windows 경로(C:/… 또는 C:\…)를 지금 셸이 읽는 경로로 바꾼다
if [[ $KEY =~ ^[A-Za-z]:[/\\] ]]; then
  KEY="${KEY//\\//}"
  if is_wsl; then
    KEY="$(wslpath -u "$KEY")"
  elif command -v cygpath >/dev/null; then
    KEY="$(cygpath -u "$KEY")"
  fi
fi

if [[ ! -f $KEY ]]; then
  echo "키 파일을 찾을 수 없다: $KEY" >&2
  if [[ $KEY =~ ^[A-Za-z]:[^/\\] ]]; then
    echo "역슬래시가 지워졌다. 경로를 C:/Users/<사용자>/server-key.pem 처럼 / 로 쓴다" >&2
  fi
  echo "PowerShell 의 bash 는 WSL 이라 ~ 가 WSL 홈(/home/...)이다. Windows 경로를 그대로 넘긴다" >&2
  exit 1
fi

# WSL 에서 /mnt/c 의 파일은 권한이 777 로 보여 ssh 가 키를 거부한다. 임시 사본을 600 으로 만들어 쓴다
if is_wsl && [[ $KEY == /mnt/* ]]; then
  TMP_KEY="$(mktemp)"
  trap 'rm -f "$TMP_KEY"' EXIT
  cp "$KEY" "$TMP_KEY"
  chmod 600 "$TMP_KEY"
  KEY="$TMP_KEY"
fi

EXCLUDE=""
if [ "${SKIP_BIG:-0}" = "1" ]; then
  EXCLUDE="--exclude-table-data=accel_batch --exclude-table-data=position_log"
fi

# 서버 .env 의 POSTGRES_USER·POSTGRES_DB 를 컨테이너 안 환경 변수로 쓴다. 비밀번호는 화면에 나오지 않는다
# 실패하면 반쯤 쓴 파일을 남기지 않는다
if ! ssh -i "$KEY" -o StrictHostKeyChecking=accept-new "$HOST" \
  "cd /srv/nightingale/src/infra && docker compose --env-file /srv/nightingale/.env exec -T postgres \
     sh -c 'pg_dump -U \"\$POSTGRES_USER\" -d \"\$POSTGRES_DB\" --no-owner --no-privileges $EXCLUDE'" \
  > "$OUT"; then
  rm -f "$OUT"
  echo "덤프 실패 (위 ssh 오류를 본다)" >&2
  exit 1
fi

echo "저장: $OUT ($(wc -c < "$OUT") bytes)"
