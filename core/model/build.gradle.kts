plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// Shared with the iPhone and Apple Watch apps: Android/JVM, iOS and watchOS (Apple Watch Ultra 2
// runs arm64_32, which is watchosArm64; newer watches and the simulator use the arm64 targets).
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
        commonTest.dependencies { implementation(kotlin("test")) }
        jvmTest.dependencies { implementation(libs.junit) }
    }
}
