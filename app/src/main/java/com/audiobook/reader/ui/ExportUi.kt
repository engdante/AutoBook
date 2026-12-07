package com.audiobook.reader.ui

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.audiobook.reader.book.BookMeta
import com.audiobook.reader.book.BookRepository
import com.audiobook.reader.export.ExportEngine
import com.audiobook.reader.export.ExportJob
import com.audiobook.reader.export.ExportManager
import com.audiobook.reader.export.ExportState
import com.audiobook.reader.export.formatDuration
import com.audiobook.reader.player.Settings
import com.audiobook.reader.tts.ModelStatus
import com.audiobook.reader.tts.PocketModel
import com.audiobook.reader.tts.RECOMMENDED_VOICES
import com.audiobook.reader.tts.VOICES
import kotlinx.coroutines.launch
import java.util.Locale

/** Measured on a Dimensity 8400 (6 threads): Kokoro ~1.5x real time, Pocket TTS ~1.1x. */
private const val KOKORO_RTF = 1.5
private const val POCKET_RTF = 1.0

@Composable
fun ExportDialog(book: BookMeta, onDismiss: () -> Unit) {
    val settings by Settings.state.collectAsState()
    val pocketStatus by PocketModel.status.collectAsState()
    val pocketVoices by PocketModel.voices.collectAsState()
    var engine by remember { mutableStateOf(ExportEngine.KOKORO) }
    var kokoroVoice by remember { mutableStateOf(settings.voiceId) }
    var pocketVoice by remember { mutableStateOf(pocketVoices.firstOrNull()?.key) }
    var speed by remember { mutableStateOf(settings.speed) }
    var kbps by remember { mutableStateOf(64) }
    var hours by remember { mutableStateOf<Double?>(null) }
    var voiceMenu by remember { mutableStateOf(false) }
    var addingVoice by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(book.id) {
        hours = try { ExportManager.estimateHours(BookRepository.load(book.id)) } catch (_: Exception) { null }
    }
    LaunchedEffect(pocketVoices) { if (pocketVoice == null || pocketVoices.none { it.key == pocketVoice }) pocketVoice = pocketVoices.firstOrNull()?.key }

    val voicePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }?.substringBeforeLast('.') ?: "My voice"
        addingVoice = true
        scope.launch {
            try {
                pocketVoice = PocketModel.addCustomVoice(uri, name).key
            } catch (e: Throwable) {
                voiceError = e.message ?: e.toString()
            } finally {
                addingVoice = false
            }
        }
    }

    val ready = engine == ExportEngine.KOKORO || (pocketStatus is ModelStatus.Installed && pocketVoice != null)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create MP3 audiobook") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(book.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "One MP3 per chapter in Audiobooks/${ExportManager.OUTPUT_ROOT}. Runs in the background and pauses while you listen in the app.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Label("Voice model")
                EngineRow(engine == ExportEngine.KOKORO, "Kokoro", "Fast · same voices as the player") { engine = ExportEngine.KOKORO }
                EngineRow(engine == ExportEngine.POCKET, "Pocket TTS (Kyutai)", "Heavier, very natural · clones a voice from a recording") { engine = ExportEngine.POCKET }

                if (engine == ExportEngine.KOKORO) {
                    Box {
                        OutlinedButton(onClick = { voiceMenu = true }) {
                            Text("Voice: ${VOICES[kokoroVoice].label}")
                            Icon(Icons.Filled.ArrowDropDown, null)
                        }
                        DropdownMenu(expanded = voiceMenu, onDismissRequest = { voiceMenu = false }, modifier = Modifier.heightIn(max = 360.dp)) {
                            VOICES.sortedWith(compareBy({ it.code !in RECOMMENDED_VOICES }, { it.accent }, { it.name })).forEach { v ->
                                DropdownMenuItem(
                                    text = { Text((if (v.code in RECOMMENDED_VOICES) "★ " else "") + v.label) },
                                    onClick = { kokoroVoice = v.id; voiceMenu = false },
                                )
                            }
                        }
                    }
                    Label("Speed  ${String.format(Locale.US, "%.2f", speed)}×")
                    Slider(value = speed, onValueChange = { speed = (it * 20).toInt() / 20f }, valueRange = 0.7f..1.5f)
                } else {
                    when (val s = pocketStatus) {
                        is ModelStatus.Installed -> {
                            pocketVoices.forEach { v ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { pocketVoice = v.key },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = pocketVoice == v.key, onClick = { pocketVoice = v.key })
                                    Text(v.name, modifier = Modifier.weight(1f))
                                    if (!v.builtIn) IconButton(onClick = { PocketModel.removeCustomVoice(v) }) {
                                        Icon(Icons.Outlined.Close, "Remove voice")
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { voicePicker.launch(arrayOf("audio/*")) }, enabled = !addingVoice) {
                                    Icon(Icons.Filled.Add, null); Spacer(Modifier.width(4.dp)); Text("Voice from a recording…")
                                }
                                if (addingVoice) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            }
                            Text(
                                "Use 5–25 s of one person speaking clearly, without music.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        is ModelStatus.Downloading -> {
                            Text("Downloading Pocket TTS: ${s.doneMb} of ${s.totalMb} MB")
                            LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                        }
                        is ModelStatus.Failed -> {
                            Text("Download failed: ${s.message}", color = MaterialTheme.colorScheme.error)
                            FilledTonalButton(onClick = { PocketModel.download() }) { Text("Retry") }
                        }
                        ModelStatus.NotInstalled -> {
                            Text("Pocket TTS needs a one-time download of about ${PocketModel.APPROX_MB} MB.")
                            FilledTonalButton(onClick = { PocketModel.download() }) { Text("Download Pocket TTS") }
                        }
                    }
                }

                Label("MP3 quality")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(48 to "48 kbps", 64 to "64 kbps", 96 to "96 kbps").forEach { (k, l) ->
                        FilterChip(selected = kbps == k, onClick = { kbps = k }, label = { Text(l) })
                    }
                }
                hours?.let { h ->
                    val audio = h / (if (engine == ExportEngine.KOKORO) speed else 1f)
                    val work = audio / (if (engine == ExportEngine.KOKORO) KOKORO_RTF else POCKET_RTF)
                    val mb = audio * 3600 * kbps / 8 / 1024
                    Text(
                        "About ${formatDuration((audio * 3600).toLong())} of audio (~${mb.toInt()} MB). " +
                            "Creating it takes roughly ${formatDuration((work * 3600).toLong())} on this phone; keep it charging.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = ready, onClick = {
                ExportManager.enqueue(book.id, engine, kokoroVoice, pocketVoice, speed, kbps)
                onDismiss()
            }) { Text("Start") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    voiceError?.let {
        AlertDialog(
            onDismissRequest = { voiceError = null },
            confirmButton = { TextButton(onClick = { voiceError = null }) { Text("OK") } },
            title = { Text("Cannot use this recording") },
            text = { Text(it) },
        )
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun EngineRow(selected: Boolean, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = null))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ExportCard(job: ExportJob, onPlay: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Files the app may not delete itself (e.g. created before a reinstall): Android asks the user.
    val systemDelete = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) ExportManager.remove(job.id)
    }
    val context = LocalContext.current
    fun deleteFiles() {
        scope.launch {
            val denied = ExportManager.deleteFiles(job.id)
            if (denied.isNotEmpty() && android.os.Build.VERSION.SDK_INT >= 30) {
                val pi = android.provider.MediaStore.createDeleteRequest(context.contentResolver, denied)
                systemDelete.launch(androidx.activity.result.IntentSenderRequest.Builder(pi.intentSender).build())
            } else if (denied.isNotEmpty()) {
                ExportManager.remove(job.id)
            }
        }
    }
    if (confirm) {
        val n = job.chaptersDone
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete MP3 audiobook?") },
            text = {
                Text(
                    if (n > 0) "${job.title}\n\n$n MP3 file${if (n == 1) "" else "s"} in ${ExportManager.outputLocation(job)} " +
                        "will be deleted from the phone. The book itself stays in the library."
                    else "${job.title}\n\nNo files were created yet; the entry will be removed."
                )
            },
            confirmButton = {
                TextButton(onClick = { confirm = false; deleteFiles() }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                Row {
                    if (n > 0) TextButton(onClick = { confirm = false; ExportManager.remove(job.id) }) { Text("Keep files") }
                    TextButton(onClick = { confirm = false }) { Text("Cancel") }
                }
            },
        )
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AudioFile, null, tint = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(job.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "MP3 · ${job.engine.label} · ${job.voiceLabel} · ${job.kbps} kbps",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            when (job.state) {
                ExportState.QUEUED, ExportState.RUNNING -> {
                    LinearProgressIndicator(progress = { job.progress }, modifier = Modifier.fillMaxWidth().padding(end = 8.dp), drawStopIndicator = {})
                    val parts = buildList {
                        add(if (job.state == ExportState.QUEUED) "Waiting in queue" else job.status ?: "Working…")
                        add("${(job.progress * 100).toInt()}%")
                        if (job.etaSeconds > 0) add("about ${formatDuration(job.etaSeconds)} left")
                    }
                    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { ExportManager.cancel(job.id) }) { Text("Stop") }
                    }
                }
                ExportState.DONE -> {
                    Text(
                        "Done · ${job.chaptersTotal} files · ${formatDuration(job.audioSeconds.toLong())} of audio\n${ExportManager.outputLocation(job)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { confirm = true }) {
                            Icon(Icons.Outlined.Delete, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Delete")
                        }
                        if (job.firstUri != null) {
                            val resume = com.audiobook.reader.audio.Mp3Player.savedChapter(job.id)
                            FilledTonalButton(onClick = onPlay) {
                                Icon(Icons.Filled.PlayArrow, null)
                                Text(if (resume != null) "Continue · ch. ${resume + 1}" else "Listen")
                            }
                        }
                    }
                }
                ExportState.FAILED, ExportState.CANCELLED -> {
                    Text(
                        if (job.state == ExportState.FAILED) "Failed: ${job.error}"
                        else "Stopped after ${job.chaptersDone} of ${job.chaptersTotal} chapters (finished files are kept)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (job.state == ExportState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { confirm = true }) { Text("Delete") }
                        TextButton(onClick = { ExportManager.retry(job.id) }) { Text("Resume") }
                    }
                }
            }
        }
    }
}
