#!/usr/bin/env bash
# 백엔드 배포 (2단계). ubuntu 계정으로 실행한다 (docker 그룹, sudo 불필요). 3단계 CI 도 이 스크립트를 쓴다.
#   운영 compose(infra/compose.yaml)로 이미지를 빌드해 올리고, 백엔드 헬스체크가 통과할 때까지 기다린다.
#   실패하면 컨테이너 상태와 백엔드 로그 끝부분을 출력하고, 백엔드를 배포 전 이미지로 되돌린 뒤 1 로 끝난다.
#   낙상 AI(fall-ai)는 백엔드 배포를 막지 않는다. 빌드 실패·모델 없음·헬스체크 실패는 경고만 남기고, 백엔드가 정상이면
#   3 으로 끝난다(CI 에서는 경고로 표시). 그동안 백엔드는 가속도를 저장만 하고 판정 창은 누락으로 처리한다
set -euo pipefail

ENV_FILE=/srv/nightingale/.env
INFRA_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HEALTH_URL=http://127.0.0.1:8080/actuator/health
TIMEOUT=180
IMAGE=nightingale-backend
FALL_AI=fall-ai
FALL_AI_IMAGE=nightingale-fall-ai
FALL_AI_TIMEOUT=90
EXIT_WARNED=3

warnings=()

log() { printf '\n==> %s\n' "$*"; }
warn() {
  printf '\n!! 경고: %s\n' "$*"
  warnings+=("$*")
}
compose() { docker compose --env-file "$ENV_FILE" -f "$INFRA_DIR/compose.yaml" "$@"; }
wait_healthy() {
  for ((waited = 0; waited < TIMEOUT; waited += 5)); do
    if curl -fs -o /dev/null "$HEALTH_URL"; then
      return 0
    fi
    sleep 5
  done
  return 1
}
# fall-ai 는 포트를 열지 않아 도커 헬스체크(이미지의 /health) 결과를 본다
wait_fall_ai_healthy() {
  local id status
  for ((waited = 0; waited < FALL_AI_TIMEOUT; waited += 5)); do
    id="$(compose ps -q "$FALL_AI" 2>/dev/null || true)"
    status="$(docker inspect --format '{{.State.Health.Status}}' "$id" 2>/dev/null || true)"
    if [[ $status == healthy ]]; then
      return 0
    fi
    sleep 5
  done
  return 1
}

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
mapfile -t services < <(compose config --services)
others=()
for service in "${services[@]}"; do
  [[ $service == "$FALL_AI" ]] || others+=("$service")
done

# fall-ai 가 읽을 모델 폴더. compose 와 같은 순서(셸 환경 변수 → .env → compose.yaml 기본값)로 정한다.
#   폴더가 없는 채로 올리면 도커가 root 소유 빈 폴더를 만든다. fall-ai 는 계속 재시작하고, 그 뒤 ubuntu 계정 scp 복사도 막힌다
model_dir="${FALL_AI_MODEL_DIR:-$(sed -n 's/^FALL_AI_MODEL_DIR=//p' "$ENV_FILE" | tail -n 1)}"
model_dir="${model_dir:-/srv/nightingale/models/harnet_h3}"
start_fall_ai=true
if [[ ! -f $model_dir/manifest.json ]]; then
  warn "모델이 없다($model_dir/manifest.json). fall-ai 를 올리지 않는다. 복사 방법은 backend/fall-ai/README.md 7.3"
  start_fall_ai=false
fi

# 지금 돌고 있는 백엔드 이미지를 남겨 둔다. 새 버전이 헬스체크에 실패하면 이 이미지로 되돌린다
running="$(compose ps -q backend 2>/dev/null || true)"
if [[ -n $running ]]; then
  docker tag "$(docker inspect --format '{{.Image}}' "$running")" "$IMAGE:previous"
fi

log "이미지 빌드"
# fall-ai 밖의 서비스는 빌드가 실패하면 멈춘다. build 가 없는 서비스(postgres 등)는 compose 가 건너뛴다
compose build "${others[@]}"
# fall-ai 는 빌드 중 GitHub(ssl-wearables)·PyTorch 에서 받는다. 실패해도 백엔드 배포는 계속하고, 이전 이미지가 있으면 그것으로 돈다
if ! compose build "$FALL_AI"; then
  warn "fall-ai 이미지 빌드 실패. 위 빌드 로그를 본다"
fi
if [[ $start_fall_ai == true ]] && ! docker image inspect "$FALL_AI_IMAGE" >/dev/null 2>&1; then
  warn "fall-ai 이미지가 없어 올리지 않는다"
  start_fall_ai=false
fi

log "서비스 올리기"
if [[ $start_fall_ai == true ]]; then
  compose up -d --no-build
else
  compose up -d --no-build "${others[@]}"
fi

log "백엔드 헬스체크 (최대 ${TIMEOUT}초)"
if wait_healthy; then
  if [[ $start_fall_ai == true ]]; then
    log "fall-ai 헬스체크 (최대 ${FALL_AI_TIMEOUT}초)"
    if ! wait_fall_ai_healthy; then
      warn "fall-ai 가 healthy 가 아니다. 아래 로그를 본다"
      compose logs --no-color --tail 50 "$FALL_AI"
    fi
  fi
  compose ps
  # 다시 빌드하면서 이름이 떨어진 이전 이미지를 지운다 (디스크 정리)
  docker image prune -f >/dev/null
  if ((${#warnings[@]} > 0)); then
    log "배포 완료, 경고 ${#warnings[@]}건. 백엔드는 정상이고, 낙상 판정은 fall-ai 가 돌 때까지 멈춘다"
    printf '  - %s\n' "${warnings[@]}"
    exit "$EXIT_WARNED"
  fi
  log "배포 완료"
  exit 0
fi

log "헬스체크 실패. 컨테이너 상태와 백엔드 로그 끝부분"
compose ps
compose logs --no-color --tail 200 backend

if docker image inspect "$IMAGE:previous" >/dev/null 2>&1; then
  log "백엔드를 배포 전 이미지로 되돌린다"
  docker tag "$IMAGE:previous" "$IMAGE:latest"
  compose up -d --no-build backend
  if wait_healthy; then
    log "되돌렸다. 새 버전은 서버에 반영되지 않았다"
  else
    log "배포 전 이미지도 헬스체크에 실패했다. 서버에서 직접 확인한다"
  fi
fi
exit 1
