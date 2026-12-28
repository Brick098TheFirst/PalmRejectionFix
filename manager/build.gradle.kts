/*
 * opensung manager - the companion app for the opensung Magisk module.
 *
 * Toolchain is pinned to what CI provides (Gradle 9.9.4, JDK 21, Android
 * platform 37.1): AGP 9 is the only AGP that runs on Gradle 9, and Compose 1.13
 * (BOM 2026.12.00) refuses to build against anything below compileSdk 37.1.
 * AGP 9 compiles Kotlin itself, so no kotlin-android plugin is applied.
 */
plugins {
    id("com.android.application") version "9.5.3"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
}

android {
    namespace = "dev.brick.opensung"

    // 37.1 = the platform the workflow installs (platforms;android-37.1)
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.smileyface.opensung"
        minSdk = 29
        targetSdk = 37
        // the workflow passes these from module.prop so app and module never drift
        versionCode = (project.findProperty("versionCode") as String? ?: "30000").toInt()
        versionName = project.findProperty("versionName") as String? ?: "3.0.0"
        // ML Kit's OCR and digital-ink native libraries are ~100 MB across all four
        // ABIs. The module only targets the S Pen Galaxy tablets (arm64-v8a and
        // armeabi-v7a), and shipping x86/x86_64 wasted ~45 MB of the module zip.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            // left unsigned on purpose: CI aligns and signs with apksigner so the
            // signing key never has to live in the repository
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    // AnimatedContent for the tab switch: foundation pulls animation-core, but the
    // AnimatedContent API itself lives in :animation
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.15.0")
    // lifecycleScope + coroutines: explicit, so the build does not depend on what
    // activity-compose happens to pull in
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    // Math Solver: on-device ink recognition (models are downloaded once; no network
    // needed at solve time) and bundled Latin OCR for raster screenshots / Screen Write.
    // Both are offline inference: the equation never leaves the device.
    implementation("com.google.mlkit:digital-ink-recognition:19.0.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")

    testImplementation("junit:junit:4.13.2")
}
