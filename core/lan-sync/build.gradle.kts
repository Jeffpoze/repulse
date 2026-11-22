plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "app.repulse.core.lansync"
    compileSdk = 36

    defaultConfig {
        minSdk = 30
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":core:database"))
    implementation(libs.kotlinx.coroutines.android)
    // Wear OS Data Layer: phone ↔ watch over the system link (Bluetooth or Wi-Fi), no pairing code.
    api(libs.play.services.wearable)
}
