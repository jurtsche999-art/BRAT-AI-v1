plugins {
    id("com.android.application")
}

android {
    namespace = "com.bratai.assistant"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.bratai.assistant.v1"
        minSdk = 26
        targetSdk = 36

        val buildNumber =
            System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

        versionCode = buildNumber
        versionName = "1.0.0"

        // AAR sherpa-onnx везёт 4 архитектуры; телефон arm64 — остальное лишние 91 МиБ.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file("brat-v1-release.jks")
            storePassword = System.getenv("BRAT_V1_KEYSTORE_PASSWORD")
            keyAlias = "brat-v1"
            keyPassword = System.getenv("BRAT_V1_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")

    // v1: движок речи — Sherpa-ONNX (AAR файлом, не из Maven). Vosk из v0 не переносится.
    implementation(files("libs/sherpa-onnx-1.13.8.aar"))
}