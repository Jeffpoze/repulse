plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.repulse.mobile"
    compileSdk = 36

    signingConfigs {
        // Fixed debug-only key (see signing/README.md) so every debug build updates in place.
        getByName("debug") {
            storeFile = rootProject.file("signing/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    defaultConfig {
        // Phone and watch share one application ID per channel; the namespaces differ.
        applicationId = "app.repulse"
        minSdk = 30
        targetSdk = 36
        versionCode = providers.gradleProperty("repulse.versionCode").get().toInt()
        versionName = providers.gradleProperty("repulse.versionName").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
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

    lint {
        abortOnError = true
        checkReleaseBuilds = false
        // Version-freshness checks would make CI fail whenever a library ships; upgrades are deliberate.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":core:nj-sync"))
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("androidx.camera:camera-camera2:1.5.3")
    implementation("androidx.camera:camera-lifecycle:1.5.3")
    implementation("androidx.camera:camera-view:1.5.3")
    implementation("androidx.camera:camera-mlkit-vision:1.5.3")
    implementation(project(":core:activity"))
    implementation(project(":core:ai"))
    implementation(project(":core:lan-sync"))
    implementation(libs.androidx.core.ktx)
    // OpenStreetMap tiles for workout routes (no API key).
    implementation(libs.osmdroid.android)
    implementation(libs.zxing.core)
    implementation(libs.play.services.code.scanner)
    // Health Connect: shares workouts with Samsung Health, Google Fit and other health apps.
    implementation(libs.health.connect)
    // Guava already ships in the app (via Google Play services); declaring it puts its
    // ListenableFuture, which CameraX's QR scanner uses, on the compile path too.
    implementation(libs.guava)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.junit)
}
