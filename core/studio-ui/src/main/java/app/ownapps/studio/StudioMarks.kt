package app.ownapps.studio

import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The OwnApps studio mark: a cardboard tag on a string (PLAN.md Ф0.5).
 * [Own]: the main mark (icons, Play). [Plain]: next to the "ownapps" name. [Zero]: "you paid 0.00", for the tips dialog.
 */
enum class TagMark { Own, Plain, Zero }

private class MarkColors(val ink: Color, val paper: Color, val string: Color, val muted: Color)

private fun markColors(dark: Boolean) =
    if (dark) MarkColors(Color(0xFFE9E1D5), Color(0xFF15130F), Color(0xFFF2B784), Color(0xFFB9AE9F))
    else MarkColors(Color(0xFF3B2C20), Color(0xFFF6F1E7), Color(0xFFB5532E), Color(0xFF6B5A4C))

private fun ImageVector.Builder.tag(c: MarkColors, text: String?) = group(rotate = -14f, pivotX = 60f, pivotY = 60f) {
    addPath(addPathNodes(StudioMarkPaths.BODY), fill = SolidColor(c.ink))
    addPath(addPathNodes(StudioMarkPaths.HOLE), fill = SolidColor(c.paper))
    if (text != null) addPath(addPathNodes(text), fill = SolidColor(c.paper))
    addPath(addPathNodes(StudioMarkPaths.STRING), stroke = SolidColor(c.string), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round)
}

private fun tagVector(kind: TagMark, dark: Boolean): ImageVector {
    val c = markColors(dark)
    val text = when (kind) { TagMark.Own -> StudioMarkPaths.OWN; TagMark.Zero -> StudioMarkPaths.ZERO; TagMark.Plain -> null }
    val s = StudioMarkPaths.VIEW_SIZE
    return ImageVector.Builder("OwnAppsTag$kind", s.dp, s.dp, s, s).apply {
        group(translationX = -StudioMarkPaths.VIEW_X, translationY = -StudioMarkPaths.VIEW_Y) { tag(c, text) }
    }.build()
}

private fun lockupVector(dark: Boolean): ImageVector {
    val c = markColors(dark)
    val w = StudioMarkPaths.LOCKUP_WIDTH
    return ImageVector.Builder("OwnAppsLockup", w.dp, 120.dp, w, 120f).apply {
        tag(c, null)
        addPath(addPathNodes(StudioMarkPaths.LOCKUP_OWN), fill = SolidColor(c.ink))
        addPath(addPathNodes(StudioMarkPaths.LOCKUP_APPS), fill = SolidColor(c.muted))
    }.build()
}

/** The tag mark, [size] square. Colours follow light/dark: ink on paper, or paper on charcoal. */
@Composable
fun StudioTag(kind: TagMark, size: Dp, modifier: Modifier = Modifier, dark: Boolean = isSystemInDarkTheme()) {
    val v = remember(kind, dark) { tagVector(kind, dark) }
    Image(v, contentDescription = if (kind == TagMark.Zero) "Price tag: 0.00" else "OwnApps", modifier = modifier.size(size))
}

/** Tag + "ownapps", [height] tall. */
@Composable
fun StudioLockup(height: Dp = 40.dp, modifier: Modifier = Modifier, dark: Boolean = isSystemInDarkTheme()) {
    val v = remember(dark) { lockupVector(dark) }
    Image(v, contentDescription = "OwnApps", modifier = modifier.height(height).aspectRatio(StudioMarkPaths.LOCKUP_WIDTH / 120f))
}
