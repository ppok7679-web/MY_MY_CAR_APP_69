plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ru.mycars.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.mycars.app"
        minSdk = 26          // Android 8.0 и новее
        targetSdk = 35
        versionCode = 5
        versionName = "0.5"
    }

    // Постоянный ключ подписи: без него GitHub каждый раз подписывает APK новым ключом,
    // и новую версию нельзя поставить поверх старой (только удалив приложение вместе с данными).
    signingConfigs {
        getByName("debug") {
            storeFile = file("mycars-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
}
