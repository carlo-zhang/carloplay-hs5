package com.shilapi.xcertplay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HongqiClusterSwipeGestureTest {
    @Test fun acceptsCoherentThreeFingerHorizontalSwipe() {
        assertTrue(HongqiClusterSwipeGesture.qualifies(
            averageX = -90f,
            averageY = 20f,
            fingerX = floatArrayOf(-88f, -92f, -90f),
            density = 1f,
        ))
    }

    @Test fun rejectsShortVerticalOrLaggingFingerMovement() {
        assertFalse(HongqiClusterSwipeGesture.qualifies(
            -15f, 5f, floatArrayOf(-15f, -15f, -15f), 1f,
        ))
        assertFalse(HongqiClusterSwipeGesture.qualifies(
            -90f, 75f, floatArrayOf(-90f, -90f, -90f), 1f,
        ))
        assertFalse(HongqiClusterSwipeGesture.qualifies(
            -90f, 10f, floatArrayOf(-110f, -120f, -5f), 1f,
        ))
    }

    @Test fun scalesThresholdWithDisplayDensity() {
        assertFalse(HongqiClusterSwipeGesture.qualifies(
            -30f, 5f, floatArrayOf(-30f, -30f, -30f), 2f,
        ))
        assertTrue(HongqiClusterSwipeGesture.qualifies(
            40f, 10f, floatArrayOf(38f, 40f, 42f), 2f,
        ))
    }
}
