package com.audiobook.reader.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.ownapps.speech.KOKORO_VOICES
import app.ownapps.speech.LIGHT_VOICES
import com.audiobook.reader.player.PlayerController
import com.audiobook.reader.player.Settings
import com.audiobook.reader.tts.ModelManager
import com.audiobook.reader.tts.ModelStatus
import com.audiobook.reader.tts.VoiceChoice
import com.audiobook.reader.tts.VoiceSamples
import com.audiobook.reader.tts.VoiceTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** Opens the chooser from anywhere (voice settings → "Compare voices"). */
val voiceChooserRequested = kotlinx.coroutines.flow.MutableStateFlow(false)

private val NATURAL = KOKORO_VOICES.map { VoiceChoice.Kokoro(it) }
private val FAST = LIGHT_VOICES.map { VoiceChoice.Fast(it) }

/** Sets the player to [c]. */
fun applyVoice(c: VoiceChoice) {
    Settings.update {
        when (c) {
            is VoiceChoice.Kokoro -> it.copy(voiceId = c.voice.id, lightVoiceKey = null)
            is VoiceChoice.Fast -> it.copy(lightVoiceKey = c.voice.key)
        }
    }
    PlayerController.settingsChanged()
}

/**
 * First run (and "Compare voices" in the voice settings): listen to every voice from the built-in
 * samples, pick one, download its model, and measure on this phone whether it can read it live.
 * The natural voices come first: if the fast ones were the default, people would never hear what
 * the app can do on a good phone.
 */
@Composable
fun VoiceChooserScreen(firstRun: Boolean, onDone: () -> Unit) {
    val context = LocalContext.current
    val settings by Settings.state.collectAsState()
    var playing by remember { mutableStateOf<String?>(null) }
    var picked by remember {
        mutableStateOf<VoiceChoice>(
            settings.lightVoice?.let { lv -> FAST.first { it.voice.key == lv.key } }
                ?: NATURAL.firstOrNull { it.voice.id == settings.voiceId } ?: NATURAL.first()
        )
    }
    /** null = choosing; else the voice being downloaded / tested. */
    var testing by remember { mutableStateOf<VoiceChoice?>(null) }

    DisposableEffect(Unit) { onDispose { VoiceSamples.stop() } }
    fun finish() {
        VoiceSamples.stop()
        Settings.voiceChosen = true
        onDone()
    }
    BackHandler { if (testing != null) testing = null else finish() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        val t = testing
        if (t != null) {
            TestPage(t, onBack = { testing = null }, onStart = { finish() }, onPickFast = { testing = null; picked = FAST.first() })
            return@Surface
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(20.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Choose a voice", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { finish() }) { Text(if (firstRun) "Later" else "Close") }
                    }
                    Text(
                        "Books are read on your phone, without internet. Tap ▶ to listen, then pick the voice you like. " +
                            "You can change it any time.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Section(
                        "Natural voices",
                        "The best sound. One download of ${ModelManager.sizeMb(NATURAL.first().modelId)} MB for all ${NATURAL.size}. " +
                            "Needs a fast phone to read aloud live; on a slower phone you can still turn a book into an audiobook with them.",
                    )
                }
                items(NATURAL, key = { it.key }) { c -> VoiceRow(c, picked == c, playing == c.key, { picked = it }) { k -> playing = k } }
                item {
                    HorizontalDivider(Modifier.padding(top = 12.dp))
                    Section("Fast voices", "Simpler sound, but they read live on any phone. A small download for each voice.")
                }
                items(FAST, key = { it.key }) { c -> VoiceRow(c, picked == c, playing == c.key, { picked = it }) { k -> playing = k } }
            }
            Surface(tonalElevation = 3.dp) {
                Button(
                    onClick = { VoiceSamples.stop(); playing = null; applyVoice(picked); testing = picked },
                    modifier = Modifier.fillMaxWidth().padding(16.dp).height(52.dp),
                ) {
                    val mb = if (ModelManager.isInstalled(picked.modelId)) "" else " · download ${ModelManager.sizeMb(picked.modelId)} MB"
                    Text("Use ${picked.name}$mb")
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, text: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 18.dp, bottom = 2.dp))
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
}

