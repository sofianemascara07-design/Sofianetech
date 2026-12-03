plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dz.autoprodz.launcher"
    compileSdk = 34
    defaultConfig {
        applicationId = "dz.autoprodz.launcher"
        minSdk = 16             // Android 4.1
        targetSdk = 34          // Android 14 (installable aussi sur 15 et 16)
        versionCode = 2
        versionName = "0.2"
        multiDexEnabled = false
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions { jvmTarget = "1.8" }
}
