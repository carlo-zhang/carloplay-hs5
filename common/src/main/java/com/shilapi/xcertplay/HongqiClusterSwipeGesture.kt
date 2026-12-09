package com.shilapi.xcertplay

import android.view.MotionEvent
import kotlin.math.abs
import kotlin.math.sign

/** Three-finger horizontal control reserved for the HS5 instrument map. */
internal class HongqiClusterSwipeGesture {
    enum class Result { NONE, SHOW, HIDE, CONSUMED }

    private var tracking = false
    private var rejected = false
    private var consumed = false
    private val ids = IntArray(FINGER_COUNT)
    private val startX = FloatArray(FINGER_COUNT)
    private val startY = FloatArray(FINGER_COUNT)

    fun accept(event: MotionEvent, density: Float, navigating: Boolean): Result {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracking = false
                rejected = false
                consumed = false
                return Result.NONE
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val result = if (consumed) Result.CONSUMED else Result.NONE
                tracking = false
                consumed = false
                return result
            }
        }
        if (consumed) return Result.CONSUMED
        if (!navigating) {
            tracking = false
            return Result.NONE
        }
        if (event.pointerCount > FINGER_COUNT) {
            rejected = true
            tracking = false
        }
        if (rejected) return Result.NONE
        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN &&
            event.pointerCount == FINGER_COUNT
        ) {
            tracking = true
            repeat(FINGER_COUNT) { index ->
                ids[index] = event.getPointerId(index)
                startX[index] = event.getX(index)
                startY[index] = event.getY(index)
            }
            return Result.NONE
        }
        if (event.actionMasked == MotionEvent.ACTION_POINTER_UP ||
            event.pointerCount != FINGER_COUNT
        ) {
            tracking = false
            return Result.NONE
        }
        if (!tracking || event.actionMasked != MotionEvent.ACTION_MOVE) return Result.NONE

        val horizontal = FloatArray(FINGER_COUNT)
        var totalX = 0f
        var totalY = 0f
        repeat(FINGER_COUNT) { index ->
            val pointer = event.findPointerIndex(ids[index])
            if (pointer < 0) {
                tracking = false
                return Result.NONE
            }
            val dx = event.getX(pointer) - startX[index]
            horizontal[index] = dx
            totalX += dx
            totalY += abs(event.getY(pointer) - startY[index])
        }
        val averageX = totalX / FINGER_COUNT
        val averageY = totalY / FINGER_COUNT
        if (!qualifies(averageX, averageY, horizontal, density)) return Result.NONE
        consumed = true
        tracking = false
        return if (averageX < 0f) Result.SHOW else Result.HIDE
    }

    companion object {
        private const val FINGER_COUNT = 3
        private const val MIN_SWIPE_DP = 18f
        private const val MIN_FINGER_SWIPE_DP = 9f
        private const val HORIZONTAL_DOMINANCE = 1.3f

        internal fun qualifies(
            averageX: Float,
            averageY: Float,
            fingerX: FloatArray,
            density: Float,
        ): Boolean {
            if (abs(averageX) < MIN_SWIPE_DP * density ||
                abs(averageX) < averageY * HORIZONTAL_DOMINANCE
            ) return false
            val direction = sign(averageX)
            return fingerX.size == FINGER_COUNT &&
                fingerX.all { it * direction >= MIN_FINGER_SWIPE_DP * density }
        }
    }
}
