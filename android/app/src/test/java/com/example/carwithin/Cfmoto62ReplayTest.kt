package com.example.carwithin

import java.io.ByteArrayInputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.util.HexFormat
import java.util.Properties
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Cfmoto62ReplayTest {
    private val fixture = Properties().apply {
        checkNotNull(Cfmoto62ReplayTest::class.java.getResourceAsStream("/cfmoto-62-bench.properties")).use {
            load(it)
        }
    }

    @Test fun hotspotPairingCodeCanBeRecognizedWhileTheRouteIsUnavailable() {
        val code = MotoPlayCode.parse(fixture.getProperty("syntheticPairingCode")) as MotoPlayCode.Hotspot
        assertEquals("CFMOTO-TEST", code.ssid)
        assertEquals(MotoPlayCode.Security.WPA2, code.security)

        val phone = InetAddress.getByName(fixture.getProperty("syntheticPhoneAddress")) as Inet4Address
        val instrument = InetAddress.getByName(fixture.getProperty("syntheticInstrumentAddress")) as Inet4Address
        val prefixLength = fixture.getProperty("syntheticPrefixLength").toInt()
        assertFalse(InstrumentWifiRoute.usable(phone, prefixLength, instrument))
    }

    @Test fun cfmotoSixInchMediaNegotiationMatchesTheRecoveredBenchExchange() {
        val request = TailingProtocol.readAuxiliary(ByteArrayInputStream(sampleBytes("captureRequest")))
        assertEquals(16, request.command())
        val capture = CfmotoCapture.read(request.payload())
        assertArrayEquals(sampleBytes("captureReply"), TailingProtocol.auxiliary(17, request.token(), capture.response()))

        val profile = capture.profile(InstrumentModel.CFMOTO_SIX.profile)
        assertEquals(fixture.getProperty("width").toInt(), profile.width())
        assertEquals(fixture.getProperty("height").toInt(), profile.height())
        assertEquals(fixture.getProperty("fps").toInt(), profile.fps())
        assertEquals(fixture.getProperty("bitrate").toInt(), profile.bitrate())
    }

    @Test fun frameRequestAndSyntheticAvcMatchTheBenchFraming() {
        val request = TailingProtocol.readAuxiliary(ByteArrayInputStream(sampleBytes("frameRequest")))
        assertEquals(114, request.command())
        assertEquals(0, request.token())
        assertEquals(0, request.payload().size)

        val frame = Avc.annexB(sampleBytes("syntheticAvc"))
        assertArrayEquals(byteArrayOf(0, 0, 0, 1), frame.copyOf(4))
        assertTrue(Avc.hasNal(frame, 7))
        assertTrue(Avc.hasNal(frame, 8))
        assertTrue(Avc.hasNal(frame, 5))
    }

    @Test fun carLifeFillsTheNegotiatedCanvasDuringBitmapFallback() {
        val request = TailingProtocol.readAuxiliary(ByteArrayInputStream(sampleBytes("captureRequest")))
        val preset = InstrumentModel.CFMOTO_SIX.profile
        val native = StreamProfile(preset.width(), preset.height(), preset.fps(), preset.bitrate(), preset.rotation(),
            StreamProfile.Scale.STRETCH, preset.codec(), preset.jpegQuality(), preset.transport())
        val profile = CfmotoCapture.read(request.payload()).profile(native)

        assertArrayEquals(floatArrayOf(0f, 0f, 1024f, 516f), profile.rect(848, 480), 0f)
    }

    private fun sampleBytes(key: String): ByteArray = HexFormat.of().parseHex(fixture.getProperty(key))
}
