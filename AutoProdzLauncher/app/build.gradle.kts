plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dz.autoprodz.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "dz.autoprodz.launcher"
        minSdk = 21
        targetSdk = 34
        versionCode = 4
        versionName = "0.4"
        multiDexEnabled = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    kotlinOptions {
        jvmTarget = "1.8"
    }
}
