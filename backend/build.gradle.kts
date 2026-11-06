plugins {
    java
    id("org.springframework.boot") version "4.1.2"
    id("io.spring.dependency-management") version "1.1.7"
    id("com.diffplug.spotless") version "8.10.4"
}

group = "com.ssafy"
version = "0.0.1-SNAPSHOT"
description = "스마트 요양병원 시스템 관제·기록 서버"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

extra["springAiVersion"] = "2.0.1"
extra["springdocVersion"] = "3.2.0"
extra["awsSdkVersion"] = "2.57.3"
extra["hivemqMqttClientVersion"] = "1.3.6"
extra["googleJavaFormatVersion"] = "1.36.1" // 1.37.0 은 Spotless 8.10.4 와 호환되지 않음 (InvocationTargetException)

dependencies {
    // 웹·실시간·검증·보안·운영
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-websocket")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server") // JWT 발급·검증(HS256)
    implementation("org.springframework.boot:spring-boot-starter-actuator")

    // DB: PostgreSQL + JPA + Flyway
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    // API 문서 (Swagger UI: /swagger-ui.html)
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:${property("springdocVersion")}")

    // 객체 저장소 (로컬 MinIO, 운영 S3 호환)
    implementation(platform("software.amazon.awssdk:bom:${property("awsSdkVersion")}"))
    implementation("software.amazon.awssdk:s3") {
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
    }

    // LLM (SSAFY GMS, OpenAI 호환 프록시)
    implementation("org.springframework.ai:spring-ai-starter-model-openai")

    // MQTT 구독 (위치 팀 → 계산된 위치, POS-02). 브로커는 compose 의 mosquitto. 끊기면 스스로 다시 붙는다
    implementation("com.hivemq:hivemq-mqtt-client:${property("hivemqMqttClientVersion")}")

    // 개발 편의
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")
    annotationProcessor("org.springframework.boot:spring-boot-configuration-processor")
    developmentOnly("org.springframework.boot:spring-boot-docker-compose")

    // 테스트
    testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
    testImplementation("org.springframework.boot:spring-boot-starter-flyway-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-starter-validation-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-websocket-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testCompileOnly("org.projectlombok:lombok")
    testAnnotationProcessor("org.projectlombok:lombok")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

dependencyManagement {
    imports {
        mavenBom("org.springframework.ai:spring-ai-bom:${property("springAiVersion")}")
    }
}

// Android·Frontend 와 공유하는 API 요청 예제를 테스트에서도 같은 원본으로 읽는다.
sourceSets {
    test {
        resources {
            srcDir("../docs/api")
            exclude("README.md")
        }
    }
}

// 코드 포맷. ./gradlew spotlessApply 로 맞추고, spotlessCheck 는 build 에 포함된다.
spotless {
    java {
        target("src/**/*.java")
        googleJavaFormat(property("googleJavaFormatVersion") as String)
    }
    format("misc") {
        target("*.gradle.kts", "*.md", ".gitignore", ".env.example", "compose.yaml", "src/**/*.yaml", "src/**/*.sql")
        trimTrailingWhitespace()
        endWithNewline()
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
    // 환경 변수로 켜는 수동 테스트(GMS 호출, RustFS 체크섬)는 바깥 서비스를 확인하므로 빌드 캐시·up-to-date 로 건너뛰지 않는다.
    // Gradle 은 환경 변수를 입력으로 보지 않아서, 코드가 그대로면 켜도 이전 결과를 재사용한다
    if (listOf("GMS_SMOKE", "NIGHTINGALE_RUN_RUSTFS_CHECKSUM_TEST").any { System.getenv(it).equals("true", ignoreCase = true) }) {
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
    }
}
