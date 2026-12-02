package com.example.carwithin.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity

internal object ConsoleSheetScrollPolicy {
    fun postScrollConsumedY(availableY: Float, isUserInput: Boolean): Float = when {
        availableY < 0f -> availableY
        availableY > 0f && !isUserInput -> availableY
        else -> 0f
    }

    fun preFlingConsumedY(availableY: Float, canScrollForward: Boolean): Float =
        if (availableY < 0f && !canScrollForward) availableY else 0f

    fun postFlingConsumedY(consumedY: Float, availableY: Float): Float = when {
        availableY < 0f -> availableY
        availableY > 0f && consumedY != 0f -> availableY
        else -> 0f
    }

    fun createNestedScrollConnection(canScrollForward: () -> Boolean): NestedScrollConnection =
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val consumeY = postScrollConsumedY(available.y, source == NestedScrollSource.UserInput)
                return if (consumeY != 0f) Offset(0f, consumeY) else Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val consumeY = preFlingConsumedY(available.y, canScrollForward())
                return if (consumeY != 0f) Velocity(0f, consumeY) else Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val consumeY = postFlingConsumedY(consumed.y, available.y)
                return if (consumeY != 0f) Velocity(0f, consumeY) else Velocity.Zero
            }
        }
}
