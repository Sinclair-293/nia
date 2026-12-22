import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.nia.studio"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.nia.studio"
        minSdk = 34 // Galaxy S24+(출시 Android 14)와 Galaxy Tab S11(출시 Android 16)만 대상으로 한다.
        targetSdk = 36
        versionCode = 14
        versionName = "1.9.2"

        // 두 기기 모두 64비트 ARM이다. ML Kit의 다른 CPU용 라이브러리(약 30MB)를 뺀다.
        ndk { abiFilters += "arm64-v8a" }
    }

    // 업데이트 설치에는 항상 같은 서명 키가 필요하다. nia.keystore가 있으면 PC의 기본 디버그 키 대신 쓴다.
    signingConfigs {
        getByName("debug") {
            rootProject.file("nia.keystore").takeIf { it.exists() }?.let { storeFile = it }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug")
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

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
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
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
