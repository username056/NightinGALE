#!/usr/bin/env bash
# 백엔드 배포 (2단계). ubuntu 계정으로 실행한다 (docker 그룹, sudo 불필요). 3단계 CI 도 이 스크립트를 쓴다.
#   운영 compose(infra/compose.yaml)로 이미지를 빌드해 올리고, 백엔드 헬스체크가 통과할 때까지 기다린다.
#   실패하면 컨테이너 상태와 백엔드 로그 끝부분을 출력하고 1 로 끝난다.
set -euo pipefail

ENV_FILE=/srv/nightingale/.env
INFRA_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HEALTH_URL=http://127.0.0.1:8080/actuator/health
TIMEOUT=180

log() { printf '\n==> %s\n' "$*"; }
compose() { docker compose --env-file "$ENV_FILE" -f "$INFRA_DIR/compose.yaml" "$@"; }

if [[ ! -f $ENV_FILE ]]; then
  echo "$ENV_FILE 이 없다. 먼저 bash $INFRA_DIR/server/init-env.sh" >&2
  exit 1
fi
if [[ $(stat -c %a "$ENV_FILE") != 600 ]]; then
  echo "$ENV_FILE 권한이 600 이 아니다. chmod 600 $ENV_FILE" >&2
  exit 1
fi

log "설정 확인"
# 필수 값이 빠졌으면 여기서 멈춘다. 값 자체는 출력하지 않는다
compose config --quiet

log "이미지 빌드"
compose build

log "서비스 올리기"
compose up -d

log "백엔드 헬스체크 (최대 ${TIMEOUT}초)"
for ((waited = 0; waited < TIMEOUT; waited += 5)); do
  if curl -fs -o /dev/null "$HEALTH_URL"; then
    compose ps
    # 다시 빌드하면서 이름이 떨어진 이전 이미지를 지운다 (디스크 정리)
    docker image prune -f >/dev/null
    log "배포 완료 (${waited}초)"
    exit 0
  fi
  sleep 5
done

log "헬스체크 실패. 컨테이너 상태와 백엔드 로그 끝부분"
compose ps
compose logs --no-color --tail 200 backend
exit 1
