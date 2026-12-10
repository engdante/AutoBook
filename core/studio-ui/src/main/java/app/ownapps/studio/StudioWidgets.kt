package app.ownapps.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.Coffee
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The "Buy me a coffee" pill at the top of every app's main screen (clay, like Auto Book). */
@Composable
fun TipsButton(onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Icon(Icons.Outlined.Coffee, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Buy me a coffee")
    }
}

/** What a model card shows: not downloaded yet, downloading, or failed. */
sealed interface ModelCardState {
    data object NotDownloaded : ModelCardState
    data class Downloading(val doneMb: Int, val totalMb: Int, val progress: Float) : ModelCardState
    data class Failed(val message: String) : ModelCardState
}

/**
 * The warm card shown on the main screen until the app's model is on the phone (the same in every app).
 * [what]: e.g. "Kokoro HQ (354 MB)". [after]: what works offline afterwards, e.g. "reading works offline".
 */
@Composable
fun ModelCard(
    title: String,
    icon: ImageVector,
    what: String,
    after: String,
    state: ModelCardState,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
    downloadLabel: String = "Download",
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            when (state) {
                is ModelCardState.Downloading -> {
                    Text("Downloading $what: ${state.doneMb} of ${state.totalMb} MB", style = MaterialTheme.typography.bodyLarge.copy(fontFamily = ReadingFont))
                    LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                }
                is ModelCardState.Failed -> {
                    Text("Download failed: ${state.message}", style = MaterialTheme.typography.bodyLarge.copy(fontFamily = ReadingFont))
                    Button(onClick = onDownload) { Text("Retry") }
                }
                ModelCardState.NotDownloaded -> {
                    Text("$what needs to be downloaded once. After that, $after.",
                        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = ReadingFont))
                    Button(onClick = onDownload) {
                        Icon(Icons.Filled.Download, null)
                        Spacer(Modifier.width(8.dp))
                        Text(downloadLabel)
                    }
                }
            }
        }
    }
}
