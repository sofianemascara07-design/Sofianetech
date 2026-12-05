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
        versionCode = 10
        versionName = "1.0"
        multiDexEnabled = false
    }

    buildFeatures {
        buildConfig = true
    }

    flavorDimensions += "edition"
    productFlavors {
        create("standard") {
            dimension = "edition"
            applicationIdSuffix = ".standard"
            versionNameSuffix = "-standard"
            buildConfigField("boolean", "IS_PRO", "false")
            resValue("string", "app_name", "AutoProdz Launcher Standard")
        }
        create("pro") {
            dimension = "edition"
            versionNameSuffix = "-pro"
            buildConfigField("boolean", "IS_PRO", "true")
            resValue("string", "app_name", "AutoProdz Launcher Pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    kotlinOptions {
        jvmTarget = "1.8"
    }
}
