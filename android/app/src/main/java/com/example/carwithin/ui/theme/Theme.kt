package com.example.carwithin.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp

internal enum class ThemeMode(val id: String, val title: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色"),
}

internal data class Appearance(
    val palette: ThemePalette = ThemePalette.CINNABAR,
    val mode: ThemeMode = ThemeMode.SYSTEM,
) {
    fun isDark(systemDark: Boolean): Boolean = when (mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    companion object {
        fun restore(palette: String?, mode: String?) = Appearance(
            ThemePalette.entries.firstOrNull { it.id == palette } ?: ThemePalette.CINNABAR,
            ThemeMode.entries.firstOrNull { it.id == mode } ?: ThemeMode.SYSTEM,
        )
    }
}

private data class PaletteColors(
    val background: Long,
    val surface: Long,
    val ink: Long,
    val muted: Long,
    val accent: Long,
    val onAccent: Long,
) {
    fun scheme(dark: Boolean): ColorScheme {
        val page = Color(background)
        val card = Color(surface)
        val text = Color(ink)
        val subtle = Color(muted)
        val primary = Color(accent)
        val onPrimary = Color(onAccent)
        val accentSurface = lerp(card, primary, if (dark) .19f else .12f)
        val raised = lerp(card, text, if (dark) .055f else .04f)
        val higher = lerp(card, text, if (dark) .085f else .065f)
        val highest = lerp(card, text, if (dark) .12f else .095f)
        val base = if (dark) darkColorScheme() else lightColorScheme()
        return base.copy(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = accentSurface,
            onPrimaryContainer = text,
            inversePrimary = accentSurface,
            secondary = primary,
            onSecondary = onPrimary,
            secondaryContainer = accentSurface,
            onSecondaryContainer = text,
            tertiary = subtle,
            onTertiary = page,
            tertiaryContainer = raised,
            onTertiaryContainer = text,
            background = page,
            onBackground = text,
            surface = card,
            onSurface = text,
            surfaceVariant = higher,
            onSurfaceVariant = subtle,
            surfaceTint = primary,
            inverseSurface = text,
            inverseOnSurface = page,
            error = Color(if (dark) 0xFFFFB7AA else 0xFF972F27),
            onError = Color(if (dark) 0xFF37100D else 0xFFFFFFFF),
            errorContainer = Color(if (dark) 0xFF542622 else 0xFFF8E0DD),
            onErrorContainer = Color(if (dark) 0xFFFFD9D1 else 0xFF6B201B),
            outline = lerp(card, text, .46f),
            outlineVariant = lerp(card, text, .18f),
            surfaceBright = higher,
            surfaceDim = page,
            surfaceContainerLowest = page,
            surfaceContainerLow = card,
            surfaceContainer = raised,
            surfaceContainerHigh = higher,
            surfaceContainerHighest = highest,
        )
    }
}

internal enum class ThemePalette(
    val id: String,
    val title: String,
    private val light: PaletteColors,
    private val dark: PaletteColors,
) {
    CINNABAR("cinnabar", "朱砂",
        PaletteColors(0xFFF6EEE7, 0xFFFFFAF4, 0xFF2D201C, 0xFF6D4F44, 0xFFA23826, 0xFFFFFAF5),
        PaletteColors(0xFF1C1412, 0xFF2A1E1A, 0xFFF8E9E0, 0xFFD3B5A8, 0xFFFFAD91, 0xFF401A10)),
    PAPER("paper", "暖纸",
        PaletteColors(0xFFF2EEE4, 0xFFFFFCF6, 0xFF282519, 0xFF655D48, 0xFF514A32, 0xFFFFFCF4),
        PaletteColors(0xFF1B1913, 0xFF28251C, 0xFFF5EDDA, 0xFFCFBFA0, 0xFFE7CF91, 0xFF302713)),
    SOOT("soot", "石墨",
        PaletteColors(0xFFEFEFED, 0xFFFCFCFB, 0xFF232323, 0xFF585854, 0xFF303030, 0xFFFFFFFF),
        PaletteColors(0xFF141413, 0xFF20201F, 0xFFF1F1ED, 0xFFC1C1BC, 0xFFE0E0DA, 0xFF242423)),
    MADDER("madder", "绛莓",
        PaletteColors(0xFFF8EDEF, 0xFFFFF8FA, 0xFF321C24, 0xFF72505D, 0xFF903552, 0xFFFFF8FA),
        PaletteColors(0xFF1E1419, 0xFF2E1D25, 0xFFF8E7ED, 0xFFD8B4C1, 0xFFF4A6C2, 0xFF42172A)),
    MAUVE("mauve", "藕紫",
        PaletteColors(0xFFF4EDF4, 0xFFFFF9FE, 0xFF302331, 0xFF6A526B, 0xFF74476F, 0xFFFFF9FE),
        PaletteColors(0xFF1A151C, 0xFF2A202C, 0xFFF6E9F6, 0xFFD1B7D0, 0xFFE1AFE3, 0xFF381A3A)),
    FOREST("forest", "苔绿",
        PaletteColors(0xFFEBF0E7, 0xFFF8FCF4, 0xFF202D22, 0xFF4F6251, 0xFF345A41, 0xFFF7FFF7),
        PaletteColors(0xFF131A15, 0xFF1F2C23, 0xFFE8F3E8, 0xFFB5CBB8, 0xFFACD6AF, 0xFF183621)),
    OCEAN("ocean", "深海",
        PaletteColors(0xFFEAF1F3, 0xFFF6FBFC, 0xFF182D34, 0xFF49626B, 0xFF225B6B, 0xFFF6FCFD),
        PaletteColors(0xFF121B1F, 0xFF1C2B31, 0xFFE5F2F5, 0xFFB2CAD1, 0xFF98D4E4, 0xFF12333D)),
    AMBER("amber", "琥珀",
        PaletteColors(0xFFF8EFE0, 0xFFFFFAEF, 0xFF332514, 0xFF6F5539, 0xFF825014, 0xFFFFFAEC),
        PaletteColors(0xFF1D1711, 0xFF2C2318, 0xFFF9EED7, 0xFFD8BF97, 0xFFF2C37C, 0xFF3B260E));

    private val lightScheme = light.scheme(false)
    private val darkScheme = dark.scheme(true)

    fun scheme(dark: Boolean): ColorScheme = if (dark) darkScheme else lightScheme
}

private val RevxShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
internal fun CarWithinTheme(appearance: Appearance, dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = appearance.palette.scheme(dark),
        typography = RevxTypography,
        shapes = RevxShapes,
        content = content,
    )
}
