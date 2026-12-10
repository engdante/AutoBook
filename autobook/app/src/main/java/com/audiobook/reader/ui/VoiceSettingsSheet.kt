package com.audiobook.reader.ui

import app.ownapps.speech.*

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.audiobook.reader.player.PlayerController
import com.audiobook.reader.player.Settings
import com.audiobook.reader.tts.ModelManager
import com.audiobook.reader.tts.ModelStatus
import com.audiobook.reader.tts.ModelVariant
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceSettingsSheet(onDismiss: () -> Unit) {
    val settings by Settings.state.collectAsState()
    val player by PlayerController.state.collectAsState()
    var speed by remember { mutableFloatStateOf(settings.speed) }
    var textScale by remember { mutableFloatStateOf(settings.textScale) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
            item {
                SectionTitle("Reading speed  ${String.format(Locale.US, "%.2f", speed)}×")
                Slider(
                    value = speed,
                    onValueChange = { speed = (it * 20).toInt() / 20f },
                    onValueChangeFinished = {
                        Settings.update { s -> s.copy(speed = speed) }
                        PlayerController.settingsChanged()
                    },
                    valueRange = 0.5f..2.0f,
                    steps = 29,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.8f, 1.0f, 1.2f, 1.5f).forEach { v ->
                        AssistChip(onClick = {
                            speed = v
                            Settings.update { s -> s.copy(speed = v) }
                            PlayerController.settingsChanged()
                        }, label = { Text("$v×") })
                    }
                }
                Spacer(Modifier.padding(4.dp))
                SectionTitle("Text size")
                Slider(
                    value = textScale,
                    onValueChange = { textScale = it },
                    onValueChangeFinished = { Settings.update { s -> s.copy(textScale = textScale) } },
                    valueRange = 0.8f..1.6f,
                )
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                OutlinedButton(
                    onClick = { onDismiss(); voiceChooserRequested.value = true },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Listen to all voices and test this phone") }
                SectionTitle("Natural voices")
                Text(
                    "The best sound, but they need a fast phone to read live.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(KOKORO_VOICES, key = { it.id }) { v ->
                Row(
                    Modifier.fillMaxWidth().clickable {
                        Settings.update { s -> s.copy(voiceId = v.id, lightVoiceKey = null) }
                        PlayerController.settingsChanged()
                    }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = settings.lightVoiceKey == null && settings.voiceId == v.id, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(v.name, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = null))
                        Text(
                            "${v.accent} ${v.gender}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                SectionTitle("Natural voices: download")
                ModelVariant.entries.forEach { v -> VariantRow(v, selected = settings.variant == v) }
                if (player.speedFactor > 0f) {
                    Text(
                        "Synthesis runs at ${String.format(Locale.US, "%.1f", player.speedFactor)}× real time on this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionTitle("Fast voices")
                Text(
                    "Simpler sound, but they read live on any phone.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(LIGHT_VOICES, key = { "light-" + it.key }) { v -> LightVoiceRow(v, selected = settings.lightVoiceKey == v.key) }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
    )
}

/** A fast voice: choosing it downloads its model if needed. */
@Composable
private fun LightVoiceRow(v: LightVoice, selected: Boolean) {
    val status by ModelManager.status(v.modelId).collectAsState()
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable {
                Settings.update { it.copy(lightVoiceKey = v.key) }
                if (status is ModelStatus.NotInstalled || status is ModelStatus.Failed) ModelManager.download(v.modelId)
                PlayerController.settingsChanged()
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(v.name, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = null))
                Text(
                    "${v.accent} ${v.gender} · ${ModelManager.sizeMb(v.modelId)} MB",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when (val s = status) {
                is ModelStatus.Installed -> if (!selected && LIGHT_VOICES.none { it.modelId == v.modelId && Settings.value.lightVoiceKey == it.key }) {
                    TextButton(onClick = { ModelManager.delete(v.modelId) }) { Text("Delete") }
                }
                is ModelStatus.Downloading -> Text((if (s.unpacking) "Downloaded, unpacking " else "") + "${(s.progress * 100).toInt()}%")
                else -> OutlinedButton(onClick = { ModelManager.download(v.modelId) }) { Text("Get") }
            }
        }
        (status as? ModelStatus.Downloading)?.let {
            LinearProgressIndicator(progress = { it.progress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        (status as? ModelStatus.Failed)?.let {
            Text("Failed: ${it.message}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun VariantRow(v: ModelVariant, selected: Boolean) {
    val status by ModelManager.status(v).collectAsState()
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable {
                Settings.update { it.copy(variant = v) }
                if (status is ModelStatus.NotInstalled || status is ModelStatus.Failed) ModelManager.download(v)
                PlayerController.settingsChanged()
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("${v.label} · ${v.approxMb} MB", style = MaterialTheme.typography.bodyLarge.copy(fontFamily = null))
                Text(v.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when (val s = status) {
                is ModelStatus.Installed -> if (!selected) TextButton(onClick = { ModelManager.delete(v) }) { Text("Delete") }
                is ModelStatus.Downloading -> Text((if (s.unpacking) "Downloaded, unpacking " else "") + "${(s.progress * 100).toInt()}%")
                else -> OutlinedButton(onClick = { ModelManager.download(v) }) { Text("Get") }
            }
        }
        (status as? ModelStatus.Downloading)?.let {
            LinearProgressIndicator(progress = { it.progress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        (status as? ModelStatus.Failed)?.let {
            Text("Failed: ${it.message}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}
