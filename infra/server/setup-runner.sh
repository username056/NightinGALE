#!/usr/bin/env bash
# CI Runner 설치 (3단계). sudo 로 실행한다. 여러 번 실행해도 결과가 같다.
#   GitLab Runner(shell executor)와 백엔드 검사용 JDK 21 을 설치하고, Runner 를 ubuntu 계정으로 돌린다.
#   대시보드 검사·빌드는 Docker 안에서 하므로 Node 는 설치하지 않는다.
# Runner 등록(토큰 입력)은 이 스크립트 다음에 직접 한다. 순서는 infra/README.md 3단계.
set -euo pipefail

RUNNER_USER="${SUDO_USER:-ubuntu}"
RUNNER_HOME="$(getent passwd "$RUNNER_USER" | cut -d: -f6)"
CONFIG=/etc/gitlab-runner/config.toml

log() { printf '\n==> %s\n' "$*"; }

if [[ $EUID -ne 0 ]]; then
  echo "sudo 로 실행한다: sudo bash $0" >&2
  exit 1
fi

log "JDK 21 (MR 에서 백엔드 ./gradlew build 용)"
export DEBIAN_FRONTEND=noninteractive
apt-get update -q
apt-get install -y -q openjdk-21-jdk-headless

log "GitLab Runner (GitLab 공식 저장소)"
if ! command -v gitlab-runner >/dev/null; then
  curl -fsSL https://packages.gitlab.com/install/repositories/runner/gitlab-runner/script.deb.sh | bash
  apt-get install -y -q gitlab-runner
fi

log "Runner 를 $RUNNER_USER 계정으로 실행"
# 배포 스크립트가 /srv/nightingale 과 서버 .env 를 쓰므로 수동 배포와 같은 계정(docker 그룹)으로 돌린다
install -d -o "$RUNNER_USER" -g "$RUNNER_USER" "$RUNNER_HOME/gitlab-runner"
gitlab-runner uninstall >/dev/null 2>&1 || true
gitlab-runner install --user "$RUNNER_USER" --working-directory "$RUNNER_HOME/gitlab-runner"

log "한 번에 job 1개 (concurrent = 1)"
# 버스트형 CPU 라 빌드가 몰리면 서비스까지 느려진다. 등록 전에 만들어 두면 register 가 그 아래에 Runner 를 붙인다
install -d -m 700 "$(dirname "$CONFIG")"
if [[ ! -f $CONFIG ]]; then
  echo 'concurrent = 1' >"$CONFIG"
elif grep -q '^concurrent' "$CONFIG"; then
  sed -i 's/^concurrent = .*/concurrent = 1/' "$CONFIG"
else
  sed -i '1i concurrent = 1' "$CONFIG"
fi
chmod 600 "$CONFIG"

log ".bash_logout 의 화면 지우기가 job 을 실패시키지 않게"
# shell executor 는 로그인 셸로 job 을 돌린다. Ubuntu 기본 .bash_logout 의 clear_console 은 터미널이 없으면
# 실패하고, 그러면 job 이 "prepare environment" 에서 실패한다 (GitLab Runner 문서의 알려진 문제).
# SSH 로 접속했을 때는 지금처럼 화면을 지운다.
LOGOUT="$RUNNER_HOME/.bash_logout"
if [[ -f $LOGOUT ]] && grep -q 'clear_console -q$' "$LOGOUT"; then
  sed -i 's|clear_console -q$|clear_console -q 2>/dev/null \|\| true|' "$LOGOUT"
fi

systemctl enable gitlab-runner >/dev/null
systemctl restart gitlab-runner

log "확인"
java -version 2>&1 | head -1
gitlab-runner --version | head -1
systemctl is-active gitlab-runner
grep '^concurrent' "$CONFIG"
grep -n 'clear_console' "$LOGOUT" || true
echo
echo "다음: GitLab 에서 프로젝트 Runner 를 만들고 sudo gitlab-runner register 로 등록한다 (infra/README.md 3단계)"
