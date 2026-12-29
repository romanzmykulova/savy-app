plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.android.library)
}

// Every screen, for both phones.
kotlin {
    android {
        namespace = "im.savy.app.ui"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 30
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    listOf(iosSimulatorArm64(), iosArm64()).forEach { it.binaries.framework { baseName = "Savy"; isStatic = true } }

    sourceSets.commonMain.dependencies {
        api(project(":shared"))
        api(libs.compose.runtime)
        implementation(libs.compose.foundation)
        api(libs.compose.ui)
        implementation(libs.compose.animation)
        implementation(libs.compose.backhandler)
        implementation(libs.compose.material3)
        implementation(libs.kotlinx.datetime)
    }
    sourceSets.androidMain.dependencies { implementation(libs.androidx.activity.compose); implementation(libs.androidx.core.ktx); implementation(libs.androidsvg) }
}
