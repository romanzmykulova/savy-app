plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.android.library)
}

// Everything that is no screen. linuxX64 runs the tests natively, with the strings and regular expressions an iPhone has,
// and carries `probe`, which speaks to a real CRM from a terminal.
kotlin {
    android {
        namespace = "im.savy.app.shared"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 30
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    linuxX64 { binaries.executable("probe") { entryPoint = "im.savy.app.probe.main" } }
    iosSimulatorArm64()
    iosArm64()

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.json)
            api(libs.ktor.client.core)
            implementation(libs.kotlinx.datetime)
            implementation(libs.kotlinx.io.core)
        }
        commonTest.dependencies { implementation(kotlin("test")); implementation(libs.kotlinx.coroutines.test); implementation(libs.ktor.client.mock) }
        androidMain.dependencies { implementation(libs.ktor.client.okhttp) }
        iosMain.dependencies { implementation(libs.ktor.client.darwin) }
        linuxX64Main.dependencies { implementation(libs.ktor.client.curl) }
    }
    compilerOptions { optIn.addAll("kotlin.time.ExperimentalTime", "kotlin.concurrent.atomics.ExperimentalAtomicApi") }
}
