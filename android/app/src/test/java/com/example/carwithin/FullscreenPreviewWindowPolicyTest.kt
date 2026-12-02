package com.example.carwithin

import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FullscreenPreviewWindowPolicyTest {
    @Test
    fun requestedOrientationMatchesFullscreenAndPortraitMode() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            FullscreenPreviewWindowPolicy.requestedOrientation(fullscreen = false, portrait = false),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            FullscreenPreviewWindowPolicy.requestedOrientation(fullscreen = false, portrait = true),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            FullscreenPreviewWindowPolicy.requestedOrientation(fullscreen = true, portrait = false),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,
            FullscreenPreviewWindowPolicy.requestedOrientation(fullscreen = true, portrait = true),
        )
    }

    @Test
    fun shouldDisableWindowFocusOnlyDuringFullscreenPreview() {
        assertFalse(FullscreenPreviewWindowPolicy.shouldDisableWindowFocus(fullscreen = false))
        assertTrue(FullscreenPreviewWindowPolicy.shouldDisableWindowFocus(fullscreen = true))
    }
}
