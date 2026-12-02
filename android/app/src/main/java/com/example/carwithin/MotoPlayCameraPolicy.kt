package com.example.carwithin

import kotlin.math.abs
import kotlin.math.roundToInt

internal data class CameraAreaRect(val left: Int, val top: Int, val right: Int, val bottom: Int)

internal enum class ExposureMode(val label: String) {
    SMART("智能防过曝"),
    NIGHT_LOCK("夜间强降曝"),
    STANDARD("标准测光"),
    ;

    fun next(): ExposureMode = when (this) {
        SMART -> NIGHT_LOCK
        NIGHT_LOCK -> STANDARD
        STANDARD -> SMART
    }
}

internal enum class ZoomPreset(val ratio: Double, val label: String) {
    X1(1.0, "1x"),
    X1_5(1.5, "1.5x"),
    X2(2.0, "2x"),
    ;

    fun next(): ZoomPreset = when (this) {
        X1 -> X1_5
        X1_5 -> X2
        X2 -> X1
    }
}

internal data class FrameLuminanceStats(
    val overallMean: Int,
    val centerMean: Int,
    val centerP95: Int,
    val centerBrightRatio: Float,
    val darkSurroundRatio: Float,
) {
    val isNightBacklit: Boolean
        get() = darkSurroundRatio >= 0.35f && (centerP95 >= 210 || centerBrightRatio >= 0.12f)

    val isOverexposed: Boolean
        get() = centerBrightRatio >= 0.25f || (centerP95 >= 242 && centerMean >= 150)
}

internal object MotoPlayCameraPolicy {
    private val smartNormalLadder = floatArrayOf(0f, -1.5f, -2.8f, 0.8f)
    private val smartBacklitLadder = floatArrayOf(-1.6f, -2.6f, -3.5f, -0.8f)

    fun centerMeteringRect(): CameraAreaRect = CameraAreaRect(-260, -260, 260, 260)

    fun tapToCameraRect(
        tapX: Float,
        tapY: Float,
        viewWidth: Int,
        viewHeight: Int,
        sensorRotationDegrees: Int,
        halfSize: Int = 220,
    ): CameraAreaRect {
        if (viewWidth <= 0 || viewHeight <= 0) return centerMeteringRect()
        val nx = (tapX / viewWidth).coerceIn(0f, 1f)
        val ny = (tapY / viewHeight).coerceIn(0f, 1f)
        val rotation = ((sensorRotationDegrees % 360) + 360) % 360
        val (cx, cy) = when (rotation) {
            90 -> ((ny * 2000f) - 1000f).toInt() to (((1f - nx) * 2000f) - 1000f).toInt()
            180 -> (((1f - nx) * 2000f) - 1000f).toInt() to (((1f - ny) * 2000f) - 1000f).toInt()
            270 -> (((1f - ny) * 2000f) - 1000f).toInt() to ((nx * 2000f) - 1000f).toInt()
            else -> ((nx * 2000f) - 1000f).toInt() to ((ny * 2000f) - 1000f).toInt()
        }
        val clampedHalf = halfSize.coerceIn(50, 500)
        val left = (cx - clampedHalf).coerceIn(-1000, 1000 - 2 * clampedHalf)
        val top = (cy - clampedHalf).coerceIn(-1000, 1000 - 2 * clampedHalf)
        return CameraAreaRect(left, top, left + 2 * clampedHalf, top + 2 * clampedHalf)
    }

    fun targetEvForStep(mode: ExposureMode, bracketStep: Int, stats: FrameLuminanceStats?): Float = when (mode) {
        ExposureMode.STANDARD -> 0f
        ExposureMode.NIGHT_LOCK -> -2.5f
        ExposureMode.SMART -> {
            val ladder = if (stats?.isNightBacklit == true || stats?.isOverexposed == true) {
                smartBacklitLadder
            } else {
                smartNormalLadder
            }
            ladder[Math.floorMod(bracketStep, ladder.size)]
        }
    }

    fun evToCompensationIndex(targetEv: Float, minIndex: Int, maxIndex: Int, evStep: Float): Int {
        if (evStep <= 0f || minIndex >= maxIndex) return 0
        return (targetEv / evStep).roundToInt().coerceIn(minIndex, maxIndex)
    }

    fun zoomRatioToIndex(targetRatio: Double, zoomRatiosPercent: List<Int>): Int {
        if (zoomRatiosPercent.isEmpty()) return 0
        val targetPercent = targetRatio * 100.0
        var bestIndex = 0
        var bestDiff = Double.MAX_VALUE
        for (i in zoomRatiosPercent.indices) {
            val diff = abs(zoomRatiosPercent[i] - targetPercent)
            if (diff < bestDiff) {
                bestDiff = diff
                bestIndex = i
            }
        }
        return bestIndex
    }
}
