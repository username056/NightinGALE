# 백엔드 이미지. 서버 운영 compose(../infra/compose.yaml)가 이 파일로 빌드한다.
#   직접 빌드: docker build -t nightingale-backend .
# 테스트는 여기서 돌리지 않는다 (MR 에서 ./gradlew build 로 돈다).

FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

# Gradle 배포판·플러그인·의존성을 먼저 받아 레이어로 캐시한다. 소스만 바뀌면 여기부터 다시 받지 않는다.
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
# Windows 에서 CRLF 로 체크아웃된 경우에도 실행되게 줄 끝을 맞춘다
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew && ./gradlew --no-daemon dependencies > /dev/null

COPY src src
RUN ./gradlew --no-daemon bootJar -x test

FROM eclipse-temurin:21-jre
# UID 를 고정한다. 서버 로그 폴더(/srv/nightingale/logs)의 소유자를 compose 가 이 UID 로 맞춘다.
RUN groupadd --system --gid 10001 nightingale && useradd --system --uid 10001 --gid nightingale nightingale
WORKDIR /app
COPY --from=build /workspace/build/libs/*.jar app.jar
USER nightingale
EXPOSE 8080
# 컨테이너 메모리 상한(compose mem_limit)의 75% 까지 힙으로 쓴다
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
