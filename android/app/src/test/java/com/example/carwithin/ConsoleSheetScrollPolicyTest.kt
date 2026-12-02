package com.example.carwithin.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ConsoleSheetScrollPolicyTest {
    @Test fun postScrollConsumesUpwardOverflowAndFlingTopOvershoot() {
        assertEquals(-42f, ConsoleSheetScrollPolicy.postScrollConsumedY(-42f, isUserInput = true), 0.001f)
        assertEquals(-18f, ConsoleSheetScrollPolicy.postScrollConsumedY(-18f, isUserInput = false), 0.001f)
        assertEquals(24f, ConsoleSheetScrollPolicy.postScrollConsumedY(24f, isUserInput = false), 0.001f)
        assertEquals(0f, ConsoleSheetScrollPolicy.postScrollConsumedY(24f, isUserInput = true), 0.001f)
    }

    @Test fun preFlingBlocksUpwardFlingOnlyAtListBottom() {
        assertEquals(-1800f, ConsoleSheetScrollPolicy.preFlingConsumedY(-1800f, canScrollForward = false), 0.001f)
        assertEquals(0f, ConsoleSheetScrollPolicy.preFlingConsumedY(-1800f, canScrollForward = true), 0.001f)
        assertEquals(0f, ConsoleSheetScrollPolicy.preFlingConsumedY(1200f, canScrollForward = false), 0.001f)
    }

    @Test fun postFlingConsumesUpwardAndScrolledDownwardRemainder() {
        assertEquals(-950f, ConsoleSheetScrollPolicy.postFlingConsumedY(-1200f, -950f), 0.001f)
        assertEquals(-400f, ConsoleSheetScrollPolicy.postFlingConsumedY(0f, -400f), 0.001f)
        assertEquals(700f, ConsoleSheetScrollPolicy.postFlingConsumedY(500f, 700f), 0.001f)
        assertEquals(0f, ConsoleSheetScrollPolicy.postFlingConsumedY(0f, 700f), 0.001f)
    }
}
