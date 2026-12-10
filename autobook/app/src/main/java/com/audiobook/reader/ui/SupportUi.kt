package com.audiobook.reader.ui

import app.ownapps.speech.*

import androidx.compose.runtime.Composable
import app.ownapps.studio.Component
import app.ownapps.studio.Studio
import app.ownapps.studio.StudioAboutDialog
import app.ownapps.studio.TipsDialog
import com.audiobook.reader.BuildConfig

// Auto Book includes espeak-ng (GPL-3.0), so it is GPL-3.0 too and its source must stay public.
const val SOURCE_URL = "https://github.com/engdante/AutoBook"
val PRIVACY_URL = Studio.privacyUrl("autobook")

/** "Buy me a coffee": tips paid through Google Play. */
@Composable
fun SupportDialog(onDismiss: () -> Unit) = TipsDialog(
    appName = "Auto Book",
    pitch = "If it reads your books well, you can say thanks.",
    onDismiss = onDismiss,
)

private val COMPONENTS = listOf(
    Component("sherpa-onnx", "speech engine", "Apache-2.0"),
    Component("ONNX Runtime", "neural network runtime", "MIT"),
    Component("Kokoro-82M", "voice model", "Apache-2.0"),
    Component("misaki", "pronunciation dictionaries", "Apache-2.0"),
    Component("Piper voices Kristin and Bryce (Bryce Beattie)", "fast voices", "Public domain"),
    Component("Kitten TTS micro (KittenML)", "fast voice Lily", "Apache-2.0"),
    Component("Pocket TTS (Kyutai)", "voice model", "CC-BY-4.0"),
    Component("Project Gutenberg", "free books and Alice's Adventures in Wonderland", "Public domain in the USA"),
    Component("Moonshine (Useful Sensors)", "speech recognition model", "MIT"),
    Component("espeak-ng", "phonemizer for unknown words", "GPL-3.0"),
    Component("piper-phonemize", "espeak-ng bindings", "MIT"),
    Component("LAME", "MP3 encoder", "LGPL-2.0"),
    Component("pdfbox-android", "PDF text", "Apache-2.0"),
    Component("jsoup", "EPUB/HTML text", "MIT"),
    Component("Apache Commons Compress", "model packages", "Apache-2.0"),
    Component("AndroidX, Jetpack Compose, Media3", "app framework, player", "Apache-2.0"),
    Component("Kotlin, kotlinx.coroutines", "language, concurrency", "Apache-2.0"),
    Component("Google Play Billing Library", "tips", "Android SDK License"),
)

/** Version, the OwnApps promises, source code, privacy policy, licences and the studio's other apps. */
@Composable
fun AboutDialog(onDismiss: () -> Unit) = StudioAboutDialog(
    appName = "Auto Book",
    version = BuildConfig.VERSION_NAME,
    packageName = BuildConfig.APPLICATION_ID,
    description = "Reads English books aloud with voices that run on your phone. " +
        "Voice models are downloaded once; everything else stays on the device.",
    licenseLine = "Auto Book is free software: you can redistribute and modify it under the GNU General Public License v3.0.",
    sourceUrl = SOURCE_URL,
    privacyUrl = PRIVACY_URL,
    components = COMPONENTS,
    onDismiss = onDismiss,
)
