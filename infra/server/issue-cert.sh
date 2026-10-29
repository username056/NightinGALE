#!/usr/bin/env bash
# HTTPS 인증서 발급 (1단계). setup.sh 다음에 sudo 로 실행한다. 여러 번 실행해도 결과가 같다.
#   Let's Encrypt, webroot 방식. 연습 실행(--dry-run)이 통과해야 실제로 발급한다.
#   발급 뒤 Nginx 를 HTTPS 설정으로 바꾸고, 자동 갱신이 되는지 연습 실행으로 확인한다.
# 이메일 없이 등록한다. Let's Encrypt 는 2025-06 부터 만료 알림 메일을 보내지 않는다.
set -euo pipefail

DOMAIN=server.example.com
WEBROOT=/var/www/certbot
INFRA_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

log() { printf '\n==> %s\n' "$*"; }

if [[ $EUID -ne 0 ]]; then
  echo "sudo 로 실행한다: sudo bash $0" >&2
  exit 1
fi

certbot_args=(certonly --webroot -w "$WEBROOT" -d "$DOMAIN"
  --non-interactive --agree-tos --register-unsafely-without-email)

if [[ -f /etc/letsencrypt/live/$DOMAIN/fullchain.pem ]]; then
  log "인증서가 이미 있어 발급을 건너뛴다 (갱신은 certbot.timer 가 한다)"
else
  # 같은 도메인 실제 발급은 주 5회로 제한된다. 연습 실행은 횟수에 세지 않는다.
  log "연습 실행 (--dry-run)"
  certbot "${certbot_args[@]}" --dry-run
  log "실제 발급"
  certbot "${certbot_args[@]}"
fi

log "갱신 뒤 Nginx 다시 읽기 (deploy hook)"
install -d /etc/letsencrypt/renewal-hooks/deploy
printf '#!/bin/sh\nsystemctl reload nginx\n' >/etc/letsencrypt/renewal-hooks/deploy/reload-nginx.sh
chmod 755 /etc/letsencrypt/renewal-hooks/deploy/reload-nginx.sh

log "Nginx HTTPS 설정 적용"
install -m 644 "$INFRA_DIR/nginx/snippets/nightingale-proxy.conf" /etc/nginx/snippets/nightingale-proxy.conf
install -m 644 "$INFRA_DIR/nginx/nightingale.conf" /etc/nginx/sites-available/nightingale
nginx -t
systemctl reload nginx

log "자동 갱신 확인"
systemctl is-active certbot.timer
certbot renew --dry-run --cert-name "$DOMAIN"
certbot certificates --cert-name "$DOMAIN"
curl -fsS -o /dev/null -w "https://$DOMAIN/ -> %{http_code}\n" "https://$DOMAIN/" || true
