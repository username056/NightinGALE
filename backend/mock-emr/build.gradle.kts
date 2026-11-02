plugins {
    java
    id("org.springframework.boot") version "4.1.2"
    id("io.spring.dependency-management") version "1.1.7"
    id("com.diffplug.spotless") version "8.10.4"
}

group = "com.ssafy"
version = "0.0.1-SNAPSHOT"
description = "시연용 가짜 EMR. 직원 계정 확인, 입원 환자 명단"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

extra["springdocVersion"] = "3.2.0"
extra["googleJavaFormatVersion"] = "1.36.1" // backend 와 같게. 1.37.0 은 Spotless 8.10.4 와 호환되지 않음

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")

    // 저장소. H2 파일 DB(Docker 는 /data 볼륨)이고, 표는 Flyway(src/main/resources/db/migration)로 만든다
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    runtimeOnly("com.h2database:h2")

    // API 문서 (Swagger UI: /swagger-ui.html)
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:${property("springdocVersion")}")

    annotationProcessor("org.springframework.boot:spring-boot-configuration-processor")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// 코드 포맷. ./gradlew spotlessApply 로 맞추고, spotlessCheck 는 build 에 포함된다.
spotless {
    java {
        target("src/**/*.java")
        googleJavaFormat(property("googleJavaFormatVersion") as String)
    }
    format("misc") {
        target("*.gradle.kts", "*.md", ".gitignore", "Dockerfile", "src/**/*.yaml", "src/**/*.json")
        trimTrailingWhitespace()
        endWithNewline()
    }
}

// 실행 jar(bootJar) 하나만 만든다. Dockerfile 이 build/libs/*.jar 를 그대로 복사한다.
tasks.jar {
    enabled = false
}

tasks.withType<Test> {
    useJUnitPlatform()
}
