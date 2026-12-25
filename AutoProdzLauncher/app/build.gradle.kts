import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

fun propOrEnv(vararg names: String): String {
    for (name in names) {
        val envVal = System.getenv(name)?.trim()
        if (!envVal.isNullOrEmpty()) return envVal
        val propVal = project.findProperty(name)?.toString()?.trim()
        if (!propVal.isNullOrEmpty()) return propVal
    }
    return ""
}

val ksPath = propOrEnv("ANDROID_KEYSTORE_PATH")
val ksStorePass = propOrEnv("ANDROID_KEYSTORE_PASSWORD", "ANDROID_KEY_STORE_PASSWORD")
val ksAlias = propOrEnv("ANDROID_KEYSTORE_ALIAS", "ANDROID_KEY_ALIAS")
val ksKeyPass = propOrEnv("ANDROID_KEY_PASSWORD").ifEmpty { ksStorePass }

val ksFile = if (ksPath.isNotBlank()) File(ksPath) else null
val hasReleaseKeystore = ksFile != null && ksFile.isFile && ksFile.length() > 0L && ksStorePass.isNotBlank() && ksAlias.isNotBlank()

val licenseApiBase = (System.getenv("LICENSE_API_BASE")
    ?: project.findProperty("LICENSE_API_BASE")?.toString()
    ?: "https://autopro-suitebacken.onrender.com")
    .trimEnd('/')
    .replace("\"", "\\\"")

val launcherPublicKey = (System.getenv("LAUNCHER_LICENSE_PUBLIC_KEY")
    ?: project.findProperty("LAUNCHER_LICENSE_PUBLIC_KEY")?.toString()
    ?: "")
    .trim()
    .replace("\"", "\\\"")

android {
    namespace = "dz.autoprodz.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "dz.autoprodz.launcher"
        minSdk = 21
        targetSdk = 34
        versionCode = 14
        versionName = "1.2"
        multiDexEnabled = false
        buildConfigField("String", "LICENSE_API_BASE", "\"$licenseApiBase\"")
        buildConfigField("String", "LAUNCHER_PUBLIC_KEY", "\"$launcherPublicKey\"")
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = File(ksPath)
                storePassword = ksStorePass
                keyAlias = ksAlias
                keyPassword = ksKeyPass
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            } else if (project.findProperty("requireReleaseSigning")?.toString() == "true") {
                throw GradleException("Release keystore missing: cannot build unsigned APK.")
            }
        }
        getByName("debug") {
            isMinifyEnabled = false
        }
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

    testOptions {
        unitTests {
            all {
                it.testLogging {
                    events("passed", "skipped", "failed")
                    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                    showExceptions = true
                    showCauses = true
                    showStackTraces = true
                }
            }
        }
    }
}

dependencies {
    implementation("androidx.core:core:1.8.0")
    implementation("androidx.media3:media3-exoplayer:1.3.1")
    implementation("androidx.media3:media3-exoplayer-rtsp:1.3.1")
    implementation("org.uvccamera:lib:0.0.13")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
