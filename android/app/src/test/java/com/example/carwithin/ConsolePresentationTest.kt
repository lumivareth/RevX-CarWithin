package com.example.carwithin

import com.example.carwithin.ui.PrimaryActionKind
import com.example.carwithin.ui.consolePresentation
import com.example.carwithin.ui.modelSubtitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsolePresentationTest {
    @Test
    fun allInstrumentModelsIncludingCfmotoFiveAndSixHaveSubtitlesAndIdleActions() {
        val cfmotoModels = listOf(
            InstrumentModel.CFMOTO_FIVE,
            InstrumentModel.CFMOTO_SIX,
            InstrumentModel.CFMOTO_700,
            InstrumentModel.CFMOTO_800,
            InstrumentModel.CFMOTO_675,
        )
        assertTrue(InstrumentModel.entries.contains(InstrumentModel.CFMOTO_FIVE))
        assertTrue(InstrumentModel.entries.contains(InstrumentModel.CFMOTO_SIX))

        InstrumentModel.entries.forEach { model ->
            val subtitle = modelSubtitle(model)
            assertTrue(subtitle.contains("FPS"))
            val presentation = consolePresentation(ProjectionState(model = model))
            val expectedKind = when {
                model in cfmotoModels -> PrimaryActionKind.SCAN_MOTOPLAY
                model == InstrumentModel.SHOUQU -> PrimaryActionKind.CONNECT_HOTSPOT
                else -> PrimaryActionKind.SCAN_P2P
            }
            assertEquals(expectedKind, presentation.primaryKind)
            assertFalse(presentation.primaryStop)
            assertFalse(presentation.primaryBusy)
        }
    }

    @Test
    fun cfmotoFiveAndSixFollowTwoStepQrToProjectionAndSafePreviewFlow() {
        listOf(InstrumentModel.CFMOTO_FIVE, InstrumentModel.CFMOTO_SIX).forEach { model ->
            val idle = consolePresentation(ProjectionState(model = model))
            assertEquals(PrimaryActionKind.SCAN_MOTOPLAY, idle.primaryKind)
            assertEquals("扫描 MotoPlay 二维码", idle.primaryText)

            val connecting = consolePresentation(ProjectionState(model = model, connecting = true, connection = "正在连接热点"))
            assertEquals(PrimaryActionKind.CONNECTING, connecting.primaryKind)
            assertTrue(connecting.primaryBusy)
            assertTrue(connecting.busyLink)

            val ready = consolePresentation(ProjectionState(model = model, connected = true, connection = "仪表热点已连接"))
            assertEquals(PrimaryActionKind.START_CARLIFE, ready.primaryKind)
            assertEquals("启动 CarLife 全屏", ready.primaryText)
            assertTrue(ready.activeLink)

            val running = consolePresentation(
                ProjectionState(
                    model = model,
                    connected = true,
                    carLifeRunning = true,
                    outputRunning = true,
                    source = "CarLife 已连接",
                    output = "发送中 30 FPS",
                ),
            )
            assertEquals(PrimaryActionKind.OPEN_PREVIEW, running.primaryKind)
            assertEquals("打开手机横屏预览", running.primaryText)
            assertFalse(running.primaryStop)
            assertTrue(running.activeLink)
        }
    }

    @Test
    fun ninebotTailingAndZeehoUseP2pScanAndLocalCarLife() {
        listOf(
            InstrumentModel.NINEBOT_FIVE,
            InstrumentModel.NINEBOT_SEVEN,
            InstrumentModel.NINEBOT_JPEG,
            InstrumentModel.TAILING,
            InstrumentModel.ZEEHO,
        ).forEach { model ->
            val idle = consolePresentation(ProjectionState(model = model))
            assertEquals(PrimaryActionKind.SCAN_P2P, idle.primaryKind)

            val ready = consolePresentation(ProjectionState(model = model, connected = true))
            assertEquals(PrimaryActionKind.START_CARLIFE, ready.primaryKind)
            assertEquals("启动本机 CarLife", ready.primaryText)
        }
    }

    @Test
    fun mirrorAndTestPatternUseDedicatedStopPrimaryAction() {
        val mirror = consolePresentation(
            ProjectionState(model = InstrumentModel.CFMOTO_SIX, connected = true, screenRunning = true, outputRunning = true),
        )
        assertEquals(PrimaryActionKind.STOP_MIRROR, mirror.primaryKind)
        assertEquals("停止手机镜像", mirror.primaryText)
        assertTrue(mirror.primaryStop)

        val pattern = consolePresentation(
            ProjectionState(model = InstrumentModel.CFMOTO_FIVE, connected = true, testPattern = true, outputRunning = true),
        )
        assertEquals(PrimaryActionKind.STOP_TEST_PATTERN, pattern.primaryKind)
        assertEquals("停止动态测试图", pattern.primaryText)
        assertTrue(pattern.primaryStop)
    }

    @Test
    fun bluetoothAudioStatusReflectsConnectionStateAndDeviceName() {
        val disconnected = consolePresentation(ProjectionState(bluetoothAudioConnected = false))
        assertFalse(disconnected.bluetoothAudioConnected)
        assertTrue(disconnected.bluetoothAudioStatus.contains("蓝牙音频未连接"))

        val connected = consolePresentation(
            ProjectionState(bluetoothAudioConnected = true, bluetoothAudioName = "Cardo Packtalk"),
        )
        assertTrue(connected.bluetoothAudioConnected)
        assertEquals("蓝牙音频已连接 · Cardo Packtalk", connected.bluetoothAudioStatus)
    }
}
