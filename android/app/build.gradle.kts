plugins {
    id("com.android.application")
}

android {
    namespace = "com.wallmaster.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.wallmaster.app"
        minSdk = 26          // Android 8.0+ (WallpaperManager which-flag safe)
        targetSdk = 34
        versionCode = 2
        versionName = "1.1.0"
    }

    buildTypes {
        release {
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
