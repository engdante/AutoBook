package app.ownapps.studio

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** "Buy me a coffee": tips paid through Google Play. [pitch] is one sentence on why to tip this app. */
@Composable
fun TipsDialog(appName: String, pitch: String, onDismiss: () -> Unit) {
    val state by Tips.state.collectAsState()
    val thanks by Tips.thanks.collectAsState()
    val message by Tips.message.collectAsState()
    val activity = LocalContext.current.findActivity()
    LaunchedEffect(Unit) { Tips.load() }
    val close = { Tips.clearThanks(); Tips.clearMessage(); onDismiss() }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (thanks) "Thank you! ☕" else "Buy me a coffee") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (thanks) {
                    Text("Your tip arrived. It really helps keep $appName free, offline and without ads.")
                    return@Column
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    StudioTag(TagMark.Zero, 64.dp)
                    Text("You paid 0.00 for $appName. It's yours, with no ads and no account.",
                        style = MaterialTheme.typography.titleMedium)
                }
                Text("$pitch A small tip helps me keep improving it. Payment goes through Google Play.")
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
        confirmButton = { TextButton(onClick = close) { Text(if (thanks) "You're welcome" else "Close") } },
    )
}

/**
 * The standard About screen of every OwnApps app: what it does, the five promises, app-specific
 * notices ([notices], e.g. model attribution), source and privacy links, components and their
 * licences, and the studio's other apps.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioAboutDialog(
    appName: String,
    version: String,
    packageName: String,
    description: String,
    privacyUrl: String,
    components: List<Component>,
    onDismiss: () -> Unit,
    promises: List<Pair<String, String>> = Studio.PROMISES,
    /** Only for an app whose licence needs it (GPL): a line about the licence and a link to the source. */
    licenseLine: String? = null,
    sourceUrl: String? = null,
    notices: @Composable () -> Unit = {},
) {
    val uri = LocalUriHandler.current
    fun open(url: String) { runCatching { uri.openUri(url) } }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$appName $version") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(description)

                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StudioLockup(height = 32.dp)
                    Text(Studio.TAGLINE, style = MaterialTheme.typography.bodyMedium, color = muted)
                }
                promises.forEach { (head, line) ->
                    Column {
                        Text(head, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(line, style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }

                notices()

                licenseLine?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(top = 4.dp)) }
                FlowRow {
                    sourceUrl?.let { url -> TextButton(onClick = { open(url) }) { Text("Source code") } }
                    TextButton(onClick = { open(privacyUrl) }) { Text("Privacy policy") }
                    TextButton(onClick = { open("mailto:${Studio.SUPPORT_EMAIL}") }) { Text("Contact") }
                }

                val others = Studio.APPS.filter { it.packageName != packageName }
                if (others.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("More apps by ${Studio.NAME}", style = MaterialTheme.typography.titleSmall)
                    others.forEach { app ->
                        TextButton(onClick = { open(Studio.playUrl(app.packageName)) }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(app.name, style = MaterialTheme.typography.bodyMedium)
                                Text(app.line, style = MaterialTheme.typography.bodySmall, color = muted)
                            }
                        }
                    }
                }

                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Open-source components", style = MaterialTheme.typography.titleSmall)
                components.forEach { c ->
                    Column {
                        Text(c.name, style = MaterialTheme.typography.bodyMedium)
                        Text("${c.use} · ${c.license}", style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
                Text(
                    "Full licence texts and the source code of every component are linked from the project page.",
                    style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
