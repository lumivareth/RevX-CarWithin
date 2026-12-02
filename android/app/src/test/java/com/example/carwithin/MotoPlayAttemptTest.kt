package com.example.carwithin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotoPlayAttemptTest {
    @Test fun summaryRetainsOrderedMilestonesAndTheLatestResultForEachStage() {
        val attempt = MotoPlayAttempt("1234abcd", 100)
        attempt.step(100, "扫码", "打开相机", MotoPlayAttempt.Outcome.RUNNING)
        attempt.step(160, "热点关联", "onAvailable", MotoPlayAttempt.Outcome.RUNNING)
        attempt.step(200, "IPv4 选路", "没有 IPv4", MotoPlayAttempt.Outcome.RUNNING)
        attempt.step(265, "IPv4 选路", "候选地址不在本地子网", MotoPlayAttempt.Outcome.FAILED)

        val summary = attempt.summary()
        assertTrue(summary.startsWith("连接编号 1234abcd · 失败"))
        assertTrue(summary.indexOf("+0ms 扫码") in 1 until summary.indexOf("+60ms 热点关联"))
        assertTrue(summary.contains("+165ms IPv4 选路 · 候选地址不在本地子网"))
        assertFalse(summary.contains("没有 IPv4"))
    }
}
