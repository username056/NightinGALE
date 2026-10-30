#!/usr/bin/env bash
# dev 배포가 실패하면 MM 알림 채널에 머지한 사람을 @멘션해 알린다 (3단계). CI 의 notify-failure job 이 실행한다.
#   웹훅 주소는 서버의 /srv/nightingale/mm-webhook (권한 600)에만 둔다. GitLab 아이디와 MM 아이디가 같다고 본다.
set -euo pipefail

WEBHOOK_FILE=/srv/nightingale/mm-webhook

if [[ ! -s $WEBHOOK_FILE ]]; then
  echo "웹훅 주소 파일이 없다: $WEBHOOK_FILE (infra/README.md 3단계)" >&2
  exit 1
fi

# GitLab 에서 머지하면 커밋 제목이 "Merge branch ..." 라서, 셋째 줄의 MR 제목을 쓴다
title=$CI_COMMIT_TITLE
if [[ $title == "Merge branch "* ]]; then
  mr_title=$(sed -n 3p <<<"$CI_COMMIT_MESSAGE")
  title=${mr_title:-$title}
fi

text="@$GITLAB_USER_LOGIN dev 배포 실패: $title
파이프라인: $CI_PIPELINE_URL"

jq -n --arg text "$text" '{text: $text}' |
  curl -fsS -H 'Content-Type: application/json' --data-binary @- "$(tr -d '[:space:]' <"$WEBHOOK_FILE")" >/dev/null
echo "알림 보냄: @$GITLAB_USER_LOGIN"
