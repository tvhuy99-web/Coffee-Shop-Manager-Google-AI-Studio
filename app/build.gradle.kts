plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val ciKeystoreFile = rootProject.file(".ci/fm-a11y-ci-debug.keystore")
val hasCiKeystore = ciKeystoreFile.isFile

android {
    namespace = "com.fma11y.football"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.fma11y.football"
        minSdk = 24
        targetSdk = 35
        versionCode = 31
        versionName = "0.36.0-engine-fixes"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (hasCiKeystore) {
            create("ciDebug") {
                storeFile = ciKeystoreFile
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            if (hasCiKeystore) {
                signingConfig = signingConfigs.getByName("ciDebug")
            }
        }
        release {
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

    androidResources {
        noCompress += listOf("bin", "db", "mp3", "wav", "ogg")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.documentfile:documentfile:1.0.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
