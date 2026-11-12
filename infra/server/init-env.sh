#!/usr/bin/env bash
# 서버 운영 비밀값 파일(/srv/nightingale/.env)을 만들거나 새로 생긴 항목을 채운다 (2단계). ubuntu 계정으로 실행한다.
#   비밀번호·서비스 키·JWT 키는 무작위로 채우고 화면에 출력하지 않는다. GMS 키(OPENAI_API_KEY)는 직접 넣는다.
#   이미 있는 값은 건드리지 않는다. .env.example 에 항목이 늘었으면 다시 실행해 빠진 항목만 덧붙인다.
set -euo pipefail

ENV_FILE=/srv/nightingale/.env
EXAMPLE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/.env.example"

# 무작위로 채울 항목과 길이(바이트). 16진수로 쓰므로 글자 수는 두 배다
declare -A RANDOM_BYTES=(
  [POSTGRES_PASSWORD]=24
  [RUSTFS_ACCESS_KEY]=8
  [RUSTFS_SECRET_KEY]=24
  [FALL_AI_SERVICE_KEY]=32
  [GATEWAY_SERVICE_KEY]=32
  [REPLAY_SERVICE_KEY]=32
  [MQTT_BACKEND_PASSWORD]=24
  [MQTT_POSITIONING_PASSWORD]=24
  [MOCK_EMR_API_KEY]=32
  [JWT_SECRET]=32
)

# .env.example 한 줄을 받아, 무작위로 채울 빈 항목이면 값을 채워 출력한다
fill() {
  if [[ $1 =~ ^([A-Z0-9_]+)=$ && -n ${RANDOM_BYTES[${BASH_REMATCH[1]}]:-} ]]; then
    echo "${BASH_REMATCH[1]}=$(openssl rand -hex "${RANDOM_BYTES[${BASH_REMATCH[1]}]}")"
  else
    echo "$1"
  fi
}

umask 077

if [[ ! -e $ENV_FILE ]]; then
  while IFS= read -r line; do fill "$line"; done <"$EXAMPLE" >"$ENV_FILE"
  chmod 600 "$ENV_FILE"
  echo "만들었다: $ENV_FILE (권한 600)"
  echo "다음: nano $ENV_FILE 로 OPENAI_API_KEY(GMS 키)를 넣는다"
  exit 0
fi

added=()
while IFS= read -r line; do
  [[ $line =~ ^([A-Z0-9_]+)= ]] || continue
  key=${BASH_REMATCH[1]}
  grep -q "^$key=" "$ENV_FILE" && continue
  fill "$line" >>"$ENV_FILE"
  added+=("$key")
done <"$EXAMPLE"

if ((${#added[@]} == 0)); then
  echo "빠진 항목 없음: $ENV_FILE"
  exit 0
fi
echo "덧붙였다: ${added[*]}"
for key in "${added[@]}"; do
  if grep -q "^$key=$" "$ENV_FILE"; then
    echo "  $key 는 값이 비어 있다. nano $ENV_FILE 로 직접 넣는다"
  fi
done
echo "PC 에 받아 둔 .env 사본도 다시 받아 둔다 (infra/README.md 2단계 3)"
