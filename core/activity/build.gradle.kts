plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "app.repulse.core.activity"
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
    api(project(":core:workout"))
    api(project(":core:fitness"))
    implementation(libs.androidx.core.ktx)
    implementation("com.google.android.gms:play-services-location:21.4.0")
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
}
