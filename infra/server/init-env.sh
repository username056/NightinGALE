#!/usr/bin/env bash
# 서버 운영 비밀값 파일(/srv/nightingale/.env)을 처음 한 번 만든다 (2단계). ubuntu 계정으로 실행한다 (sudo 불필요).
#   DB·RustFS 비밀번호와 서비스 키는 무작위로 채우고 화면에 출력하지 않는다. GMS 키(OPENAI_API_KEY)는 직접 넣는다.
#   이미 있으면 건드리지 않는다.
set -euo pipefail

ENV_FILE=/srv/nightingale/.env
EXAMPLE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/.env.example"

if [[ -e $ENV_FILE ]]; then
  echo "이미 있다: $ENV_FILE (덮어쓰지 않는다)"
  exit 0
fi

secret() { openssl rand -hex "$1"; }

umask 077
sed -e "s/^POSTGRES_PASSWORD=$/POSTGRES_PASSWORD=$(secret 24)/" \
  -e "s/^RUSTFS_ACCESS_KEY=$/RUSTFS_ACCESS_KEY=$(secret 8)/" \
  -e "s/^RUSTFS_SECRET_KEY=$/RUSTFS_SECRET_KEY=$(secret 24)/" \
  -e "s/^FALL_AI_SERVICE_KEY=$/FALL_AI_SERVICE_KEY=$(secret 32)/" \
  "$EXAMPLE" >"$ENV_FILE"
chmod 600 "$ENV_FILE"

echo "만들었다: $ENV_FILE (권한 600)"
echo "다음: nano $ENV_FILE 로 OPENAI_API_KEY(GMS 키)를 넣는다"
