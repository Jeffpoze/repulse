import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

// RepulseCore.xcframework: the shared workout logic (model, engine, timers, set coach, live timer,
// sync messages) for the iPhone and Apple Watch apps in ios/. Build it with
// ./gradlew :shared:assembleRepulseCoreXCFramework
kotlin {
    jvmToolchain(17)
    val xcf = XCFramework("RepulseCore")
    listOf(iosArm64(), iosSimulatorArm64(), watchosArm64(), watchosDeviceArm64(), watchosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "RepulseCore"
            isStatic = true
            export(project(":core:model"))
            export(project(":core:workout"))
            export(project(":core:sync"))
            export(project(":core:fitness"))
            export(project(":core:ai"))
            xcf.add(this)
        }
    }
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
        optIn.add("kotlin.time.ExperimentalTime")
    }
    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            api(project(":core:workout"))
            api(project(":core:sync"))
            api(project(":core:fitness"))
            api(project(":core:ai"))
        }
    }
}
