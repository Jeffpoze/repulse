plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// The AI coach chat, shared by the Android and Apple apps: what REPULSE tells the AI about your
// training, the tools it can call to look things up, and the Gemini / OpenAI request and reply
// formats. Each app sends the HTTP requests itself and draws its own chat screen.
kotlin {
    jvmToolchain(17)
    jvm()
    iosArm64()
    iosSimulatorArm64()
    watchosArm64()
    watchosDeviceArm64()
    watchosSimulatorArm64()
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
        optIn.add("kotlin.time.ExperimentalTime")
    }
    sourceSets {
        commonMain.dependencies {
            api(project(":core:workout"))
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        jvmTest.dependencies { implementation(libs.junit) }
    }
}
