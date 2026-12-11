package app.ownapps.studio

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

/**
 * One app's accent: the only colour that differs between OwnApps apps. Everything else
 * (paper background, ink text, clay secondary, shapes, type) is the shared studio base.
 */
data class Accent(
    val light: Color, val onLight: Color, val lightContainer: Color, val onLightContainer: Color,
    val dark: Color, val onDark: Color, val darkContainer: Color, val onDarkContainer: Color,
) {
    companion object {
        /** Auto Book: ink blue. */
        val Ink = Accent(
            Color(0xFF1F3A5F), Color.White, Color(0xFFD6E3F7), Color(0xFF0A1C33),
            Color(0xFFA9C7F0), Color(0xFF0B2747), Color(0xFF27456B), Color(0xFFD6E3F7),
        )
        /** SampleGen Yo: mint. */
        val Mint = Accent(
            Color(0xFF1F6B53), Color.White, Color(0xFFC8EBDC), Color(0xFF00382A),
            Color(0xFF8BD9B8), Color(0xFF00382A), Color(0xFF1F5643), Color(0xFFC8EBDC),
        )
        /** Spare accent for the next apps. */
        val Lavender = Accent(
            Color(0xFF5B4B9A), Color.White, Color(0xFFE4DDF7), Color(0xFF1C1240),
            Color(0xFFC7BAF2), Color(0xFF2B1F5C), Color(0xFF433575), Color(0xFFE4DDF7),
        )
        /** Brick builder: ochre (mustard yellow, away from the clay secondary). */
        val Ochre = Accent(
            Color(0xFF7D5800), Color.White, Color(0xFFFFDEA6), Color(0xFF271900),
            Color(0xFFF4BE48), Color(0xFF422C00), Color(0xFF5F4100), Color(0xFFFFDEA6),
        )
        /** Ringtone Gen: raspberry. */
        val Raspberry = Accent(
            Color(0xFFA3245E), Color.White, Color(0xFFFFD9E2), Color(0xFF3E0020),
            Color(0xFFFFB1C8), Color(0xFF5E1135), Color(0xFF7E1F48), Color(0xFFFFD9E2),
        )
        /** I Ching: cinnabar. */
        val Cinnabar = Accent(
            Color(0xFF9A3A22), Color.White, Color(0xFFF8DCD2), Color(0xFF3B0D02),
            Color(0xFFF2B39E), Color(0xFF5A1A08), Color(0xFF7A2C16), Color(0xFFF8DCD2),
        )
    }
}

private val Clay = Color(0xFFB0662B)

private fun lightScheme(a: Accent) = lightColorScheme(
    primary = a.light, onPrimary = a.onLight,
    primaryContainer = a.lightContainer, onPrimaryContainer = a.onLightContainer,
    secondary = Clay, onSecondary = Color.White,
    secondaryContainer = Color(0xFFFBE3C8), onSecondaryContainer = Color(0xFF3A1E05),
    tertiary = Color(0xFF52634F),
    background = Color(0xFFFBF7F0), onBackground = Color(0xFF1E1B16),
    surface = Color(0xFFFBF7F0), onSurface = Color(0xFF1E1B16),
    surfaceVariant = Color(0xFFEDE5D8), onSurfaceVariant = Color(0xFF4D463B),
    surfaceContainerLowest = Color(0xFFFFFDF8),
    surfaceContainerLow = Color(0xFFF7F2EA),
    surfaceContainer = Color(0xFFF3EDE3),
    surfaceContainerHigh = Color(0xFFEDE6DA),
    surfaceContainerHighest = Color(0xFFE7DFD2),
    outline = Color(0xFF7F766A), outlineVariant = Color(0xFFD1C6B6),
)

/** Dark theme: warm charcoal, never blue-black. */
private fun darkScheme(a: Accent) = darkColorScheme(
    primary = a.dark, onPrimary = a.onDark,
    primaryContainer = a.darkContainer, onPrimaryContainer = a.onDarkContainer,
    secondary = Color(0xFFF2B784), onSecondary = Color(0xFF4A2808),
    secondaryContainer = Color(0xFF5C3613), onSecondaryContainer = Color(0xFFFBE3C8),
    background = Color(0xFF15130F), onBackground = Color(0xFFE9E1D5),
    surface = Color(0xFF15130F), onSurface = Color(0xFFE9E1D5),
    surfaceVariant = Color(0xFF3A342B), onSurfaceVariant = Color(0xFFD1C6B6),
    surfaceContainerLowest = Color(0xFF100E0B),
    surfaceContainerLow = Color(0xFF1B1915),
    surfaceContainer = Color(0xFF211E19),
    surfaceContainerHigh = Color(0xFF2B2722),
    surfaceContainerHighest = Color(0xFF36312B),
    outline = Color(0xFF9A9083), outlineVariant = Color(0xFF4D463B),
)

/** Serif for long reading text (books, stories, readings). */
val ReadingFont = FontFamily.Serif

@Composable
/** [serifBody]: bodyLarge in the reading serif, for apps whose main content is long text. */
fun StudioTheme(
    accent: Accent,
    dark: Boolean = isSystemInDarkTheme(),
    serifBody: Boolean = false,
    content: @Composable () -> Unit,
) {
    val base = Typography()
    MaterialTheme(
        colorScheme = if (dark) darkScheme(accent) else lightScheme(accent),
        typography = if (!serifBody) base else base.copy(
            bodyLarge = TextStyle(fontFamily = ReadingFont, fontSize = 18.sp, lineHeight = 29.sp),
        ),
        content = content,
    )
}
