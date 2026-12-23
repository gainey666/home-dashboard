package homedashboard.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import homedashboard.AlertLevel

@Immutable
data class Palette(
    val dark: Boolean,
    val bg: Color, val panel: Color, val panel2: Color, val line: Color,
    val text: Color, val dim: Color, val faint: Color, val accent: Color, val link: Color,
    val temp: Color, val feels: Color, val rain: Color, val wind: Color, val gust: Color, val good: Color,
    val warning: Color, val watch: Color, val advisory: Color, val statement: Color, val onAlert: Color,
)

val DarkPalette = Palette(
    dark = true,
    bg = Color(0xFF0B0E13), panel = Color(0xFF131820), panel2 = Color(0xFF1A202B), line = Color(0xFF283040),
    text = Color(0xFFEEF1F6), dim = Color(0xFF9AA4B6), faint = Color(0xFF5E6879), accent = Color(0xFF4CC9F0), link = Color(0xFF6CB6FF),
    temp = Color(0xFFFF8A4C), feels = Color(0xFFFFC857), rain = Color(0xFF4C9DFF), wind = Color(0xFF8BD3A8), gust = Color(0xFF5A9E77), good = Color(0xFF4ADE80),
    warning = Color(0xFFD32F2F), watch = Color(0xFFF57C00), advisory = Color(0xFFF9C80E), statement = Color(0xFF2F6FD3), onAlert = Color.White,
)

val LightPalette = Palette(
    dark = false,
    bg = Color(0xFFF3F5F8), panel = Color(0xFFFFFFFF), panel2 = Color(0xFFEAEDF2), line = Color(0xFFD6DBE3),
    text = Color(0xFF15181D), dim = Color(0xFF545E6E), faint = Color(0xFF8C95A4), accent = Color(0xFF0077B6), link = Color(0xFF0B63CE),
    temp = Color(0xFFE0561B), feels = Color(0xFFC58A00), rain = Color(0xFF1F6FE0), wind = Color(0xFF2E8B57), gust = Color(0xFF7FBF9A), good = Color(0xFF15803D),
    warning = Color(0xFFC62828), watch = Color(0xFFEF6C00), advisory = Color(0xFFF2B705), statement = Color(0xFF1E5BB8), onAlert = Color.White,
)

val LocalPalette = staticCompositionLocalOf { DarkPalette }

fun Palette.levelColor(l: AlertLevel): Color = when (l) {
    AlertLevel.WARNING -> warning
    AlertLevel.WATCH -> watch
    AlertLevel.ADVISORY -> advisory
    AlertLevel.STATEMENT, AlertLevel.OTHER -> statement
}

fun Palette.onLevel(l: AlertLevel): Color = if (l == AlertLevel.ADVISORY) Color(0xFF1A1400) else onAlert

@Composable
fun DashboardTheme(p: Palette, textScale: Float = 1f, content: @Composable () -> Unit) {
    val scheme = if (p.dark) darkColorScheme(
        primary = p.accent, onPrimary = Color.Black, secondary = p.link, background = p.bg, onBackground = p.text,
        surface = p.panel, onSurface = p.text, surfaceVariant = p.panel2, onSurfaceVariant = p.dim, outline = p.line,
        outlineVariant = p.line, surfaceContainer = p.panel2, surfaceContainerHigh = p.panel2, surfaceContainerHighest = p.line,
        surfaceContainerLow = p.panel, error = p.warning,
    ) else lightColorScheme(
        primary = p.accent, onPrimary = Color.White, secondary = p.link, background = p.bg, onBackground = p.text,
        surface = p.panel, onSurface = p.text, surfaceVariant = p.panel2, onSurfaceVariant = p.dim, outline = p.line,
        outlineVariant = p.line, surfaceContainer = p.panel2, surfaceContainerHigh = p.panel2, surfaceContainerHighest = p.line,
        surfaceContainerLow = p.panel, error = p.warning,
    )
    val t = Typography()
    val k = textScale.coerceIn(0.7f, 2f)
    // larger than desktop defaults: readable from across a room
    val type = t.copy(
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = (34 * k).sp, lineHeight = (40 * k).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = (26 * k).sp, lineHeight = (32 * k).sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = (22 * k).sp, lineHeight = (28 * k).sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = (18 * k).sp, lineHeight = (24 * k).sp),
        bodyLarge = t.bodyLarge.copy(fontSize = (17 * k).sp, lineHeight = (25 * k).sp),
        bodyMedium = t.bodyMedium.copy(fontSize = (15.5f * k).sp, lineHeight = (22 * k).sp),
        bodySmall = t.bodySmall.copy(fontSize = (13.5f * k).sp, lineHeight = (19 * k).sp, color = p.dim),
        labelLarge = t.labelLarge.copy(fontSize = (15 * k).sp),
        labelMedium = t.labelMedium.copy(fontSize = (13.5f * k).sp),
        labelSmall = t.labelSmall.copy(fontSize = (12 * k).sp),
    )
    CompositionLocalProvider(LocalPalette provides p, LocalScale provides k) {
        MaterialTheme(colorScheme = scheme, typography = type) {
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides p.text, content = content)
        }
    }
}

val LocalScale = staticCompositionLocalOf { 1f }
