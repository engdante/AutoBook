package com.audiobook.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.audiobook.reader.audio.Mp3Player
import java.util.Locale

private val SPEEDS = listOf(0.8f, 0.9f, 1f, 1.1f, 1.2f, 1.35f, 1.5f, 1.75f, 2f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Mp3PlayerScreen(onBack: () -> Unit) {
    val s by Mp3Player.state.collectAsState()
    var dragging by remember { mutableStateOf<Float?>(null) }
    var speedMenu by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(s.index) { if (s.chapters.isNotEmpty()) list.animateScrollToItem((s.index - 2).coerceAtLeast(0)) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "MP3 audiobook", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        if (s.jobId == null) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) { Text("Nothing is playing") }
            return@Scaffold
        }
        Column(Modifier.fillMaxSize().padding(pad)) {
            LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth()) {
                itemsIndexed(s.chapters) { i, title ->
                    val current = i == s.index
                    Row(
                        Modifier.fillMaxWidth().clickable { Mp3Player.chapter(i); Mp3Player.play() }
                            .background(if (current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${i + 1}", modifier = Modifier.width(36.dp),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            title, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        if (current && s.playing) Icon(Icons.Filled.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }

            Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 12.dp + navBarPadding())) {
                    Text(
                        "Chapter ${s.index + 1} of ${s.chapters.size}", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(s.chapterTitle, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val dur = s.durationMs.coerceAtLeast(1)
                    Slider(
                        value = dragging ?: (s.positionMs.toFloat() / dur).coerceIn(0f, 1f),
                        onValueChange = { dragging = it },
                        onValueChangeFinished = { dragging?.let { Mp3Player.seekTo((it * dur).toLong()) }; dragging = null },
                    )
                    Row(Modifier.fillMaxWidth()) {
                        val shown = dragging?.let { (it * dur).toLong() } ?: s.positionMs
                        Text(clock(shown), style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.weight(1f))
                        Text("-" + clock((s.durationMs - shown).coerceAtLeast(0)), style = MaterialTheme.typography.bodySmall)
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { Mp3Player.previous() }) { Icon(Icons.Filled.SkipPrevious, "Previous chapter", Modifier.size(30.dp)) }
                        IconButton(onClick = { Mp3Player.skip(-30) }) { Icon(Icons.Filled.Replay30, "Back 30 seconds", Modifier.size(30.dp)) }
                        FilledIconButton(
                            onClick = { Mp3Player.toggle() }, modifier = Modifier.size(72.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(),
                        ) {
                            Icon(if (s.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (s.playing) "Pause" else "Play", Modifier.size(40.dp))
                        }
                        IconButton(onClick = { Mp3Player.skip(30) }) { Icon(Icons.Filled.Forward30, "Forward 30 seconds", Modifier.size(30.dp)) }
                        IconButton(onClick = { Mp3Player.next() }) { Icon(Icons.Filled.SkipNext, "Next chapter", Modifier.size(30.dp)) }
                    }
                    Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)) {
                        OutlinedButton(onClick = { speedMenu = true }) { Text("Speed ${fmtSpeed(s.speed)}") }
                        DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                            SPEEDS.forEach { v ->
                                DropdownMenuItem(
                                    text = { Text(fmtSpeed(v), fontWeight = if (v == s.speed) FontWeight.Bold else FontWeight.Normal) },
                                    onClick = { Mp3Player.setSpeed(v); speedMenu = false },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun fmtSpeed(v: Float) = String.format(Locale.US, "%s×", if (v % 1f == 0f) v.toInt().toString() else v.toString().trimEnd('0'))

private fun clock(ms: Long): String {
    val t = ms / 1000
    return if (t >= 3600) String.format(Locale.US, "%d:%02d:%02d", t / 3600, t / 60 % 60, t % 60)
    else String.format(Locale.US, "%d:%02d", t / 60, t % 60)
}
