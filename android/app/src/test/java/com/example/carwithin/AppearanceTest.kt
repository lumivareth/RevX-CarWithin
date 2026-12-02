package com.example.carwithin

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.example.carwithin.ui.theme.Appearance
import com.example.carwithin.ui.theme.ThemeMode
import com.example.carwithin.ui.theme.ThemePalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceTest {
    @Test
    fun savedChoicesRoundTripAndUnknownValuesFallBack() {
        ThemePalette.entries.forEach { palette ->
            ThemeMode.entries.forEach { mode ->
                assertEquals(Appearance(palette, mode), Appearance.restore(palette.id, mode.id))
            }
        }
        assertEquals(Appearance(), Appearance.restore(null, null))
        assertEquals(Appearance(), Appearance.restore("retired-palette", "retired-mode"))
    }

    @Test
    fun explicitModeOverridesSystemAppearance() {
        assertTrue(Appearance().isDark(true))
        assertEquals(false, Appearance().isDark(false))
        assertEquals(false, Appearance(mode = ThemeMode.LIGHT).isDark(true))
        assertTrue(Appearance(mode = ThemeMode.DARK).isDark(false))
    }

    @Test
    fun eachPaletteKeepsActionAndReadingColorsLegible() {
        ThemePalette.entries.forEach { palette ->
            listOf(false, true).forEach { dark ->
                val scheme = palette.scheme(dark)
                val pairs = listOf(
                    scheme.onBackground to scheme.background,
                    scheme.onSurface to scheme.surface,
                    scheme.onSurfaceVariant to scheme.surfaceContainer,
                    scheme.onPrimary to scheme.primary,
                    scheme.primary to scheme.surface,
                    scheme.onPrimaryContainer to scheme.primaryContainer,
                    scheme.onErrorContainer to scheme.errorContainer,
                    scheme.error to scheme.surface,
                )
                pairs.forEach { (foreground, background) ->
                    assertTrue("${palette.id} dark=$dark: $foreground on $background", contrast(foreground, background) >= 4.5f)
                }
            }
        }
    }

    private fun contrast(foreground: Color, background: Color): Float {
        val luminances = listOf(foreground.luminance(), background.luminance()).sorted()
        return (luminances[1] + 0.05f) / (luminances[0] + 0.05f)
    }
}
