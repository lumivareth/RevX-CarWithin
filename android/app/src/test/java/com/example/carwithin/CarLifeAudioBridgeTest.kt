package com.example.carwithin

import android.media.AudioDeviceInfo
import com.example.carwithin.vendor.carlife.CarLifeLink
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class CarLifeAudioBridgeTest {
    @Test
    fun resolveSpecUsesDefaultsAndMapsStandardAndAndroidEncodings() {
        assertEquals(CarLifeAudioSpec(44_100, 2, 16), CarLifeAudioConfig.resolveSpec(0, 0, 0, tts = false))
        assertEquals(CarLifeAudioSpec(16_000, 1, 16), CarLifeAudioConfig.resolveSpec(0, 0, 0, tts = true))
        assertEquals(CarLifeAudioSpec(48_000, 2, 16), CarLifeAudioConfig.resolveSpec(48_000, 2, 16, tts = false))
        assertEquals(CarLifeAudioSpec(44_100, 2, 16), CarLifeAudioConfig.resolveSpec(44_100, 12, 2, tts = false))
        assertEquals(CarLifeAudioSpec(22_050, 1, 8), CarLifeAudioConfig.resolveSpec(22_050, 4, 3, tts = true))
        assertEquals(CarLifeAudioSpec(16_000, 1, 16), CarLifeAudioConfig.resolveSpec(500, 99, 99, tts = true))
    }

    @Test
    fun formatDeviceNameAndBluetoothDeviceTypeFilterWorkAsExpected() {
        assertEquals("SENA 50S", CarLifeAudioConfig.formatDeviceName("  SENA 50S  "))
        assertEquals("蓝牙音频设备", CarLifeAudioConfig.formatDeviceName("   "))
        assertEquals("蓝牙音频设备", CarLifeAudioConfig.formatDeviceName(null))
        assertTrue(CarLifeAudioConfig.isBluetoothMediaDeviceType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertFalse(CarLifeAudioConfig.isBluetoothMediaDeviceType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
    }

    @Test
    fun parseAudioInitExtractsSampleRateChannelsAndFormat() {
        val payload = protobufInts(48_000, 2, 16)
        assertArrayEquals(intArrayOf(48_000, 2, 16), CarLifeLink.parseAudioInit(payload))
    }

    @Test
    fun shouldJournalCarLifeLogFiltersKeyAudioAndBackgroundDiagnostics() {
        assertTrue(CarLifeAudioConfig.shouldJournalCarLifeLog("MEDIA_INIT 44100Hz ch=2 fmt=16"))
        assertTrue(CarLifeAudioConfig.shouldJournalCarLifeLog("TTS 首包 PCM 字节=1024 加密=false"))
        assertTrue(CarLifeAudioConfig.shouldJournalCarLifeLog("收到未处理音频消息 MEDIA 0x30009 len=4"))
        assertTrue(CarLifeAudioConfig.shouldJournalCarLifeLog("收到 CarLife 转入后台通知，已立即请求恢复出画"))
        assertTrue(CarLifeAudioConfig.shouldJournalCarLifeLog("解密失败，按明文处理：MEDIA_INIT"))
        assertTrue(CarLifeAudioConfig.shouldJournalCarLifeLog("通道结束：手机端关闭了MEDIA通道"))
        assertTrue(CarLifeAudioConfig.shouldJournalCarLifeLog("请求 CarLife 前台出画失败：timeout"))
        assertFalse(CarLifeAudioConfig.shouldJournalCarLifeLog("TX CMD 0x18025 body=0 加密=true"))
        assertFalse(CarLifeAudioConfig.shouldJournalCarLifeLog("← CMD 65538 (MD_VERSION) 长度=2"))
    }

    @Test
    fun usesFloatPcmSelects16BitStreamsOnly() {
        assertTrue(CarLifeAudioConfig.usesFloatPcm(CarLifeAudioSpec(44_100, 2, 16)))
        assertFalse(CarLifeAudioConfig.usesFloatPcm(CarLifeAudioSpec(22_050, 1, 8)))
    }

    @Test
    fun pcm16LeToFloatConvertsSamplesAndIgnoresTrailingOddByte() {
        val pcm = byteArrayOf(
            0x00, 0x00,
            0xFF.toByte(), 0x7F,
            0x00, 0x80.toByte(),
            0xFF.toByte(), 0xFF.toByte(),
            0x12,
        )
        val floats = CarLifeAudioConfig.pcm16LeToFloat(pcm)
        assertEquals(4, floats.size)
        assertEquals(0f, floats[0], 1e-6f)
        assertEquals(32767f / 32768f, floats[1], 1e-6f)
        assertEquals(-1f, floats[2], 1e-6f)
        assertEquals(-1f / 32768f, floats[3], 1e-6f)
        assertEquals(0, CarLifeAudioConfig.pcm16LeToFloat(byteArrayOf(0x01)).size)
    }

    @Test
    fun computeTrackBufferBytesMeetsMinimumDurationAndAlignment() {
        val mediaSpec = CarLifeAudioSpec(44_100, 2, 16)
        val mediaBytes = CarLifeAudioConfig.computeTrackBufferBytes(mediaSpec, minBufferBytes = 2048, tts = false)
        assertEquals(0, mediaBytes % 8)
        assertTrue(mediaBytes >= ((44_100L * 8 * 320) / 1000L).toInt())

        val largeMin = CarLifeAudioConfig.computeTrackBufferBytes(mediaSpec, minBufferBytes = 40_000, tts = false)
        assertEquals(160_000, largeMin)
        assertEquals(0, largeMin % 8)

        val ttsSpec = CarLifeAudioSpec(16_000, 1, 16)
        val ttsBytes = CarLifeAudioConfig.computeTrackBufferBytes(ttsSpec, minBufferBytes = 512, tts = true)
        assertEquals(0, ttsBytes % 4)
        assertTrue(ttsBytes >= ((16_000L * 4 * 240) / 1000L).toInt())

        val pcm8Spec = CarLifeAudioSpec(22_050, 1, 8)
        val pcm8Bytes = CarLifeAudioConfig.computeTrackBufferBytes(pcm8Spec, minBufferBytes = -1, tts = true)
        assertTrue(pcm8Bytes >= ((22_050L * 1 * 240) / 1000L).toInt())
    }

    @Test
    fun computePreRollSamplesMatchesTargetWindowAndCapsAtHalfBuffer() {
        val mediaSpec = CarLifeAudioSpec(44_100, 2, 16)
        val normalBuffer = CarLifeAudioConfig.computeTrackBufferBytes(mediaSpec, minBufferBytes = 7072, tts = false)
        val mediaPreRoll = CarLifeAudioConfig.computePreRollSamples(mediaSpec, normalBuffer, tts = false)
        assertEquals(0, mediaPreRoll % 2)
        val expectedMedia = ((44_100L * 2 * 120) / 1000L).toInt()
        assertEquals(expectedMedia - (expectedMedia % 2), mediaPreRoll)

        val cappedMedia = CarLifeAudioConfig.computePreRollSamples(mediaSpec, bufferBytes = 8_000, tts = false)
        assertEquals(1_000, cappedMedia)

        val ttsSpec = CarLifeAudioSpec(16_000, 1, 16)
        val ttsBuffer = CarLifeAudioConfig.computeTrackBufferBytes(ttsSpec, minBufferBytes = 2048, tts = true)
        assertEquals(((16_000L * 1 * 80) / 1000L).toInt(), CarLifeAudioConfig.computePreRollSamples(ttsSpec, ttsBuffer, tts = true))
    }

    @Test
    fun shouldResetStreamForSpecSkipsIdenticalSpecWhilePlaying() {
        val spec = CarLifeAudioSpec(44_100, 2, 16)
        assertFalse(CarLifeAudioConfig.shouldResetStreamForSpec(playing = true, currentSpec = spec, nextSpec = spec))
        assertTrue(CarLifeAudioConfig.shouldResetStreamForSpec(playing = false, currentSpec = spec, nextSpec = spec))
        assertTrue(
            CarLifeAudioConfig.shouldResetStreamForSpec(
                playing = true,
                currentSpec = spec,
                nextSpec = CarLifeAudioSpec(48_000, 2, 16),
            ),
        )
    }

    private fun protobufInts(field1: Int, field2: Int, field3: Int): ByteArray {
        val out = ByteArrayOutputStream()
        writeVarint(out, (1 shl 3) or 0)
        writeVarint(out, field1)
        writeVarint(out, (2 shl 3) or 0)
        writeVarint(out, field2)
        writeVarint(out, (3 shl 3) or 0)
        writeVarint(out, field3)
        return out.toByteArray()
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Int) {
        var remaining = value
        while ((remaining and 0x7F.inv()) != 0) {
            out.write((remaining and 0x7F) or 0x80)
            remaining = remaining ushr 7
        }
        out.write(remaining)
    }
}
