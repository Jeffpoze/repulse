plugins { alias(libs.plugins.kotlin.jvm) }
kotlin { jvmToolchain(17) }
dependencies {
    api(libs.kotlinx.serialization.json)
    implementation("com.google.crypto.tink:tink:1.20.0")
    testImplementation(libs.junit)
}
