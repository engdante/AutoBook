package com.audiobook.reader.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import com.audiobook.reader.export.ExportManager
import androidx.compose.material.icons.outlined.Coffee
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.audiobook.reader.book.BookMeta
import com.audiobook.reader.book.BookRepository
import com.audiobook.reader.player.PlayerController
import com.audiobook.reader.player.Settings
import com.audiobook.reader.tts.ModelManager
import com.audiobook.reader.tts.ModelStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(onOpen: (String) -> Unit, onOpenMp3: (com.audiobook.reader.export.ExportJob?) -> Unit, onAdd: () -> Unit) {
    val mp3 by com.audiobook.reader.audio.Mp3Player.state.collectAsState()
    val books by BookRepository.books.collectAsState()
    val positions by BookRepository.positions.collectAsState()
    val settings by Settings.state.collectAsState()
    val modelStatus by ModelManager.status(settings.variant).collectAsState()
    val player by PlayerController.state.collectAsState()
    var showSettings by remember { mutableStateOf(false) }
    var showSupport by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<BookMeta?>(null) }
    var exportBook by remember { mutableStateOf<BookMeta?>(null) }
    val exports by ExportManager.jobs.collectAsState()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("Audiobooks") },
                actions = {
                    FilledTonalButton(
                        onClick = { showSupport = true },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                            containerColor = androidx.compose.ui.graphics.Color(0xFFFFDD00),
                            contentColor = androidx.compose.ui.graphics.Color(0xFF1B1B1B),
                        ),
                    ) {
                        Icon(Icons.Outlined.Coffee, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Buy me a coffee")
                    }
                    IconButton(onClick = { showSettings = true }) { Icon(Icons.Outlined.Tune, "Voice settings") }
                    IconButton(onClick = { showAbout = true }) { Icon(Icons.Outlined.Info, "About and licences") }
                },
                scrollBehavior = scroll,
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Add book") },
            )
        },
        bottomBar = {
            if (mp3.jobId != null && (mp3.playing || player.book == null || !player.playing)) {
                MiniPlayer(
                    title = mp3.title,
                    subtitle = mp3.chapterTitle,
                    playing = mp3.playing,
                    onToggle = { com.audiobook.reader.audio.Mp3Player.toggle() },
                    onClick = { onOpenMp3(null) },
                )
            } else player.book?.let { book ->
                MiniPlayer(
                    title = book.meta.title,
                    subtitle = book.segments.getOrNull(player.current)?.let { book.content.chapters[it.chapter].title } ?: "",
                    playing = player.playing,
                    onToggle = { PlayerController.toggle() },
                    onClick = { onOpen(book.meta.id) },
                )
            }
        },
    ) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp,
                bottom = pad.calculateBottomPadding() + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (modelStatus !is ModelStatus.Installed) {
                item { ModelCard(settings.variant, modelStatus) }
            }
            if (exports.isNotEmpty()) {
                item {
                    Text(
                        "Audiobooks", style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(exports, key = { "x" + it.id }) { ExportCard(it, onPlay = { onOpenMp3(it) }) }
                item {
                    Text(
                        "Books", style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
            if (books.isEmpty()) {
                item { EmptyLibrary() }
            }
            items(books, key = { it.id }) { b ->
                BookCard(
                    meta = b,
                    position = positions[b.id] ?: 0,
                    active = player.book?.meta?.id == b.id,
                    onClick = { onOpen(b.id) },
                    onDelete = { confirmDelete = b },
                    onExport = { exportBook = b },
                )
            }
        }
    }

    if (showSettings) VoiceSettingsSheet(onDismiss = { showSettings = false })
    if (showSupport) SupportDialog(onDismiss = { showSupport = false })
    if (showAbout) AboutDialog(onDismiss = { showAbout = false })
    exportBook?.let { ExportDialog(it, onDismiss = { exportBook = null }) }

    confirmDelete?.let { b ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Remove book?") },
            text = { Text("\"${b.title}\" and its reading position will be removed from the library.") },
            confirmButton = {
                TextButton(onClick = {
                    if (PlayerController.state.value.book?.meta?.id == b.id) PlayerController.close()
                    BookRepository.delete(b.id)
                    confirmDelete = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EmptyLibrary() {
    Column(
        Modifier.fillMaxWidth().padding(top = 48.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            Icons.AutoMirrored.Outlined.MenuBook, null,
            modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.outline,
        )
        Text("Your library is empty", style = MaterialTheme.typography.titleMedium)
        Text(
            "Add an English book in PDF, EPUB or TXT format and it will be read aloud by an AI voice that runs entirely on this phone.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun ModelCard(variant: com.audiobook.reader.tts.ModelVariant, status: ModelStatus) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.GraphicEq, null)
                Spacer(Modifier.width(8.dp))
                Text("Voice model", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            when (status) {
                is ModelStatus.Downloading -> {
                    Text("Downloading ${variant.label}: ${status.doneMb} of ${status.totalMb} MB")
                    LinearProgressIndicator(progress = { status.progress }, modifier = Modifier.fillMaxWidth())
                }
                is ModelStatus.Failed -> {
                    Text("Download failed: ${status.message}")
                    Button(onClick = { ModelManager.download(variant) }) { Text("Retry") }
                }
                else -> {
                    Text(
                        "${variant.label} (${variant.approxMb} MB) needs to be downloaded once. " +
                            "After that, reading works offline.",
                    )
                    Button(onClick = { ModelManager.download(variant) }) {
                        Icon(Icons.Filled.Download, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Download")
                    }
                }
            }
        }
    }
}

@Composable
private fun BookCard(meta: BookMeta, position: Int, active: Boolean, onClick: () -> Unit, onDelete: () -> Unit, onExport: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val progress = if (meta.totalSegments > 1) position.toFloat() / (meta.totalSegments - 1) else 0f
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(width = 44.dp, height = 58.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        meta.format.uppercase(),
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(
                    meta.title, style = MaterialTheme.typography.titleMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (meta.author.isNotBlank()) {
                    Text(
                        meta.author, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.weight(1f).height(4.dp),
                        drawStopIndicator = {},
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Create audiobook") },
                        leadingIcon = { Icon(Icons.Outlined.AudioFile, null) },
                        onClick = { menu = false; onExport() },
                    )
                    DropdownMenuItem(
                        text = { Text("Remove") },
                        leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniPlayer(title: String, subtitle: String, playing: Boolean, onToggle: () -> Unit, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp)
                .padding(bottom = 10.dp + navBarPadding()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledIconButton(onClick = onToggle) {
                Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pause" else "Play")
            }
        }
    }
}

@Composable
fun navBarPadding() = WindowInsets.navigationBars
    .asPaddingValues().calculateBottomPadding()
