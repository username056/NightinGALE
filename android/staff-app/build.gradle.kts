// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// speech-core 는 android/speech 프로젝트와 같은 폴더를 쓴다. 빌드 결과가 서로 덮어쓰지 않게 나눈다
project(":speech-core") {
    layout.buildDirectory = rootProject.layout.buildDirectory.dir("speech-core")
}
