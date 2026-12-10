package com.audiobook.reader.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.audiobook.reader.book.BookRepository
import com.audiobook.reader.book.FreeBook
import com.audiobook.reader.book.FreeBookPage
import com.audiobook.reader.book.FreeBooks
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Search Project Gutenberg and add a book to the library with one tap; opens it when added. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FreeBooksScreen(onBack: () -> Unit, onAdded: (String) -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var searched by rememberSaveable { mutableStateOf("") }
    var books by remember { mutableStateOf<List<FreeBook>>(emptyList()) }
    var next by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    /** The book being downloaded, with its progress (0..1, or -1 while unknown / preparing). */
    var getting by remember { mutableStateOf<Pair<FreeBook, Float>?>(null) }
    var getJob by remember { mutableStateOf<Job?>(null) }
    var getError by remember { mutableStateOf<String?>(null) }
    val library by BookRepository.books.collectAsState()

    LaunchedEffect(searched, attempt) {
        loading = true; error = null; books = emptyList(); next = null
        try {
            val p = FreeBooks.search(searched)
            books = p.books; next = p.next
        } catch (e: Exception) {
            error = "Could not reach the book catalogue. Check your internet connection."
        } finally { loading = false }
    }

    fun loadMore() {
        val url = next ?: return
        if (loading) return
        loading = true
        scope.launch {
            try {
                val p: FreeBookPage = FreeBooks.page(url)
                books = books + p.books.filter { b -> books.none { it.id == b.id } }; next = p.next
            } catch (_: Exception) {
                next = null
            } finally { loading = false }
        }
    }

    fun get(b: FreeBook) {
        if (getting != null) return
        getting = b to -1f
        getJob = scope.launch {
            var file: java.io.File? = null
            try {
                file = FreeBooks.download(context, b) { done, all -> getting = b to (if (all > 0) done.toFloat() / all else -1f) }
                getting = b to -1f
                val meta = BookRepository.importFile(file, "pg${b.id}.epub") {}
                onAdded(meta.id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                getError = e.message ?: e.toString()
            } finally {
                file?.delete()
                getting = null
            }
        }
    }

    BackHandler { onBack() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Free books") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Title or author") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = ""; searched = "" }) { Icon(Icons.Filled.Clear, "Clear") }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { searched = query.trim(); focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Text(
                if (searched.isEmpty()) "Most read classics from Project Gutenberg. Over 70,000 books whose copyright has ended."
                else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(books, key = { it.id }) { b ->
                    val have = library.firstOrNull { it.title.equals(b.title, ignoreCase = true) && it.author.equals(b.author, ignoreCase = true) }
                    FreeBookRow(b, inLibrary = have != null, onGet = { if (have != null) onAdded(have.id) else get(b) })
                }
                if (next != null && error == null) item {
                    LaunchedEffect(books.size) { loadMore() }
                }
                item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        when {
                            loading -> CircularProgressIndicator()
                            error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(error!!, color = MaterialTheme.colorScheme.error)
                                TextButton(onClick = { attempt++ }) { Text("Try again") }
                            }
                            books.isEmpty() -> Text("No books found. Try another title or the author's last name.")
                        }
                    }
                }
                item {
                    Text(
                        "Books from Project Gutenberg (gutenberg.org). They are free of copyright in the " +
                            "United States; if you live elsewhere, check the laws of your country.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
        }
    }

    getting?.let { (b, p) ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Adding book") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(b.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (p >= 0f) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { getJob?.cancel() }) { Text("Cancel") } },
        )
    }
    getError?.let { msg ->
        AlertDialog(
            onDismissRequest = { getError = null },
            title = { Text("Could not add the book") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { getError = null }) { Text("OK") } },
        )
    }
}

@Composable
private fun FreeBookRow(b: FreeBook, inLibrary: Boolean, onGet: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onGet).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val cover by produceState<android.graphics.Bitmap?>(null, b.id) { value = FreeBooks.cover(b.coverUrl) }
        Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.size(48.dp, 68.dp)) {
            val c = cover
            if (c != null) Image(c.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Box(contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Outlined.MenuBook, null, tint = MaterialTheme.colorScheme.outline) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(b.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (b.author.isNotBlank()) Text(
                b.author, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (inLibrary) TextButton(onClick = onGet) { Text("Open") } else FilledTonalButton(onClick = onGet) { Text("Add") }
    }
}


/** Debug: opens the screen from adb. */
val freeBooksRequested = kotlinx.coroutines.flow.MutableStateFlow(false)

/** Debug: opens a book from adb. */
val openBookRequested = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
