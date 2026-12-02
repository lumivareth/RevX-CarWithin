package com.example.carwithin

internal class CarLifeVideoRecovery(startedAt: Long, received: Long) {
    enum class Action { NONE, RESUME, RESUME_FROM_BACKGROUND, RECONNECT, STALLED }

    private var lastReceived = received
    private var lastProgressAt = startedAt
    private var backgroundFrameCount: Long? = null
    private var resumeAttempts = 0
    private var reconnectAttempts = 0
    private var nextResumeAt = startedAt
    private var nextReconnectAt = startedAt
    private var recovering = false
    private var reportedStall = false
    private var nextReportAt = startedAt + 5_000

    fun peerWentToBackground(received: Long) {
        backgroundFrameCount = received
    }

    fun shouldReport(now: Long): Boolean {
        if (now < nextReportAt) return false
        nextReportAt = now + 30_000
        return true
    }

    fun nextAction(
        now: Long, received: Long, linkClosed: Boolean, pictureReady: Boolean, watchSilentStall: Boolean = true,
    ): Action {
        if (received != lastReceived) {
            lastReceived = received
            lastProgressAt = now
            if (pictureReady) {
                recovering = false
                resetAttempts(now)
            }
        }
        val background = backgroundFrameCount == received
        val monitorStall = background || watchSilentStall || recovering
        if (linkClosed) {
            if (now < nextReconnectAt) return Action.NONE
            if (reconnectAttempts >= 3) return reportStall()
            recovering = true
            reconnectAttempts++
            reportedStall = false
            nextReconnectAt = now + reconnectBackoffMs(reconnectAttempts)
            return Action.RECONNECT
        }
        if (!pictureReady || !monitorStall || now < nextResumeAt) return Action.NONE
        if (!background && now - lastProgressAt < 5_000) return Action.NONE
        recovering = true
        resumeAttempts++
        nextResumeAt = now + resumeBackoffMs(background, resumeAttempts)
        return if (background) Action.RESUME_FROM_BACKGROUND else Action.RESUME
    }

    private fun resumeBackoffMs(background: Boolean, attempt: Int): Long {
        val schedule = if (background) BACKGROUND_RESUME_BACKOFF_MS else SILENT_RESUME_BACKOFF_MS
        return schedule[(attempt - 1).coerceIn(0, schedule.lastIndex)]
    }

    private fun reconnectBackoffMs(attempt: Int): Long =
        RECONNECT_BACKOFF_MS[(attempt - 1).coerceIn(0, RECONNECT_BACKOFF_MS.lastIndex)]

    private fun resetAttempts(now: Long) {
        resumeAttempts = 0
        reconnectAttempts = 0
        lastProgressAt = now
        nextResumeAt = now
        nextReconnectAt = now
        reportedStall = false
    }

    private fun reportStall(): Action {
        if (reportedStall) return Action.NONE
        reportedStall = true
        return Action.STALLED
    }

    companion object {
        private val BACKGROUND_RESUME_BACKOFF_MS = longArrayOf(2_000L, 5_000L, 10_000L, 20_000L, 30_000L)
        private val SILENT_RESUME_BACKOFF_MS = longArrayOf(5_000L, 10_000L, 20_000L, 30_000L)
        private val RECONNECT_BACKOFF_MS = longArrayOf(1_000L, 2_000L, 3_000L)
    }
}
