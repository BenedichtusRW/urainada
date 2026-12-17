plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "id.web.bened.urainada.fx"
    compileSdk = 35

    defaultConfig {
        applicationId = "id.web.bened.urainada"
        minSdk = 28
        targetSdk = 35
        versionCode = 15
        versionName = "1.3.2"
    }

    buildFeatures {
        buildConfig = true
    }

    flavorDimensions += "edition"

    productFlavors {
        create("lite") {
            dimension = "edition"
            applicationId = "id.web.bened.urainada.lite"
            resValue("string", "app_name", "UraiNada Lite")
            buildConfigField("boolean", "ENABLE_DOWNLOADER", "false")
            buildConfigField("String", "EDITION_LABEL", "\"Lite\"")
        }

        create("pro") {
            dimension = "edition"
            applicationId = "id.web.bened.urainada.pro"
            resValue("string", "app_name", "UraiNada Pro")
            buildConfigField("boolean", "ENABLE_DOWNLOADER", "true")
            buildConfigField("String", "EDITION_LABEL", "\"Pro\"")
            ndk {
                // Target modern 64-bit Android devices (98%+ of Android 9-15 phones) to keep APK ~35-45 MB
                abiFilters += listOf("arm64-v8a")
            }
        }
    }

    packaging {
        jniLibs {
            // Required by youtubedl-android so libpython.so & libffmpeg.so unpack to nativeLibraryDir
            useLegacyPackaging = true
        }
    }

    signingConfigs {
        val ksPath = System.getenv("KEYSTORE_PATH")
        if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
                keyAlias = System.getenv("KEY_ALIAS") ?: ""
                keyPassword = System.getenv("KEY_PASSWORD") ?: ""
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
        }
        debug {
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
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.media:media:1.7.0")
    implementation("androidx.webkit:webkit:1.12.1")

    // Pro-only embedded yt-dlp + FFmpeg engine (100% local on device, Rp 0 server cost)
    "proImplementation"("io.github.junkfood02.youtubedl-android:library:0.18.1")
    "proImplementation"("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
}
