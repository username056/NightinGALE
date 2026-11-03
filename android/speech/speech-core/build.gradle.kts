plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.nightingale.speech"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        minSdk = 31
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    testOptions {
        unitTests.all {
            // PC 평가(ai/stt-eval)와 같은 테스트 벡터를 읽는다
            it.systemProperty("parity.dir", rootProject.file("../../ai/stt-eval/parity").absolutePath)
            it.systemProperty("backend.dir", rootProject.file("../../backend").absolutePath)
        }
    }
}

dependencies {
    api(libs.sherpa.onnx) { artifact { type = "aar" } }
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