@Composable
private fun VoiceRow(c: VoiceChoice, selected: Boolean, playing: Boolean, onPick: (VoiceChoice) -> Unit, onPlaying: (String?) -> Unit) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().clickable { onPick(c) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = { onPick(c) })
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(c.name, style = MaterialTheme.typography.bodyLarge)
            Text(c.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = {
            if (playing) { VoiceSamples.stop(); onPlaying(null) }
            else {
                onPick(c)
                onPlaying(c.key)
                VoiceSamples.play(context, c.key) { onPlaying(null) }
            }
        }) { Icon(if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow, if (playing) "Stop" else "Listen to ${c.name}") }
    }
}

/** Downloads the voice's model if needed, then measures how fast this phone speaks it. */
@Composable
private fun TestPage(c: VoiceChoice, onBack: () -> Unit, onStart: () -> Unit, onPickFast: () -> Unit) {
    val context = LocalContext.current
    val status by ModelManager.status(c.modelId).collectAsState()
    var rtf by remember(c) { mutableStateOf(Settings.measuredRtf(c.key)?.toDouble()) }
    var testError by remember(c) { mutableStateOf<String?>(null) }

    LaunchedEffect(c) { if (!ModelManager.isInstalled(c.modelId)) ModelManager.download(c.modelId) }
    LaunchedEffect(c, status) {
        if (status is ModelStatus.Installed && rtf == null && testError == null) {
            PlayerController.pause()
            try {
                val r = withContext(Dispatchers.Default) { VoiceTest.measure(context, c, Settings.value.threads) }
                Settings.setMeasuredRtf(c.key, r.toFloat())
                rtf = r
            } catch (e: Throwable) {
                testError = e.message ?: e.toString()
            }
        }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(c.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(c.detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        when (val s = status) {
            is ModelStatus.Downloading -> {
                Text(s.describe("the voice"))
                LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                Text("You can leave this screen; the download continues.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            is ModelStatus.Failed -> {
                Text("Download failed: ${s.message}", color = MaterialTheme.colorScheme.error)
                Button(onClick = { ModelManager.download(c.modelId) }) { Text("Try again") }
            }
            ModelStatus.NotInstalled -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp)); Text("Starting the download…")
                }
            }
            ModelStatus.Installed -> {
                val r = rtf
                when {
                    testError != null -> Text("Could not test the voice: $testError", color = MaterialTheme.colorScheme.error)
                    r == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp)); Text("Testing how fast your phone speaks this voice…")
                    }
                    else -> Verdict(c, r, onPickFast)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onBack) { Text("Other voices") }
            Button(onClick = onStart, enabled = status is ModelStatus.Installed || status is ModelStatus.Downloading, modifier = Modifier.weight(1f)) {
                Text("Start reading")
            }
        }
    }
}

@Composable
private fun Verdict(c: VoiceChoice, rtf: Double, onPickFast: () -> Unit) {
    val x = String.format(Locale.US, "%.1f", 1 / rtf)
    when {
        rtf <= 0.8 -> {
            Text("✓ Your phone reads this voice live", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text("It speaks $x× faster than you listen, so reading never has to wait.")
        }
        rtf <= 1.0 -> {
            Text("Your phone just keeps up", style = MaterialTheme.typography.titleMedium)
            Text("It speaks about as fast as you listen. Reading may pause for a moment now and then, " +
                "especially when the phone is warm or busy.")
        }
        else -> {
            Text("Your phone is too slow to read this voice live", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
            Text("It needs ${String.format(Locale.US, "%.1f", rtf)} seconds for each second of speech, so live reading would keep stopping.")
            Text("• Use \"Create audiobook\": the phone prepares the whole book with ${c.name} in the background, then you listen without pauses.")
            Text("• Or listen live with a fast voice.")
            if (c is VoiceChoice.Kokoro) OutlinedButton(onClick = onPickFast) { Text("Choose a fast voice") }
        }
    }
}
