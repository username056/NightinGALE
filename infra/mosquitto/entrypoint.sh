#!/bin/sh
# 운영 Mosquitto 시작 스크립트 (infra/mosquitto/Dockerfile).
#   .env 의 비밀번호로 해시 비밀번호 파일을 만들고, 권한 파일을 브로커 계정만 읽게 둔 뒤 브로커를 띄운다.
#   해시 파일을 커밋하지 않으려고 기동할 때마다 컨테이너 안에 새로 만든다.
set -eu

: "${MQTT_BACKEND_PASSWORD:?MQTT_BACKEND_PASSWORD 가 없다}"
: "${MQTT_POSITIONING_PASSWORD:?MQTT_POSITIONING_PASSWORD 가 없다}"

umask 077
passwd=/mosquitto/config/passwd
rm -f "$passwd"
touch "$passwd"
mosquitto_passwd -b "$passwd" backend "$MQTT_BACKEND_PASSWORD"
mosquitto_passwd -b "$passwd" positioning "$MQTT_POSITIONING_PASSWORD"
cp /nightingale/acl /mosquitto/config/acl
# 브로커는 root 로 시작해 mosquitto 계정으로 내려가므로 그 계정이 읽게 한다
chown mosquitto:mosquitto "$passwd" /mosquitto/config/acl

exec mosquitto -c /nightingale/mosquitto.conf
