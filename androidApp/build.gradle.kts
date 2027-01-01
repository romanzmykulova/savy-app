plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Signed here with the public key of this repository, which is worth nothing. Versions for people are signed elsewhere.
android {
    namespace = "im.savy.app"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "im.savy.app"
        minSdk = 30
        targetSdk = 36
        versionCode = 10
        versionName = "0.7.3"
    }
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.p12"); storeType = "PKCS12"
            storePassword = "android"; keyAlias = "debug"; keyPassword = "android"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("debug") }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            it.systemProperty("roborazzi.test.record", "true")
            it.maxHeapSize = "2g"
        }
    }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
        // LiveKit's streams of data, which nobody here uses: without them it says so once and goes on.
        // No phone is a 32-bit x86. Packed, the sound of calls makes the download a third.
        jniLibs { excludes += setOf("**/liblivekit_ffi.so", "**/libjnidispatch.so", "lib/x86/*.so"); useLegacyPackaging = true }
    }
}

dependencies {
    implementation(project(":ui"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.telecom)
    // Its AudioSwitch comes from another store than all else here and is not needed: where the sound goes is the phone's call's matter.
    // And its small protobuf: the whole one, which the notices bring, holds the same classes.
    implementation(libs.livekit.android) { exclude(group = "com.github.davidliu"); exclude(group = "com.google.protobuf", module = "protobuf-javalite") }
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.io.core)
    implementation(libs.unifiedpush.connector)
    implementation(libs.unifiedpush.embedded.fcm)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.compose.material3)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
