package app.readshelf.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle

private fun scheme(t: AppTheme, dark: Boolean): ColorScheme {
    val p = t.seed; val a = t.accent
    return if (dark) darkColorScheme(
        primary = lerp(p, Color.White, 0.25f), onPrimary = Color.Black,
        primaryContainer = lerp(p, Color.Black, 0.45f), onPrimaryContainer = lerp(a, Color.White, 0.5f),
        secondary = a, onSecondary = Color.Black,
        secondaryContainer = lerp(a, Color.Black, 0.7f), onSecondaryContainer = lerp(a, Color.White, 0.6f),
        tertiary = lerp(a, Color.White, 0.3f), tertiaryContainer = lerp(p, Color.Black, 0.6f),
        background = t.darkBg, surface = t.darkBg,
        surfaceVariant = lerp(t.darkBg, p, 0.14f), surfaceContainer = lerp(t.darkBg, p, 0.08f),
        surfaceContainerHigh = lerp(t.darkBg, p, 0.12f), surfaceContainerHighest = lerp(t.darkBg, p, 0.16f),
        surfaceContainerLow = lerp(t.darkBg, p, 0.05f),
    ) else lightColorScheme(
        primary = p, onPrimary = Color.White,
        primaryContainer = lerp(a, Color.White, 0.55f), onPrimaryContainer = lerp(p, Color.Black, 0.5f),
        secondary = lerp(p, a, 0.5f), secondaryContainer = lerp(a, Color.White, 0.7f),
        onSecondaryContainer = lerp(p, Color.Black, 0.55f),
        tertiary = lerp(p, Color.Black, 0.2f), tertiaryContainer = lerp(a, Color.White, 0.6f),
        background = t.lightBg, surface = t.lightBg,
        surfaceVariant = lerp(t.lightBg, a, 0.35f), surfaceContainer = lerp(t.lightBg, a, 0.18f),
        surfaceContainerHigh = lerp(t.lightBg, a, 0.25f), surfaceContainerHighest = lerp(t.lightBg, a, 0.32f),
        surfaceContainerLow = lerp(t.lightBg, a, 0.1f),
    )
}

private fun Typography.with(a: Appearance): Typography {
    fun TextStyle.f() = copy(fontFamily = a.font.family, fontSize = fontSize * a.textSize.scale,
        lineHeight = lineHeight * a.textSize.scale)
    return Typography(
        displayLarge.f(), displayMedium.f(), displaySmall.f(), headlineLarge.f(), headlineMedium.f(), headlineSmall.f(),
        titleLarge.f(), titleMedium.f(), titleSmall.f(), bodyLarge.f(), bodyMedium.f(), bodySmall.f(),
        labelLarge.f(), labelMedium.f(), labelSmall.f(),
    )
}

/** Multi-colour palette for charts and tiles, and the colours of the dashboard's gradient. */
data class Palette(val colors: List<Color>, val gradient: List<Color>) {
    operator fun get(i: Int): Color = colors[((i % colors.size) + colors.size) % colors.size]
}

val LocalPalette = staticCompositionLocalOf {
    Palette(listOf(Color(0xFFFF4D06), Color(0xFFFF8F00), Color(0xFFFFC400)), listOf(Color(0xFFFF4D06), Color(0xFFFF8F00)))
}

@Composable
fun ReadShelfTheme(appearance: Appearance = Appearance(), content: @Composable () -> Unit) {
    val dark = when (appearance.dark) {
        DarkMode.SYSTEM -> isSystemInDarkTheme()
        DarkMode.LIGHT -> false
        DarkMode.DARK, DarkMode.BLACK -> true
    }
    val ctx = LocalContext.current
    val base = if (appearance.theme == AppTheme.System && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else scheme(appearance.theme, dark)
    val colors = if (appearance.dark == DarkMode.BLACK) base.copy(
        background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color(0xFF0A0A0A),
    ) else base
    val raw = if (appearance.theme == AppTheme.System) listOf(colors.primary, colors.tertiary, colors.secondary,
        lerp(colors.primary, colors.tertiary, 0.5f), lerp(colors.secondary, colors.primary, 0.5f))
        else appearance.theme.palette
    val chart = if (dark) raw.map { lerp(it, Color.White, 0.12f) } else raw
    val gradient = if (appearance.theme.multi) raw.take(3)
        else listOf(colors.primary, lerp(colors.primary, raw.getOrElse(1) { colors.tertiary }, 0.7f))
    CompositionLocalProvider(LocalPalette provides Palette(chart, gradient)) {
        MaterialTheme(colorScheme = colors, typography = Typography().with(appearance), content = content)
    }
}
