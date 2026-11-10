plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.shiftalarm"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.shiftalarm"
        minSdk = 26
        targetSdk = 34
        // GitHub Actions 빌드 번호를 버전으로 써서, 새 APK가 항상 이전 것보다 높은 버전이 되게 한다
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1)
        versionName = "1.0.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
    }

    // 빌드할 때마다 서명 키가 바뀌면 휴대폰이 덮어쓰기 설치를 거부한다.
    // 저장소에 넣어 둔 고정 디버그 키로 항상 같은 서명을 쓴다.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildFeatures {
        viewBinding = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // 단위 테스트에서 안드로이드 함수를 부르면 오류 대신 기본값을 돌려준다
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    testImplementation("junit:junit:4.13.2")
}
