import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.audiobook.reader"
    compileSdk = 36
    ndkVersion = "27.2.12479018"

    defaultConfig {
        // Play package name: fixed forever after the first upload. (The code namespace stays com.audiobook.reader.)
        applicationId = "app.ownapps.autobook"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "1.2"

        ndk {
            // Real phones only; the native TTS libraries are large.
            abiFilters += listOf("arm64-v8a")
        }
    }

    // Upload key for Google Play: keystore.properties (not in git) gives storeFile, storePassword, keyAlias, keyPassword.
    // Without it, release builds are signed with the debug key (fine for installing by hand, refused by Play).
    val keystoreProps = rootProject.file("keystore.properties").takeIf { it.isFile }?.let { f ->
        Properties().apply { f.inputStream().use { load(it) } }
    }
    signingConfigs {
        if (keystoreProps != null) create("upload") {
            storeFile = file(keystoreProps.getProperty("storeFile"))
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
            // adb automation intents (export, delete, play…) are for development only: any app could send them.
            buildConfigField("boolean", "AUTOMATION", "false")
        }
        debug {
            buildConfigField("boolean", "AUTOMATION", "true")
        }
        // The release code (R8, shrunk resources) signed with the debug key and with the adb test
        // actions, as a separate app (".qa"): a true first install next to the debug build, to see
        // whether R8 broke anything before an upload. Never uploaded; uninstalled after the test.
        create("qa") {
            initWith(getByName("release"))
            applicationIdSuffix = ".qa"
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("boolean", "AUTOMATION", "true")
            matchingFallbacks += listOf("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions { unitTests.isReturnDefaultValues = true }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // Offline neural TTS (sherpa-onnx: Kokoro, Pocket, Moonshine) and the espeak-ng phonemizer: core/speech

    // Book parsing
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    // Android / Compose
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.media:media:1.7.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Tips through Google Play
    implementation(project(":studio-ui"))
    implementation(project(":model-manager"))
    implementation(project(":speech"))

    testImplementation("junit:junit:4.13.2")
    // Android's org.json is a stub in local unit tests; this is the real one.
    testImplementation("org.json:json:20240303")
}
