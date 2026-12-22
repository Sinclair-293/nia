import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 배포용 서명 키의 위치와 비밀번호. 커밋하지 않는다. 만드는 방법은 README에 있다.
val releaseKey = rootProject.file("keystore.properties").takeIf { it.exists() }
    ?.let { file -> Properties().apply { file.inputStream().use(::load) } }

android {
    namespace = "com.nodus.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.nodus.app"
        minSdk = 34 // Galaxy S24+의 출시 버전(Android 14)부터 지원한다.
        targetSdk = 36
        versionCode = 36
        versionName = "1.18.3"

        // 두 기기 모두 64비트 ARM이다. ML Kit의 다른 CPU용 라이브러리(약 30MB)를 뺀다.
        ndk { abiFilters += "arm64-v8a" }
    }

    // 업데이트 설치에는 항상 같은 서명 키가 필요하다. nia.keystore가 있으면 PC의 기본 디버그 키 대신 쓴다.
    signingConfigs {
        getByName("debug") {
            rootProject.file("nia.keystore").takeIf { it.exists() }?.let { storeFile = it }
        }
        if (releaseKey != null) create("release") {
            storeFile = rootProject.file(releaseKey.getProperty("storeFile"))
            storePassword = releaseKey.getProperty("storePassword")
            keyAlias = releaseKey.getProperty("keyAlias")
            keyPassword = releaseKey.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            // 디버그 키는 비밀번호가 공개돼 있어 개인용으로만 쓴다. 배포하려면 keystore.properties를 만든다.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            // Gson이 리플렉션으로 필드 이름을 읽으므로 난독화/축소를 끈다.
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

// 디버그 키로 서명한 파일을 모르고 배포하지 않게 알린다.
if (releaseKey == null) gradle.taskGraph.whenReady {
    if (allTasks.any { it.project == project && it.name in setOf("packageRelease", "signReleaseBundle") }) {
        logger.warn("경고: keystore.properties가 없어 비밀번호가 공개된 디버그 키로 서명합니다. 이 파일은 배포하지 마세요. (README의 '배포용 서명')")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// ML Kit이 진단 정보를 Google로 보내는 코드를 앱에 넣지 않는다. 빈자리는 com/google/android/datatransport의 대체품이 채운다.
configurations.configureEach {
    exclude(group = "com.google.android.datatransport", module = "transport-runtime")
    exclude(group = "com.google.android.datatransport", module = "transport-backend-cct")
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:text-recognition-korean:16.0.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
