// Pure Java, zero dependencies: no AndroidX, no Kotlin runtime, no Compose.
// Result: a tiny APK that starts instantly and uses almost no RAM.
plugins {
    id("com.android.application")
}

// Signing: CI passes these env vars. Locally (no env) the debug key is used.
val ksPath: String? = System.getenv("KEYSTORE_PATH")

android {
    namespace = "com.nejuni.installer"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.nejuni.installer"
        minSdk = 30
        targetSdk = 36
        versionCode = providers.gradleProperty("appVersionCode").orNull?.toInt() ?: 1
        versionName = providers.gradleProperty("appVersionName").orNull ?: "1.0"
    }

    signingConfigs {
        if (ksPath != null) {
            create("ci") {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (ksPath != null) signingConfigs.getByName("ci") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}
