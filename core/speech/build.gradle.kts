// OwnApps speech: Kokoro and Pocket TTS, Moonshine speech check, misaki-style G2P, loudness, WAV.
// All through sherpa-onnx (ONNX Runtime) on the CPU. Model files come from model-manager / the app;
// every engine takes the folder of its model.
// Included by each app from ../core/speech; the app's settings.gradle.kts must list the repositories
//   maven { url = uri("../core/maven") }   // sherpa-onnx AAR
//   maven { url = uri("https://jitpack.io") } // piper-phonemize (espeak-ng)
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.ownapps.speech"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    api("com.k2fsa:sherpa-onnx:2.0.3")
    api("com.github.csukuangfj.piper-phonemize:piper-phonemize:v1.6.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
}
