# Mock EMR 이미지. backend/compose.yaml 의 mock-emr 서비스가 이 파일로 빌드한다.
#   직접 빌드: docker build -t nightingale-mock-emr .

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
# 환자·간호기록은 /data 안 H2 파일에 둔다. compose 가 /data 에 볼륨을 붙여 다시 빌드해도 남는다
RUN groupadd --system mockemr && useradd --system --gid mockemr mockemr \
    && mkdir /data && chown mockemr:mockemr /data
ENV MOCK_EMR_DB_URL="jdbc:h2:file:/data/mock-emr;DB_CLOSE_ON_EXIT=FALSE"
WORKDIR /app
COPY --from=build /workspace/build/libs/*.jar app.jar
USER mockemr
EXPOSE 8091
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
