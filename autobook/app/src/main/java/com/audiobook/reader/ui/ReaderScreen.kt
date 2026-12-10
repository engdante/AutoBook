package com.audiobook.reader.ui

import app.ownapps.speech.*

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.audiobook.reader.book.LoadedBook
import com.audiobook.reader.player.PlayerController
import com.audiobook.reader.player.Settings
import com.audiobook.reader.player.SleepMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A row of the reader list: either a chapter heading or a paragraph. */
private sealed interface Row {
    data class Heading(val chapter: Int, val title: String) : Row
    data class Para(val index: Int) : Row
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(bookId: String, onBack: () -> Unit) {
    val state by PlayerController.state.collectAsState()
    var loadError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(bookId) {
        try {
            PlayerController.open(bookId)
        } catch (e: Throwable) {
            loadError = e.message ?: e.toString()
        }
    }

    val book = state.book?.takeIf { it.meta.id == bookId }
    if (book == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (loadError != null) Text("Cannot open book: $loadError") else CircularProgressIndicator()
        }
        return
    }
    ReaderContent(book, onBack)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderContent(book: LoadedBook, onBack: () -> Unit) {
    val state by PlayerController.state.collectAsState()
    val settings by Settings.state.collectAsState()
    var showChapters by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }

    val rows = remember(book) {
        val list = ArrayList<Row>()
        var lastChapter = -1
        book.paragraphs.forEachIndexed { pi, p ->
            if (p.chapter != lastChapter) {
                lastChapter = p.chapter
                val title = book.content.chapters[p.chapter].title
                // Skip the heading row when the chapter's first paragraph is its title anyway.
                val first = book.content.chapters[p.chapter].paragraphs.firstOrNull()?.trim()
                if (first == null || !first.equals(title.trim(), ignoreCase = true)) list += Row.Heading(p.chapter, title)
            }
            list += Row.Para(pi)
        }
        list
    }
    val rowOfParagraph = remember(rows) {
        IntArray(book.paragraphs.size).also { arr -> rows.forEachIndexed { ri, r -> if (r is Row.Para) arr[r.index] = ri } }
    }

    val current = state.current.coerceIn(0, book.segments.size - 1)
    val currentSeg = book.segments[current]
    val currentRow = rowOfParagraph[currentSeg.paragraph]
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentRow - 1).coerceAtLeast(0))
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    var follow by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    LaunchedEffect(dragged) { if (dragged) follow = false }
    LaunchedEffect(currentRow, follow) {
        if (!follow) return@LaunchedEffect
        val visible = listState.layoutInfo.visibleItemsInfo
        val item = visible.firstOrNull { it.index == currentRow }
        val viewport = listState.layoutInfo.viewportEndOffset
        // Only scroll when the paragraph is outside the upper two thirds of the screen.
        if (item == null || item.offset < 0 || item.offset + minOf(item.size, viewport / 3) > viewport * 2 / 3) {
            listState.animateScrollToItem(currentRow, -with(density) { 96.dp.roundToPx() })
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(book.meta.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text(
                            book.content.chapters[currentSeg.chapter].title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { showExport = true }) { Icon(Icons.Outlined.AudioFile, "Create audiobook") }
                    IconButton(onClick = { showChapters = true }) { Icon(Icons.AutoMirrored.Filled.FormatListBulleted, "Chapters") }
                    Box {
                        IconButton(onClick = { showSleep = true }) {
                            Icon(
                                if (state.sleepMode != SleepMode.OFF) Icons.Filled.Bedtime else Icons.Outlined.Bedtime,
                                "Sleep timer",
                                tint = if (state.sleepMode != SleepMode.OFF) MaterialTheme.colorScheme.secondary else androidx.compose.material3.LocalContentColor.current,
                            )
                        }
                        DropdownMenu(expanded = showSleep, onDismissRequest = { showSleep = false }) {
                            SleepMode.entries.forEach { m ->
                                DropdownMenuItem(
                                    text = { Text(if (m == state.sleepMode && m != SleepMode.OFF) "✓ ${m.label}" else m.label) },
                                    onClick = { PlayerController.setSleep(m); showSleep = false },
                                )
                            }
                        }
                    }
                    IconButton(onClick = { showSettings = true }) { Icon(Icons.Outlined.Tune, "Voice settings") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            )
        },
        bottomBar = { ControlPanel(book, current, state.playing, state.buffering, state.status, settings.speed, settings.lightVoice?.name ?: settings.voice.name, state.sleepEndsAt) { showSettings = true } },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            val bodyStyle = MaterialTheme.typography.bodyLarge.let {
                it.copy(fontSize = it.fontSize * settings.textScale, lineHeight = it.lineHeight * settings.textScale)
            }
            val highlight = MaterialTheme.colorScheme.secondaryContainer
            val dim = MaterialTheme.colorScheme.onBackground
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(rows, key = { _, r -> if (r is Row.Para) "p${r.index}" else "h${(r as Row.Heading).chapter}" }) { _, r ->
                    when (r) {
                        is Row.Heading -> Text(
                            r.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 28.dp, bottom = 12.dp),
                        )
                        is Row.Para -> {
                            val p = book.paragraphs[r.index]
                            val hl = if (current in p.firstSegment..p.lastSegment) current else -1
                            val text = remember(r.index, hl, highlight) {
                                buildAnnotatedString {
                                    for (si in p.firstSegment..p.lastSegment) {
                                        if (si > p.firstSegment) append(' ')
                                        val linkStyle = if (si == hl) SpanStyle(background = highlight) else SpanStyle()
                                        withLink(
                                            LinkAnnotation.Clickable(
                                                tag = "s$si",
                                                styles = TextLinkStyles(style = linkStyle.copy(textDecoration = TextDecoration.None)),
                                            ) {
                                                follow = true
                                                PlayerController.seekTo(si)
                                            }
                                        ) { append(book.segments[si].text) }
                                    }
                                }
                            }
                            Text(text, style = bodyStyle, color = dim, modifier = Modifier.padding(bottom = 14.dp))
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = !follow, enter = fadeIn(), exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            ) {
                SmallFloatingActionButton(onClick = {
                    follow = true
                    scope.launch { listState.animateScrollToItem(currentRow, -with(density) { 96.dp.roundToPx() }) }
                }) { Icon(Icons.Filled.MyLocation, "Go to current sentence") }
            }
        }
    }

    if (showSettings) VoiceSettingsSheet(onDismiss = { showSettings = false })
    if (showExport) ExportDialog(book.meta, onDismiss = { showExport = false })
    if (showChapters) ChaptersSheet(book, currentSeg.chapter, onDismiss = { showChapters = false }) { ci ->
        showChapters = false
        follow = true
        PlayerController.seekTo(book.chapterStarts[ci])
    }
    state.error?.let { msg ->
        AlertDialog(
            onDismissRequest = { PlayerController.clearError() },
            confirmButton = { TextButton(onClick = { PlayerController.clearError() }) { Text("OK") } },
            text = { Text(msg) },
        )
    }
}

