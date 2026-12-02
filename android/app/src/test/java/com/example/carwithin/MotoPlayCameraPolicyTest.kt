package com.example.carwithin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotoPlayCameraPolicyTest {
    @Test fun cyclesExposureAndZoomPresets() {
        assertEquals(ExposureMode.NIGHT_LOCK, ExposureMode.SMART.next())
        assertEquals(ExposureMode.STANDARD, ExposureMode.NIGHT_LOCK.next())
        assertEquals(ExposureMode.SMART, ExposureMode.STANDARD.next())

        assertEquals(ZoomPreset.X1_5, ZoomPreset.X1.next())
        assertEquals(ZoomPreset.X2, ZoomPreset.X1_5.next())
        assertEquals(ZoomPreset.X1, ZoomPreset.X2.next())
    }

    @Test fun detectsNightBacklitAndOverexposedScenes() {
        val daylight = FrameLuminanceStats(
            overallMean = 128,
            centerMean = 132,
            centerP95 = 200,
            centerBrightRatio = 0.04f,
            darkSurroundRatio = 0.05f,
        )
        assertFalse(daylight.isNightBacklit)
        assertFalse(daylight.isOverexposed)

        val nightBacklit = FrameLuminanceStats(
            overallMean = 54,
            centerMean = 190,
            centerP95 = 248,
            centerBrightRatio = 0.30f,
            darkSurroundRatio = 0.65f,
        )
        assertTrue(nightBacklit.isNightBacklit)
        assertTrue(nightBacklit.isOverexposed)
    }

    @Test fun selectsTargetEvForSmartNightLockAndStandardModes() {
        val daylight = FrameLuminanceStats(128, 128, 190, 0.02f, 0.1f)
        val nightBacklit = FrameLuminanceStats(52, 185, 245, 0.28f, 0.7f)

        assertEquals(0f, MotoPlayCameraPolicy.targetEvForStep(ExposureMode.SMART, 0, daylight), 0.01f)
        assertEquals(-1.5f, MotoPlayCameraPolicy.targetEvForStep(ExposureMode.SMART, 1, daylight), 0.01f)

        assertEquals(-1.6f, MotoPlayCameraPolicy.targetEvForStep(ExposureMode.SMART, 0, nightBacklit), 0.01f)
        assertEquals(-2.6f, MotoPlayCameraPolicy.targetEvForStep(ExposureMode.SMART, 1, nightBacklit), 0.01f)
        assertEquals(-3.5f, MotoPlayCameraPolicy.targetEvForStep(ExposureMode.SMART, 2, nightBacklit), 0.01f)
        assertEquals(-0.8f, MotoPlayCameraPolicy.targetEvForStep(ExposureMode.SMART, 3, nightBacklit), 0.01f)

        assertEquals(-2.5f, MotoPlayCameraPolicy.targetEvForStep(ExposureMode.NIGHT_LOCK, 2, daylight), 0.01f)
        assertEquals(0f, MotoPlayCameraPolicy.targetEvForStep(ExposureMode.STANDARD, 2, nightBacklit), 0.01f)
    }

    @Test fun clampsExposureIndexAndPicksClosestZoomRatio() {
        assertEquals(-6, MotoPlayCameraPolicy.evToCompensationIndex(-3.0f, -12, 12, 0.5f))
        assertEquals(-12, MotoPlayCameraPolicy.evToCompensationIndex(-8.0f, -12, 12, 0.5f))
        assertEquals(0, MotoPlayCameraPolicy.evToCompensationIndex(-2.0f, -12, 12, 0f))

        val ratios = listOf(100, 120, 150, 200, 400)
        assertEquals(0, MotoPlayCameraPolicy.zoomRatioToIndex(1.0, ratios))
        assertEquals(2, MotoPlayCameraPolicy.zoomRatioToIndex(1.5, ratios))
        assertEquals(3, MotoPlayCameraPolicy.zoomRatioToIndex(2.0, ratios))
    }

    @Test fun mapsTapCoordinatesAcrossSensorRotationsWithinCameraBounds() {
        val centerPortrait = MotoPlayCameraPolicy.tapToCameraRect(500f, 1000f, 1000, 2000, 90, 200)
        assertEquals(CameraAreaRect(-200, -200, 200, 200), centerPortrait)

        val topLeftPortrait = MotoPlayCameraPolicy.tapToCameraRect(0f, 0f, 1000, 2000, 90, 200)
        assertEquals(CameraAreaRect(-1000, 600, -600, 1000), topLeftPortrait)

        val topLeftLandscape = MotoPlayCameraPolicy.tapToCameraRect(0f, 0f, 1000, 500, 0, 200)
        assertEquals(CameraAreaRect(-1000, -1000, -600, -600), topLeftLandscape)

        val bottomRightRotated = MotoPlayCameraPolicy.tapToCameraRect(1000f, 500f, 1000, 500, 180, 200)
        assertEquals(CameraAreaRect(-1000, -1000, -600, -600), bottomRightRotated)

        val fallback = MotoPlayCameraPolicy.tapToCameraRect(10f, 10f, 0, 0, 270, 200)
        assertEquals(MotoPlayCameraPolicy.centerMeteringRect(), fallback)
    }
}
