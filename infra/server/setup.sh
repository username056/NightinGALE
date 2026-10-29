#!/usr/bin/env bash
# 서버 기본 세팅 (1단계). Ubuntu 24.04 에서 sudo 로 실행한다. 여러 번 실행해도 결과가 같다.
#   방화벽(ufw) 80·443 추가, swap, Docker·Compose, Docker 로그 크기 제한, Nginx, 앱 폴더
# HTTPS 인증서는 이 스크립트 다음에 issue-cert.sh 로 받는다. 순서와 확인 방법은 infra/README.md.
set -euo pipefail

DOMAIN=server.example.com
APP_DIR=/srv/nightingale
WEBROOT=/var/www/certbot
SWAP_SIZE=4G
INFRA_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_USER="${SUDO_USER:-ubuntu}"

log() { printf '\n==> %s\n' "$*"; }

if [[ $EUID -ne 0 ]]; then
  echo "sudo 로 실행한다: sudo bash $0" >&2
  exit 1
fi

log "방화벽(ufw): 22 유지, 80·443 추가"
# 22 를 먼저 허용하므로 ufw 가 꺼져 있던 서버에서 켜도 SSH 가 끊기지 않는다. SSAFY 공지: ufw 는 항상 켜 둔다.
ufw allow 22
ufw allow 80/tcp
ufw allow 443/tcp
if ! ufw status | grep -q 'Status: active'; then
  ufw --force enable
fi

log "swap ${SWAP_SIZE}"
if [[ ! -f /swapfile ]]; then
  fallocate -l "$SWAP_SIZE" /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
fi
swapon --show=NAME --noheadings | grep -qx /swapfile || swapon /swapfile
grep -q '^/swapfile ' /etc/fstab || echo '/swapfile none swap sw 0 0' >>/etc/fstab
# 메모리가 남아 있으면 swap 을 거의 쓰지 않는다. 부족할 때 프로세스가 강제 종료되지 않게 하는 안전장치다.
echo 'vm.swappiness=10' >/etc/sysctl.d/99-nightingale.conf
sysctl -q -p /etc/sysctl.d/99-nightingale.conf

log "기본 패키지, Nginx, certbot"
export DEBIAN_FRONTEND=noninteractive
apt-get update -q
apt-get install -y -q ca-certificates curl nginx certbot

log "Docker Engine·Compose (Docker 공식 저장소)"
if ! command -v docker >/dev/null; then
  install -m 0755 -d /etc/apt/keyrings
  curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
  chmod a+r /etc/apt/keyrings/docker.asc
  # shellcheck source=/dev/null
  codename="$(. /etc/os-release && echo "$VERSION_CODENAME")"
  echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu $codename stable" \
    >/etc/apt/sources.list.d/docker.list
  apt-get update -q
  apt-get install -y -q docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
fi
usermod -aG docker "$APP_USER"

log "Docker 로그 크기 제한 (컨테이너당 10 MB × 3개)"
# 로그가 쌓여 디스크를 채우지 않게 한다. 이 설정 뒤에 만든 컨테이너부터 적용된다.
daemon_json='{
  "log-driver": "json-file",
  "log-opts": { "max-size": "10m", "max-file": "3" }
}'
if ! cmp -s <(echo "$daemon_json") /etc/docker/daemon.json; then
  echo "$daemon_json" >/etc/docker/daemon.json
  systemctl restart docker
fi

log "앱 폴더 ${APP_DIR}"
install -d -o "$APP_USER" -g "$APP_USER" -m 755 "$APP_DIR" "$APP_DIR/frontend" "$APP_DIR/backups"
install -d -m 755 "$WEBROOT"
if [[ ! -e $APP_DIR/frontend/index.html ]]; then
  # 대시보드를 배포하기 전까지 보이는 임시 페이지
  echo '<!doctype html><meta charset="utf-8"><title>NightinGALE</title><p>NightinGALE 서버 준비 중</p>' \
    >"$APP_DIR/frontend/index.html"
  chown "$APP_USER:$APP_USER" "$APP_DIR/frontend/index.html"
fi

log "Nginx 사이트 설정"
# 인증서가 있으면 HTTPS 설정, 아직 없으면 발급용 HTTP 설정을 깐다 (issue-cert.sh 가 HTTPS 로 바꾼다)
if [[ -f /etc/letsencrypt/live/$DOMAIN/fullchain.pem ]]; then
  site_conf=nightingale.conf
else
  site_conf=nightingale-bootstrap.conf
fi
install -m 644 "$INFRA_DIR/nginx/snippets/nightingale-proxy.conf" /etc/nginx/snippets/nightingale-proxy.conf
install -m 644 "$INFRA_DIR/nginx/$site_conf" /etc/nginx/sites-available/nightingale
ln -sf /etc/nginx/sites-available/nightingale /etc/nginx/sites-enabled/nightingale
rm -f /etc/nginx/sites-enabled/default
nginx -t
systemctl enable --now nginx
systemctl reload nginx

log "확인"
ufw status
swapon --show
docker --version
docker compose version
nginx -v
curl -fsS -o /dev/null -w 'http://localhost/ -> %{http_code}\n' http://localhost/ || true
echo "Nginx 설정: $site_conf"
echo
echo "다음 단계: sudo bash $INFRA_DIR/server/issue-cert.sh"
echo "docker 그룹은 $APP_USER 가 다시 로그인해야 적용된다."
