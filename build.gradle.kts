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
        // Видно, какая сборка стоит: 1.0.70 = versionName при versionCode 70.
        versionName = "1.0.$buildNumber"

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

    // База знаний — SQLite: сжатая в APK она требует распаковки и висит в памяти.
    // Модель GigaAM (305 МБ) и Silero VAD лежат в APK как есть: на распаковку
    // сжатого 300-МБ файла уходят десятки секунд, а копирование целого — секунды.
    androidResources {
        noCompress += listOf("sqlite", "onnx")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")

    // v1: движок речи — Sherpa-ONNX (AAR файлом, не из Maven). Vosk из v0 не переносится.
    // 1.12.13 — последняя ветка, где t-one уже есть в streaming-распознавателе
        // (CHANGELOG 1.12.13: «Add C++ and Python support for T-one streaming Russian ASR»,
        // поля t_one_ctc / toneCtc в OnlineModelConfig). Все модели проверены на 1.12.13.
        implementation(files(
            file("libs/sherpa-onnx-1.12.13.aar").takeIf { it.isFile }
                ?: file("libs/sherpa-onnx-1.13.8.aar")
        ))

    // Четвёртая ступень (профиль Full): llama.cpp через de.kherud:llama 4.2.0.
    // Классы — из libs/llama-android.jar, нативная libjllama.so — из jniLibs/arm64-v8a.
    implementation(files("libs/llama-android.jar"))
}