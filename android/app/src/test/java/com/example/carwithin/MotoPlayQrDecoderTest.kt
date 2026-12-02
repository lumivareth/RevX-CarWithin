package com.example.carwithin

import com.google.zxing.BarcodeFormat
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotoPlayQrDecoderTest {
    private val pairingCode = "WIFI:T:WPA;S:CFMOTO-TEST;P:sample-password;;"

    @Test fun decodesClearAndInvertedPairingCodesWithinOneFrame() {
        val decoder = MotoPlayQrDecoder()
        assertEquals(pairingCode, decoder.decode(frame(pairingCode, 24, 230))?.text)
        assertEquals(pairingCode, decoder.decode(frame(pairingCode, 230, 24))?.text)
    }

    @Test fun recoversPairingCodeWithLowContrastAndSmoothGlare() {
        val preview = frame(pairingCode, 104, 120, glare = 12)
        val previousDecoder = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE), null, null, 2)
            .createDecoder(emptyMap<DecodeHintType, Any>())
        assertNull(previousDecoder.decode(preview))
        assertNull(previousDecoder.decode(preview))
        assertEquals(pairingCode, MotoPlayQrDecoder().decode(preview)?.text)
    }

    @Test fun keepsScanningAfterAnUnrelatedCode() {
        val decoder = MotoPlayQrDecoder()
        assertNull(decoder.decode(frame("https://example.test/", 24, 230)))
        assertEquals(pairingCode, decoder.decode(frame(pairingCode, 24, 230))?.text)
    }

    @Test fun recoversOverexposedNightDashboardCodeSurroundedByPitchBlack() {
        var capturedStats: FrameLuminanceStats? = null
        var matchedStage: String? = null
        val decoder = MotoPlayQrDecoder(
            onFrameStats = { capturedStats = it },
            onDecodedStage = { matchedStage = it },
        )
        val preview = nightDashboardFrame(
            text = pairingCode,
            frameW = 640,
            frameH = 640,
            qrSide = 220,
            offsetX = 210,
            offsetY = 210,
            dark = 206,
            light = 248,
            surround = 8,
        )
        val result = decoder.decode(preview)
        assertEquals(pairingCode, result?.text)
        assertNotNull(capturedStats)
        assertTrue(capturedStats!!.isNightBacklit)
        assertNotNull(matchedStage)
    }

    @Test fun recoversInvertedNightDashboardCodeSurroundedByPitchBlack() {
        val decoder = MotoPlayQrDecoder()
        val preview = nightDashboardFrame(
            text = pairingCode,
            frameW = 640,
            frameH = 640,
            qrSide = 220,
            offsetX = 260,
            offsetY = 180,
            dark = 246,
            light = 198,
            surround = 8,
        )
        assertEquals(pairingCode, decoder.decode(preview)?.text)
    }

    @Test fun recoversCodeUnderStrongDiagonalGlareAcrossScreen() {
        val preview = frame(pairingCode, 35, 75, glare = 120)
        assertEquals(pairingCode, MotoPlayQrDecoder().decode(preview)?.text)
    }

    @Test fun recoversHighResMoireNoisyScreenCode() {
        val side = 600
        val code = QRCodeWriter().encode(pairingCode, BarcodeFormat.QR_CODE, side, side)
        val pixels = ByteArray(side * side) { index ->
            val x = index % side
            val y = index / side
            val moire = if (((x + y * 2) % 4) < 2) 14 else -14
            val base = if (code[x, y]) 168 else 224
            (base + moire).coerceIn(0, 255).toByte()
        }
        val source = PlanarYUVLuminanceSource(pixels, side, side, 0, 0, side, side, false)
        assertEquals(pairingCode, MotoPlayQrDecoder().decode(source)?.text)
    }

    private fun frame(text: String, dark: Int, light: Int, glare: Int = 0): PlanarYUVLuminanceSource {
        val side = 232
        val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, side, side)
        val pixels = ByteArray(side * side) { index ->
            val x = index % side
            val y = index / side
            val offset = (x + y) * glare / (2 * side)
            ((if (code[x, y]) dark else light) + offset).coerceIn(0, 255).toByte()
        }
        return PlanarYUVLuminanceSource(pixels, side, side, 0, 0, side, side, false)
    }

    private fun nightDashboardFrame(
        text: String,
        frameW: Int,
        frameH: Int,
        qrSide: Int,
        offsetX: Int,
        offsetY: Int,
        dark: Int,
        light: Int,
        surround: Int,
    ): PlanarYUVLuminanceSource {
        val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, qrSide, qrSide)
        val pixels = ByteArray(frameW * frameH) { index ->
            val x = index % frameW
            val y = index / frameW
            val qx = x - offsetX
            val qy = y - offsetY
            val value = if (qx in 0 until qrSide && qy in 0 until qrSide) {
                if (code[qx, qy]) dark else light
            } else {
                surround + ((x + y) and 3)
            }
            value.coerceIn(0, 255).toByte()
        }
        return PlanarYUVLuminanceSource(pixels, frameW, frameH, 0, 0, frameW, frameH, false)
    }
}
