package com.audiobook.reader.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.audiobook.reader.BuildConfig
import com.audiobook.reader.support.Tips
import com.audiobook.reader.support.TipsState

const val SOURCE_URL = "https://github.com/engdante/AutoBook"
const val PRIVACY_URL = "https://github.com/engdante/AutoBook/blob/main/PRIVACY.md"

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** "Buy me a coffee": tips paid through Google Play. */
@Composable
fun SupportDialog(onDismiss: () -> Unit) {
    val state by Tips.state.collectAsState()
    val thanks by Tips.thanks.collectAsState()
    val message by Tips.message.collectAsState()
    val activity = LocalContext.current.findActivity()
    LaunchedEffect(Unit) { Tips.load() }

    AlertDialog(
        onDismissRequest = { Tips.clearThanks(); Tips.clearMessage(); onDismiss() },
        title = { Text(if (thanks) "Thank you! ☕" else "Buy me a coffee") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (thanks) {
                    Text("Your tip arrived. It really helps keep Auto Book free, offline and without ads.")
                    return@Column
                }
                Text(
                    "Auto Book is free, works offline and has no ads or tracking. If it reads your books well, " +
                        "a small tip helps me keep improving it. Payment goes through Google Play.",
                )
                when (val s = state) {
                    TipsState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Connecting to Google Play…")
                    }
                    is TipsState.Unavailable -> Text(s.reason, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    is TipsState.Ready -> s.tips.forEach { tip ->
                        FilledTonalButton(
                            onClick = { activity?.let { Tips.buy(it, tip) } },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("${tip.emoji}  ${tip.label}", modifier = Modifier.weight(1f))
                            Text(tip.price, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
        },
        confirmButton = {
            TextButton(onClick = { Tips.clearThanks(); Tips.clearMessage(); onDismiss() }) { Text(if (thanks) "You're welcome" else "Close") }
        },
    )
}

private data class Component(val name: String, val use: String, val license: String)

private val COMPONENTS = listOf(
    Component("sherpa-onnx", "speech engine", "Apache-2.0"),
    Component("ONNX Runtime", "neural network runtime", "MIT"),
    Component("Kokoro-82M", "voice model", "Apache-2.0"),
    Component("misaki", "pronunciation dictionaries", "Apache-2.0"),
    Component("Pocket TTS (Kyutai)", "voice model", "CC-BY-4.0"),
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

/** Version, source code, privacy policy and the licences of what the app is built on. */
@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    val uri = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Auto Book ${BuildConfig.VERSION_NAME}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Reads English books aloud with voices that run on your phone. No account, no ads, no tracking; " +
                    "voice models are downloaded once and everything else stays on the device.")
                Text(
                    "Auto Book is free software: you can redistribute and modify it under the GNU General Public License v3.0.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row {
                    TextButton(onClick = { runCatching { uri.openUri(SOURCE_URL) } }) { Text("Source code") }
                    TextButton(onClick = { runCatching { uri.openUri(PRIVACY_URL) } }) { Text("Privacy policy") }
                }
                Text("Open-source components", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
                COMPONENTS.forEach { c ->
                    Column {
                        Text(c.name, style = MaterialTheme.typography.bodyMedium)
                        Text("${c.use} · ${c.license}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Full licence texts and the source code of every component are linked from the project page.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
