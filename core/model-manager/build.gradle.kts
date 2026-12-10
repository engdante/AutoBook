// OwnApps shared model downloads: built-in catalog (assets/models.json), resumable download,
// sha256 check, free-space check, "will it run on this phone" by RAM. No UI (see studio-ui ModelCard).
// Included by each app from ../core/model-manager (see the app's settings.gradle.kts).
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.ownapps.models"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // .tar.bz2 model archives (sherpa-onnx releases). Only our sha256-checked archives are opened.
    implementation("org.apache.commons:commons-compress:1.27.1")
    testImplementation("junit:junit:4.13.2")
    // Android's org.json is a stub in local unit tests; this is the real one.
    testImplementation("org.json:json:20240303")
}
