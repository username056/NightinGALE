# 운영 Mosquitto 이미지 (infra/compose.yaml 의 mosquitto). 설정·권한 파일을 이미지에 넣는다.
#   CI 작업 폴더를 컨테이너에 연결하면 MR 검사가 그 폴더를 다른 브랜치로 바꾼 사이 재시작할 때 엉뚱한 설정을 읽는다.
#   이미지에 넣으면 설정을 바꿀 때 이미지가 바뀌어 배포 때 컨테이너도 새로 만들어진다.
FROM eclipse-mosquitto:2.0.22

COPY mosquitto.conf acl entrypoint.sh /nightingale/

ENTRYPOINT ["/bin/sh", "/nightingale/entrypoint.sh"]
