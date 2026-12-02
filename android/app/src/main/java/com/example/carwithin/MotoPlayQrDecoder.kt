package com.example.carwithin

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.Result
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.journeyapps.barcodescanner.Decoder

internal class MotoPlayQrDecoder(
    hints: Map<DecodeHintType, *> = emptyMap<DecodeHintType, Any>(),
    private val onFrameStats: ((FrameLuminanceStats) -> Unit)? = null,
    private val onDecodedStage: ((String) -> Unit)? = null,
) : Decoder(MultiFormatReader().apply {
    setHints(hints + mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
    ))
}) {
    override fun decode(source: LuminanceSource): Result? {
        if (source.width <= 0 || source.height <= 0) return null
        val stats = analyzeLuminance(source)
        onFrameStats?.invoke(stats)

        decodeCandidate(source, "raw")?.let { return it }

        val downscaled = if (minOf(source.width, source.height) >= 480) {
            downscale2x(source)?.also { ds ->
                decodeCandidate(ds, "downscale2x")?.let { return it }
            }
        } else {
            null
        }

        val work = downscaled ?: source
        decodeBrightRegionRoi(work)?.let { return it }

        stretchHighLuminance(work)?.let { recovered ->
            decodeCandidate(recovered, "highlight-recover")?.let { return it }
        }

        normalizeLocalContrast(work)?.let { localized ->
            decodeCandidate(localized, "local-tile")?.let { return it }
        }

        stretchGlobalContrast(work)?.let { stretched ->
            decodeCandidate(stretched, "global-stretch")?.let { return it }
        }

        return null
    }

    private fun decodeCandidate(source: LuminanceSource, stage: String): Result? {
        val inverted = source.invert()
        val result = decode(BinaryBitmap(HybridBinarizer(source)))
            ?: decode(BinaryBitmap(HybridBinarizer(inverted)))
            ?: decode(BinaryBitmap(GlobalHistogramBinarizer(source)))
            ?: decode(BinaryBitmap(GlobalHistogramBinarizer(inverted)))
            ?: return null
        val valid = result.takeUnless { MotoPlayCode.parse(it.text) == MotoPlayCode.Unrecognized }
        if (valid != null) onDecodedStage?.invoke(stage)
        return valid
    }

    internal fun analyzeLuminance(source: LuminanceSource): FrameLuminanceStats {
        val w = source.width
        val h = source.height
        val matrix = source.matrix
        val step = (minOf(w, h) / 64).coerceAtLeast(1)
        val cx0 = w / 4
        val cx1 = w - cx0
        val cy0 = h / 4
        val cy1 = h - cy0
        var overallSum = 0L
        var overallCount = 0
        var centerSum = 0L
        var centerCount = 0
        var centerBrightCount = 0
        var outerCount = 0
        var outerDarkCount = 0
        val centerHist = IntArray(256)

        var y = 0
        while (y < h) {
            val rowOffset = y * w
            val inCenterY = y in cy0 until cy1
            var x = 0
            while (x < w) {
                val luma = matrix[rowOffset + x].toInt() and 255
                overallSum += luma
                overallCount++
                if (inCenterY && x in cx0 until cx1) {
                    centerSum += luma
                    centerCount++
                    centerHist[luma]++
                    if (luma >= 235) centerBrightCount++
                } else {
                    outerCount++
                    if (luma <= 55) outerDarkCount++
                }
                x += step
            }
            y += step
        }

        val overallMean = if (overallCount > 0) (overallSum / overallCount).toInt() else 0
        val centerMean = if (centerCount > 0) (centerSum / centerCount).toInt() else overallMean
        var centerP95 = centerMean
        if (centerCount > 0) {
            val target = (centerCount * 95) / 100
            var acc = 0
            for (v in 0..255) {
                acc += centerHist[v]
                if (acc >= target) {
                    centerP95 = v
                    break
                }
            }
        }
        val centerBrightRatio = if (centerCount > 0) centerBrightCount.toFloat() / centerCount else 0f
        val darkSurroundRatio = if (outerCount > 0) outerDarkCount.toFloat() / outerCount else 0f
        return FrameLuminanceStats(
            overallMean = overallMean,
            centerMean = centerMean,
            centerP95 = centerP95,
            centerBrightRatio = centerBrightRatio,
            darkSurroundRatio = darkSurroundRatio,
        )
    }

    private fun downscale2x(source: LuminanceSource): LuminanceSource? {
        val w = source.width
        val h = source.height
        val nw = w / 2
        val nh = h / 2
        if (nw < 120 || nh < 120) return null
        val matrix = source.matrix
        val out = ByteArray(nw * nh)
        for (ny in 0 until nh) {
            val sy = ny * 2
            val r0 = sy * w
            val r1 = (sy + 1) * w
            val outRow = ny * nw
            for (nx in 0 until nw) {
                val sx = nx * 2
                val sum = (matrix[r0 + sx].toInt() and 255) +
                    (matrix[r0 + sx + 1].toInt() and 255) +
                    (matrix[r1 + sx].toInt() and 255) +
                    (matrix[r1 + sx + 1].toInt() and 255)
                out[outRow + nx] = ((sum + 2) shr 2).toByte()
            }
        }
        return PlanarYUVLuminanceSource(out, nw, nh, 0, 0, nw, nh, false)
    }

    private fun decodeBrightRegionRoi(source: LuminanceSource): Result? {
        val w = source.width
        val h = source.height
        val matrix = source.matrix
        val pixelCount = w * h
        val sampleStep = (pixelCount / 16_384).coerceAtLeast(1)
        val globalHist = IntArray(256)
        var samples = 0
        for (i in 0 until pixelCount step sampleStep) {
            globalHist[matrix[i].toInt() and 255]++
            samples++
        }
        if (samples == 0) return null
        val target85 = (samples * 85) / 100
        var acc = 0
        var p85 = 255
        for (v in 0..255) {
            acc += globalHist[v]
            if (acc >= target85) {
                p85 = v
                break
            }
        }
        val brightCut = maxOf(80, p85 - 24)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        var totalGrid = 0
        var brightGrid = 0
        var y = 0
        while (y < h) {
            val rowOffset = y * w
            var x = 0
            while (x < w) {
                totalGrid++
                if ((matrix[rowOffset + x].toInt() and 255) >= brightCut) {
                    brightGrid++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                x += 4
            }
            y += 4
        }
        val brightRatio = if (totalGrid > 0) brightGrid.toFloat() / totalGrid else 0f
        val hasBrightIsland = brightRatio in 0.03f..0.78f && (maxX - minX) >= 64 && (maxY - minY) >= 64
        val x0: Int
        val y0: Int
        val x1: Int
        val y1: Int
        if (hasBrightIsland) {
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            val padX = maxOf(8, bw * 12 / 100)
            val padY = maxOf(8, bh * 12 / 100)
            x0 = (minX - padX).coerceAtLeast(0)
            y0 = (minY - padY).coerceAtLeast(0)
            x1 = (maxX + 1 + padX).coerceAtMost(w)
            y1 = (maxY + 1 + padY).coerceAtMost(h)
        } else if (w >= 160 && h >= 160) {
            val marginX = w / 5
            val marginY = h / 5
            x0 = marginX
            y0 = marginY
            x1 = w - marginX
            y1 = h - marginY
        } else {
            return null
        }

        val cw = x1 - x0
        val ch = y1 - y0
        if (cw < 64 || ch < 64) return null
        val roiHist = IntArray(256)
        val roiPixels = cw * ch
        val roiStep = (roiPixels / 16_384).coerceAtLeast(1)
        var roiSamples = 0
        var idx = 0
        for (ry in y0 until y1) {
            val rowOffset = ry * w + x0
            for (rx in 0 until cw) {
                if (idx % roiStep == 0) {
                    roiHist[matrix[rowOffset + rx].toInt() and 255]++
                    roiSamples++
                }
                idx++
            }
        }
        if (roiSamples == 0) return null
        val (low, high) = percentileBounds(roiHist, roiSamples, 2, 98)
        if (high - low < 4) return null

        val span = high - low
        val linearLut = ByteArray(256) { v -> ((v - low).coerceIn(0, span) * 255 / span).toByte() }
        val linearPixels = ByteArray(cw * ch)
        for (ry in 0 until ch) {
            val srcRow = (y0 + ry) * w + x0
            val dstRow = ry * cw
            for (rx in 0 until cw) {
                linearPixels[dstRow + rx] = linearLut[matrix[srcRow + rx].toInt() and 255]
            }
        }
        val linearSource = PlanarYUVLuminanceSource(linearPixels, cw, ch, 0, 0, cw, ch, false)
        decodeCandidate(linearSource, "bright-roi")?.let { return it }

        if (hasBrightIsland && high >= 210) {
            val gammaLut = ByteArray(256) { v ->
                val t = (v - low).coerceIn(0, span).toFloat() / span
                (t * t * 255f).toInt().coerceIn(0, 255).toByte()
            }
            val gammaPixels = ByteArray(cw * ch)
            for (ry in 0 until ch) {
                val srcRow = (y0 + ry) * w + x0
                val dstRow = ry * cw
                for (rx in 0 until cw) {
                    gammaPixels[dstRow + rx] = gammaLut[matrix[srcRow + rx].toInt() and 255]
                }
            }
            val gammaSource = PlanarYUVLuminanceSource(gammaPixels, cw, ch, 0, 0, cw, ch, false)
            decodeCandidate(gammaSource, "bright-roi-gamma")?.let { return it }
        }
        return null
    }

    private fun stretchHighLuminance(source: LuminanceSource): LuminanceSource? {
        val w = source.width
        val h = source.height
        val matrix = source.matrix
        val pixelCount = w * h
        val sampleStep = (pixelCount / 16_384).coerceAtLeast(1)
        val hist = IntArray(256)
        var totalSamples = 0
        var brightSamples = 0
        for (i in 0 until pixelCount step sampleStep) {
            val v = matrix[i].toInt() and 255
            totalSamples++
            if (v >= 120) {
                hist[v]++
                brightSamples++
            }
        }
        if (totalSamples == 0 || brightSamples * 100 < totalSamples * 3) return null
        val (bLow, bHigh) = percentileBounds(hist, brightSamples, 5, 98, minVal = 120)
        if (bHigh - bLow < 4) return null
        val span = bHigh - bLow
        val lut = ByteArray(256) { v ->
            val t = (v - bLow).coerceIn(0, span).toFloat() / span
            (t * t * 255f).toInt().coerceIn(0, 255).toByte()
        }
        val pixels = ByteArray(pixelCount) { lut[matrix[it].toInt() and 255] }
        return PlanarYUVLuminanceSource(pixels, w, h, 0, 0, w, h, false)
    }

    private fun normalizeLocalContrast(source: LuminanceSource): LuminanceSource? {
        val w = source.width
        val h = source.height
        if (w < 64 || h < 64) return null
        val grid = 8
        val tileW = (w + grid - 1) / grid
        val tileH = (h + grid - 1) / grid
        val tileMin = IntArray(grid * grid)
        val tileMax = IntArray(grid * grid)
        val matrix = source.matrix
        val hist = IntArray(256)
        var hasContrast = false

        for (ty in 0 until grid) {
            val py0 = ty * tileH
            val py1 = minOf(h, py0 + tileH)
            for (tx in 0 until grid) {
                val px0 = tx * tileW
                val px1 = minOf(w, px0 + tileW)
                hist.fill(0)
                var count = 0
                for (py in py0 until py1) {
                    val row = py * w
                    for (px in px0 until px1) {
                        hist[matrix[row + px].toInt() and 255]++
                        count++
                    }
                }
                val (low, high) = if (count > 0) percentileBounds(hist, count, 5, 95) else (0 to 0)
                val ti = ty * grid + tx
                tileMin[ti] = low
                tileMax[ti] = high
                if (high - low >= 10) hasContrast = true
            }
        }
        if (!hasContrast) return null

        val smoothMin = IntArray(grid * grid)
        val smoothMax = IntArray(grid * grid)
        for (ty in 0 until grid) {
            for (tx in 0 until grid) {
                var sumMin = 0
                var sumMax = 0
                var n = 0
                for (dy in -1..1) {
                    val ny = ty + dy
                    if (ny !in 0 until grid) continue
                    for (dx in -1..1) {
                        val nx = tx + dx
                        if (nx !in 0 until grid) continue
                        val ni = ny * grid + nx
                        sumMin += tileMin[ni]
                        sumMax += tileMax[ni]
                        n++
                    }
                }
                val ti = ty * grid + tx
                smoothMin[ti] = sumMin / n
                smoothMax[ti] = sumMax / n
            }
        }

        val out = ByteArray(w * h)
        for (y in 0 until h) {
            val fy = ((y + 0.5f) / tileH - 0.5f).coerceIn(0f, (grid - 1).toFloat())
            val y0 = fy.toInt()
            val y1 = minOf(grid - 1, y0 + 1)
            val wy = fy - y0
            val row = y * w
            for (x in 0 until w) {
                val fx = ((x + 0.5f) / tileW - 0.5f).coerceIn(0f, (grid - 1).toFloat())
                val x0 = fx.toInt()
                val x1 = minOf(grid - 1, x0 + 1)
                val wx = fx - x0
                val i00 = y0 * grid + x0
                val i10 = y0 * grid + x1
                val i01 = y1 * grid + x0
                val i11 = y1 * grid + x1
                val localMin = lerp2d(smoothMin[i00], smoothMin[i10], smoothMin[i01], smoothMin[i11], wx, wy)
                val localMax = lerp2d(smoothMax[i00], smoothMax[i10], smoothMax[i01], smoothMax[i11], wx, wy)
                val range = localMax - localMin
                out[row + x] = if (range < 10) {
                    128.toByte()
                } else {
                    val v = matrix[row + x].toInt() and 255
                    ((v - localMin).coerceIn(0, range) * 255 / range).toByte()
                }
            }
        }
        return PlanarYUVLuminanceSource(out, w, h, 0, 0, w, h, false)
    }

    private fun stretchGlobalContrast(source: LuminanceSource): LuminanceSource? {
        val w = source.width
        val h = source.height
        val matrix = source.matrix
        val pixelCount = w * h
        val sampleStep = (pixelCount / 16_384).coerceAtLeast(1)
        val histogram = IntArray(256)
        var samples = 0
        for (index in 0 until pixelCount step sampleStep) {
            histogram[matrix[index].toInt() and 255]++
            samples++
        }
        if (samples == 0) return null
        val (low, high) = percentileBounds(histogram, samples, 1, 99)
        if (high - low !in 6..210) return null
        val span = high - low
        val lookup = ByteArray(256) { ((it - low).coerceIn(0, span) * 255 / span).toByte() }
        val pixels = ByteArray(pixelCount) { lookup[matrix[it].toInt() and 255] }
        return PlanarYUVLuminanceSource(pixels, w, h, 0, 0, w, h, false)
    }

    private fun percentileBounds(
        hist: IntArray,
        total: Int,
        lowPct: Int,
        highPct: Int,
        minVal: Int = 0,
    ): Pair<Int, Int> {
        val lowTarget = (total * lowPct) / 100
        val highTarget = (total * (100 - highPct)) / 100
        var low = minVal
        var high = 255
        var count = 0
        while (low < high && count + hist[low] <= lowTarget) count += hist[low++]
        count = 0
        while (high > low && count + hist[high] <= highTarget) count += hist[high--]
        return low to high
    }

    private fun lerp2d(a00: Int, a10: Int, a01: Int, a11: Int, wx: Float, wy: Float): Int {
        val top = a00 + (a10 - a00) * wx
        val bottom = a01 + (a11 - a01) * wx
        return (top + (bottom - top) * wy).toInt()
    }
}
