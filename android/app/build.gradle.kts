import java.util.Properties

plugins {
    id("com.android.application")
}

// Release signing is configured from android/keystore.properties when present
// (created by .github/workflows/release.yml from WALLMASTER_* secrets, or
// locally — the file is git-ignored and must never be committed).
val keystorePropertiesFile = rootProject.file("keystore.properties")
val releaseSigningProps = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.wallmaster.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.wallmaster.app"
        minSdk = 26          // Android 8.0+ (WallpaperManager which-flag safe)
        targetSdk = 34
        versionCode = 3
        versionName = "1.2.0"
    }

    signingConfigs {
        create("release") {
            if (releaseSigningProps.getProperty("storeFile") != null) {
                storeFile = rootProject.file(releaseSigningProps.getProperty("storeFile"))
                storePassword = releaseSigningProps.getProperty("storePassword")
                keyAlias = releaseSigningProps.getProperty("keyAlias")
                keyPassword = releaseSigningProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            if (releaseSigningProps.getProperty("storeFile") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
    }
}

// Deliberately no AndroidX / third-party dependencies: the app is written
// against framework APIs only, so it builds with just the Android SDK.
