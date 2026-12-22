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
val hasReleaseKeystore =
    ksFile != null && ksFile.isFile && ksFile.length() > 0L && ksStorePass.isNotBlank() && ksAlias.isNotBlank()

val appVersionCode = propOrEnv("APP_VERSION_CODE").toIntOrNull()?.coerceAtLeast(1) ?: 1
val appVersionName = propOrEnv("APP_VERSION_NAME")
    .ifEmpty { "2.0" }
    .replace("\"", "\\\"")

val licenseApiBase = propOrEnv("LICENSE_API_BASE")
    .ifEmpty { "https://autopro-suitebacken.onrender.com" }
    .trimEnd('/')
    .replace("\"", "\\\"")

android {
    namespace = "dz.autopro.cockpitstudio"
    compileSdk = 34

    defaultConfig {
        applicationId = "dz.autopro.cockpitstudio"
        minSdk = 21
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
        multiDexEnabled = true
        buildConfigField("String", "LICENSE_API_BASE", "\"$licenseApiBase\"")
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
        compose = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            all {
                it.testLogging {
                    events("passed", "skipped", "failed")
                    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                    showExceptions = true
                    showCauses = true
                    showStackTraces = true
                    showStandardStreams = true
                }
            }
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    kotlinOptions {
        jvmTarget = "1.8"
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/*.kotlin_module"
            )
        }
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("dev.mobile:dadb:1.2.7")
    implementation("com.android.tools.build:apksig:8.5.2")
    implementation("org.smali:dexlib2:2.5.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
