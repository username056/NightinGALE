#!/usr/bin/env bash
# 대시보드 배포 (2-2단계). ubuntu 계정으로 실행한다 (docker 그룹, sudo 불필요). 3단계 CI 도 이 스크립트를 쓴다.
#   frontend/ 를 Docker 안에서 빌드해(서버에 Node 불필요) 결과만 /srv/nightingale/frontend 로 바꿔 넣는다.
#   바로 전 버전은 /srv/nightingale/frontend.prev 에 남는다. 되돌리는 방법은 README.md 2-2단계.
set -euo pipefail

# 실서버 모드. 대시보드가 같은 도메인의 /api/·/ws/(Nginx → 백엔드)를 쓴다(S15P31C101-708).
# 목 모드(브라우저 안 가짜 데이터)로 한 번만 올릴 때: VITE_USE_MOCK=true bash deploy-frontend.sh
USE_MOCK="${VITE_USE_MOCK:-false}"

DOMAIN=server.example.com
WEB_DIR=/srv/nightingale/frontend
FRONTEND_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../frontend" && pwd)"

log() { printf '\n==> %s\n' "$*"; }

log "빌드 (VITE_USE_MOCK=$USE_MOCK)"
rm -rf "$WEB_DIR.next"
docker build --build-arg VITE_USE_MOCK="$USE_MOCK" --target dist \
  --output "type=local,dest=$WEB_DIR.next" "$FRONTEND_DIR"
if [[ ! -f $WEB_DIR.next/index.html ]]; then
  echo "빌드 결과에 index.html 이 없다" >&2
  exit 1
fi
chmod -R a+rX "$WEB_DIR.next"

log "교체 (이전 버전은 $WEB_DIR.prev)"
rm -rf "$WEB_DIR.prev"
if [[ -d $WEB_DIR ]]; then
  mv "$WEB_DIR" "$WEB_DIR.prev"
fi
mv "$WEB_DIR.next" "$WEB_DIR"

log "확인"
# 서버 안에서 Nginx 에 바로 붙어, 나가는 index.html 이 방금 넣은 파일과 같은지 본다
if curl -fsS --resolve "$DOMAIN:443:127.0.0.1" "https://$DOMAIN/" | cmp -s - "$WEB_DIR/index.html"; then
  log "배포 완료"
else
  echo "Nginx 가 새 index.html 을 내보내지 않는다. sudo nginx -t, 폴더 권한을 확인한다" >&2
  exit 1
fi