@Composable
private fun ControlPanel(
    book: LoadedBook,
    current: Int,
    playing: Boolean,
    buffering: Boolean,
    status: String?,
    speed: Float,
    voiceName: String,
    sleepEndsAt: Long,
    onSettings: () -> Unit,
) {
    val total = book.segments.size
    val progress = if (total > 1) current.toFloat() / (total - 1) else 0f
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(bottom = navBarPadding())) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(3.dp), drawStopIndicator = {})
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val chapter = book.segments[current].chapter
                // The status ("Loading voice model…", "Finished") takes the place of the chapter line,
                // so the panel keeps its height.
                Text(
                    status ?: "Ch. ${chapter + 1}/${book.content.chapters.size} · ${(progress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.weight(1f))
                if (sleepEndsAt > 0) {
                    var now by remember { mutableStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(sleepEndsAt) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
                    val left = ((sleepEndsAt - now) / 1000).coerceAtLeast(0)
                    Text(
                        "⏾ %d:%02d  ".format(left / 60, left % 60),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                AssistChip(
                    onClick = onSettings,
                    label = { Text("$voiceName · ${"%.2f".format(speed).trimEnd('0').trimEnd('.')}×") },
                    colors = AssistChipDefaults.assistChipColors(),
                    modifier = Modifier.height(30.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { PlayerController.previousChapter() }) { Icon(Icons.Filled.SkipPrevious, "Previous chapter") }
                IconButton(onClick = { PlayerController.previous() }) { Icon(Icons.Filled.FastRewind, "Previous sentence") }
                // Fixed size: the buffering ring (70 dp) must not make the bar grow and shrink.
                Box(Modifier.size(70.dp), contentAlignment = Alignment.Center) {
                    FilledIconButton(
                        onClick = { PlayerController.toggle() },
                        modifier = Modifier.size(64.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(),
                    ) {
                        Icon(
                            if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            if (playing) "Pause" else "Play",
                            modifier = Modifier.size(34.dp),
                        )
                    }
                    if (playing && buffering) {
                        CircularProgressIndicator(Modifier.size(70.dp), strokeWidth = 3.dp)
                    }
                }
                IconButton(onClick = { PlayerController.next() }) { Icon(Icons.Filled.FastForward, "Next sentence") }
                IconButton(onClick = { PlayerController.nextChapter() }) { Icon(Icons.Filled.SkipNext, "Next chapter") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChaptersSheet(book: LoadedBook, currentChapter: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentChapter - 2).coerceAtLeast(0))
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "Chapters", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 32.dp)) {
            itemsIndexed(book.content.chapters) { ci, ch ->
                val start = book.chapterStarts[ci]
                if (start < 0) return@itemsIndexed
                val selected = ci == currentChapter
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(ci) }.padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${ci + 1}", modifier = Modifier.width(36.dp),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        ch.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                    )
                }
            }
        }
    }
}
