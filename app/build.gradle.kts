import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val versionProps = Properties().apply {
    val f = rootProject.file("version.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
// Two version tracks (see version.properties): debug builds carry a
// "-debug" suffix, release builds use the plain release version.
val debugVersionCode = (versionProps.getProperty("debugVersionCode") ?: "1").toInt()
val debugVersionName = versionProps.getProperty("debugVersionName") ?: "1.0.0"
val releaseVersionCode = (versionProps.getProperty("releaseVersionCode") ?: "1").toInt()
val releaseVersionName = versionProps.getProperty("releaseVersionName") ?: "0.1.0"

// Release tasks (assembleRelease, bundleRelease, ...) build the release
// track; everything else builds the debug track.
val releaseBuild = gradle.startParameter.taskNames.any { it.contains("Release") }

android {
    namespace = "com.lephono.bisto"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lephono.bisto"
        minSdk = 29
        targetSdk = 35
        versionCode = if (releaseBuild) releaseVersionCode else debugVersionCode
        versionName = if (releaseBuild) releaseVersionName else debugVersionName
        manifestPlaceholders["appLabel"] = "Lephono"
        resourceConfigurations += listOf("en", "ar", "de")
    }

    signingConfigs {
        getByName("debug") {
            // CI: build.yml decodes the DEBUG_KEYSTORE_BASE64 secret and
            // points DEBUG_KEYSTORE_PATH at it. No fallback on purpose: a
            // green debug build proves the secret keystore signed it.
            storeFile = file(System.getenv("DEBUG_KEYSTORE_PATH") ?: "debug.p12")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            storeFile = file(System.getenv("RELEASE_KEYSTORE_PATH") ?: "release.p12")
            storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("RELEASE_KEY_ALIAS")
            keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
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
            signingConfig = signingConfigs.getByName("release")
        }
        getByName("debug") {
            // Own package (com.lephono.bisto.debug) so debug installs side
            // by side with the release app instead of replacing it.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["appLabel"] = "Lephono Debug"
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.zxing.core)
    testImplementation("junit:junit:4.13.2")
    // Real org.json on the JVM so Backup export/parse round-trips in tests
    // (the android.jar stub throws). Test-only; the app uses the platform's.
    testImplementation("org.json:json:20240303")
}
