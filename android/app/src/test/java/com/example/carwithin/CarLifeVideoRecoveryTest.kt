package com.example.carwithin

import com.example.carwithin.CarLifeVideoRecovery.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class CarLifeVideoRecoveryTest {
    @Test fun liveFramesKeepFlowingWithoutRestartingTheSource() {
        val watch = CarLifeVideoRecovery(0, received = 170)
        for (second in 1L..60L) {
            assertEquals(Action.NONE, watch.nextAction(second * 1_000, 170 + second * 30, linkClosed = false, pictureReady = true))
        }
    }

    @Test fun anOpenConnectionWithNoNewFramesRequestsVideoBeforeUnlock() {
        val watch = CarLifeVideoRecovery(0, received = 170)
        assertEquals(Action.NONE, watch.nextAction(4_000, 170, linkClosed = false, pictureReady = true))
        assertEquals(Action.RESUME, watch.nextAction(5_000, 170, linkClosed = false, pictureReady = true))
        assertEquals(Action.NONE, watch.nextAction(6_000, 171, linkClosed = false, pictureReady = true))
        assertEquals(Action.NONE, watch.nextAction(11_000, 310, linkClosed = false, pictureReady = true))
    }

    @Test fun backgroundNoticeRequestsVideoImmediatelyUnlessFreshFramesAlreadyReturned() {
        val watch = CarLifeVideoRecovery(0, received = 170)
        watch.peerWentToBackground(200)
        assertEquals(Action.RESUME_FROM_BACKGROUND, watch.nextAction(1_000, 200, linkClosed = false, pictureReady = true))
        watch.peerWentToBackground(210)
        assertEquals(Action.NONE, watch.nextAction(6_000, 217, linkClosed = false, pictureReady = true))
    }

    @Test fun aClosedConnectionRetriesUpToThreeTimesAndReportsExhaustionOnce() {
        val watch = CarLifeVideoRecovery(0, received = 170)
        assertEquals(Action.RECONNECT, watch.nextAction(0, 170, linkClosed = true, pictureReady = true))
        assertEquals(Action.NONE, watch.nextAction(500, 170, linkClosed = true, pictureReady = false))
        assertEquals(Action.RECONNECT, watch.nextAction(1_000, 170, linkClosed = true, pictureReady = false))
        assertEquals(Action.RECONNECT, watch.nextAction(3_000, 170, linkClosed = true, pictureReady = false))
        assertEquals(Action.STALLED, watch.nextAction(6_000, 170, linkClosed = true, pictureReady = false))
        assertEquals(Action.NONE, watch.nextAction(7_000, 170, linkClosed = true, pictureReady = false))
    }

    @Test fun anExplicitBackgroundPauseKeepsRequestingResumeWithoutClosingTheChannel() {
        val watch = CarLifeVideoRecovery(0, received = 170)
        watch.peerWentToBackground(170)
        assertEquals(Action.RESUME_FROM_BACKGROUND, watch.nextAction(0, 170, linkClosed = false, pictureReady = true))
        assertEquals(Action.NONE, watch.nextAction(1_000, 170, linkClosed = false, pictureReady = true))
        assertEquals(Action.RESUME_FROM_BACKGROUND, watch.nextAction(2_000, 170, linkClosed = false, pictureReady = true))
        assertEquals(Action.RESUME_FROM_BACKGROUND, watch.nextAction(7_000, 170, linkClosed = false, pictureReady = true))
        assertEquals(Action.RESUME_FROM_BACKGROUND, watch.nextAction(17_000, 170, linkClosed = false, pictureReady = true))
        assertEquals(Action.NONE, watch.nextAction(18_000, 171, linkClosed = false, pictureReady = true))
    }

    @Test fun aChannelClosingAfterAResumeRequestCanReconnectImmediately() {
        val watch = CarLifeVideoRecovery(0, received = 170)
        assertEquals(Action.RESUME, watch.nextAction(5_000, 170, linkClosed = false, pictureReady = true))
        assertEquals(Action.RECONNECT, watch.nextAction(5_100, 170, linkClosed = true, pictureReady = true))
    }

    @Test fun aSilentVideoStallRequestsResumeWithBackoffAndNeverClosesAnOpenChannel() {
        val watch = CarLifeVideoRecovery(0, received = 170)
        assertEquals(Action.RESUME, watch.nextAction(5_000, 170, linkClosed = false, pictureReady = true))
        assertEquals(Action.NONE, watch.nextAction(9_000, 170, linkClosed = false, pictureReady = true))
        assertEquals(Action.RESUME, watch.nextAction(10_000, 170, linkClosed = false, pictureReady = true))
        assertEquals(Action.RESUME, watch.nextAction(20_000, 170, linkClosed = false, pictureReady = true))
        assertEquals(Action.RESUME, watch.nextAction(40_000, 170, linkClosed = false, pictureReady = true))
    }

    @Test fun recoveredVideoRestoresTheRetryBudgetForTheNextDrop() {
        val watch = CarLifeVideoRecovery(0, received = 170)
        assertEquals(Action.RECONNECT, watch.nextAction(0, 170, linkClosed = true, pictureReady = true))
        assertEquals(Action.RECONNECT, watch.nextAction(1_000, 170, linkClosed = true, pictureReady = false))
        assertEquals(Action.NONE, watch.nextAction(3_000, 195, linkClosed = false, pictureReady = true))
        assertEquals(Action.RECONNECT, watch.nextAction(4_000, 195, linkClosed = true, pictureReady = true))
    }

    @Test fun anIdleForegroundPictureIsLeftAloneUntilTheInterfaceEntersTheBackground() {
        val watch = CarLifeVideoRecovery(0, received = 170)
        assertEquals(Action.NONE, watch.nextAction(10_000, 170, linkClosed = false, pictureReady = true, watchSilentStall = false))
        assertEquals(Action.RESUME, watch.nextAction(10_100, 170, linkClosed = false, pictureReady = true))
    }

    @Test fun returningToTheInterfaceDoesNotCancelRecoveryOfAnOngoingStall() {
        val watch = CarLifeVideoRecovery(0, received = 170)
        assertEquals(Action.RESUME, watch.nextAction(5_000, 170, linkClosed = false, pictureReady = true))
        assertEquals(Action.RESUME, watch.nextAction(10_000, 170, linkClosed = false, pictureReady = true, watchSilentStall = false))
        assertEquals(Action.RESUME, watch.nextAction(20_000, 170, linkClosed = false, pictureReady = true, watchSilentStall = false))
        assertEquals(Action.NONE, watch.nextAction(22_000, 171, linkClosed = false, pictureReady = true, watchSilentStall = false))
        assertEquals(Action.NONE, watch.nextAction(35_000, 171, linkClosed = false, pictureReady = true, watchSilentStall = false))
    }
}
