package com.audiobook.reader.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.audiobook.reader.book.BookRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    companion object {
        const val ACTION_OPEN_MP3 = "com.audiobook.reader.action.OPEN_MP3"
    }

    private val incoming = MutableStateFlow<Uri?>(null)
    private val showMp3 = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        if (savedInstanceState == null) handleIntent(intent)
        // Resume MP3 exports interrupted by a restart.
        com.audiobook.reader.export.ExportManager.startService()
        setContent {
            AudiobookTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    AppRoot(incoming, showMp3)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        android.util.Log.i("MainActivity", "intent: ${intent?.action} ${intent?.data}")
        // The adb automation actions below (export, delete, play…) exist only in debug builds:
        // the activity is exported, so in a release build any other app could send them.
        val action = intent?.action
        if (action != null && action.startsWith("com.audiobook.reader.action.") && action != ACTION_OPEN_MP3 &&
            !com.audiobook.reader.BuildConfig.AUTOMATION
        ) return
        when (action) {
            ACTION_OPEN_MP3 -> showMp3.value = true
            // adb: am start -a com.audiobook.reader.action.DELETE_MP3  (deletes the files of the latest finished MP3 book)
            "com.audiobook.reader.action.DELETE_MP3" -> lifecycleScope.launch {
                val job = com.audiobook.reader.export.ExportManager.jobs.value
                    .filter { it.state == com.audiobook.reader.export.ExportState.DONE }.maxByOrNull { it.finishedAt } ?: return@launch
                val denied = com.audiobook.reader.export.ExportManager.deleteFiles(job.id)
                android.util.Log.i("MainActivity", "deleted ${job.title}, not allowed: ${denied.size}")
            }
            // adb: am start -a com.audiobook.reader.action.PLAY_MP3 [--ei chapter N]  (latest finished MP3 book)
            "com.audiobook.reader.action.PLAY_MP3" -> {
                val job = com.audiobook.reader.export.ExportManager.jobs.value
                    .filter { it.firstUri != null }.maxByOrNull { it.finishedAt } ?: return
                com.audiobook.reader.audio.Mp3Player.open(job, intent.getIntExtra("chapter", -1).takeIf { it >= 0 })
                showMp3.value = true
            }
            "com.audiobook.reader.action.PLAY" -> lifecycleScope.launch {
                val pc = com.audiobook.reader.player.PlayerController
                if (pc.state.value.book == null) {
                    BookRepository.books.value.maxByOrNull { it.lastOpened }?.let { pc.open(it.id) }
                }
                pc.play()
            }
            // adb: am start -a com.audiobook.reader.action.DOWNLOAD_ASR  (speech recognition for checked exports)
            "com.audiobook.reader.action.DOWNLOAD_ASR" -> com.audiobook.reader.tts.AsrModel.download()
            "com.audiobook.reader.action.PAUSE" -> com.audiobook.reader.player.PlayerController.pause()
            // adb shell am start -a com.audiobook.reader.action.EXPORT --es book "sherlock" --es engine pocket [--es format mp3] [--ez verify true] [--ez skipMatter false]
            "com.audiobook.reader.action.EXPORT" -> {
                val query = intent.getStringExtra("book")?.lowercase() ?: return
                val book = BookRepository.books.value.firstOrNull { query in it.title.lowercase() } ?: return
                val pocket = intent.getStringExtra("engine") == "pocket"
                val s = com.audiobook.reader.player.Settings.value
                com.audiobook.reader.export.ExportManager.enqueue(
                    book.id,
                    if (pocket) com.audiobook.reader.export.ExportEngine.POCKET else com.audiobook.reader.export.ExportEngine.KOKORO,
                    intent.getIntExtra("voice", s.voiceId),
                    intent.getStringExtra("pocketVoice") ?: com.audiobook.reader.tts.PocketModel.voice(null)?.key,
                    intent.getFloatExtra("speed", s.speed),
                    intent.getIntExtra("kbps", 48),
                    if (intent.getStringExtra("format") == "mp3") com.audiobook.reader.export.ExportFormat.MP3 else com.audiobook.reader.export.ExportFormat.M4B,
                    skipMatter = intent.getBooleanExtra("skipMatter", true),
                    verify = intent.getBooleanExtra("verify", false) && com.audiobook.reader.tts.AsrModel.isInstalled(),
                )
            }
            Intent.ACTION_VIEW -> intent.data?.let { incoming.value = it }
            Intent.ACTION_SEND -> {
                val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                if (stream != null) {
                    incoming.value = stream
                } else {
                    // Shared text (e.g. an article from the browser) becomes a small book.
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                    val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.take(60)?.replace('/', ' ') ?: "Shared text"
                    val f = File(cacheDir, "$subject.txt")
                    f.writeText(text)
                    incoming.value = Uri.fromFile(f)
                }
            }
        }
    }
}

@Composable
private fun AppRoot(incoming: MutableStateFlow<Uri?>, showMp3: MutableStateFlow<Boolean>) {
    var openBook by rememberSaveable { mutableStateOf<String?>(null) }
    var mp3Open by rememberSaveable { mutableStateOf(false) }
    val mp3Request by showMp3.collectAsState()
    LaunchedEffect(mp3Request) {
        if (mp3Request) {
            showMp3.value = false
            if (com.audiobook.reader.audio.Mp3Player.state.value.jobId != null) mp3Open = true
        }
    }
    var importing by remember { mutableStateOf<String?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun import(uri: Uri) {
        if (importing != null) return
        scope.launch {
            importing = "Opening…"
            try {
                val meta = BookRepository.import(uri) { msg -> importing = msg }
                openBook = meta.id
            } catch (e: Throwable) {
                importError = e.message ?: e.toString()
            } finally {
                importing = null
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) import(uri)
    }

    val pending by incoming.collectAsState()
    LaunchedEffect(pending) {
        pending?.let {
            incoming.value = null
            import(it)
        }
    }

    Box(Modifier.fillMaxSize()) {
        val id = openBook
        if (mp3Open) {
            BackHandler { mp3Open = false }
            Mp3PlayerScreen(onBack = { mp3Open = false })
        } else if (id == null) {
            LibraryScreen(
                onOpen = { openBook = it },
                onOpenMp3 = { job -> job?.let { com.audiobook.reader.audio.Mp3Player.open(it) }; mp3Open = true },
                onAdd = {
                    picker.launch(arrayOf("application/pdf", "application/epub+zip", "text/plain", "application/octet-stream"))
                },
            )
        } else {
            BackHandler { openBook = null }
            ReaderScreen(bookId = id, onBack = { openBook = null })
        }

        importing?.let { msg ->
            AlertDialog(
                onDismissRequest = {},
                confirmButton = {},
                title = { Text("Importing book") },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        CircularProgressIndicator()
                        Text(msg, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp))
                    }
                },
            )
        }
        importError?.let { msg ->
            AlertDialog(
                onDismissRequest = { importError = null },
                confirmButton = { TextButton(onClick = { importError = null }) { Text("OK") } },
                title = { Text("Could not import") },
                text = { Text(msg) },
            )
        }
    }
}
