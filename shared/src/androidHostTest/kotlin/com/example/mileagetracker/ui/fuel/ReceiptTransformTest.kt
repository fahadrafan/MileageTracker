package com.example.mileagetracker.ui.fuel

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals

class ReceiptTransformTest {
    private val viewport = IntSize(400, 600)
    private val center = Offset(200f, 300f)

    @Test
    fun doubleTapZoomsAtTapThenResetsFromAnyLocation() {
        val zoomed = ReceiptTransform().doubleTap(viewport, viewport, Offset(100f, 150f))
        assertEquals(ReceiptTransform(2f, Offset(100f, 150f)), zoomed)
        assertEquals(ReceiptTransform(), zoomed.doubleTap(viewport, viewport, center))
    }

    @Test
    fun doubleTapResetsPartialPinchAndPan() {
        val pinched = ReceiptTransform().applyGesture(viewport, viewport, center, Offset(12f, 15f), 1.3f)
        assertEquals(ReceiptTransform(), pinched.doubleTap(viewport, viewport, Offset.Zero))
    }

    @Test
    fun pinchKeepsTheSelectedTextUnderTheFingers() {
        val zoomed = ReceiptTransform().applyGesture(viewport, viewport, Offset(100f, 150f), Offset.Zero, 2f)
        assertEquals(ReceiptTransform(2f, Offset(100f, 150f)), zoomed)
        val moved = zoomed.applyGesture(viewport, viewport, center, Offset(-20f, 10f), 1f)
        assertEquals(Offset(80f, 160f), moved.offset)
    }

    @Test
    fun zoomStopsAtFiveAndReturningToFitRecentersTheReceipt() {
        val zoomed = ReceiptTransform().applyGesture(viewport, viewport, center, Offset(80f, 50f), 9f)
        assertEquals(5f, zoomed.scale)
        assertEquals(ReceiptTransform(), zoomed.applyGesture(viewport, viewport, center, Offset.Zero, 0.1f))
        assertEquals(ReceiptTransform(), ReceiptTransform().applyGesture(viewport, viewport, center, center, 1f))
    }

    @Test
    fun panLimitsUseFittedPortraitAndLandscapeDimensions() {
        val drag = Offset(2000f, -2000f)
        val portrait = ReceiptTransform().applyGesture(viewport, IntSize(200, 1200), center, drag, 2f)
        assertEquals(Offset(0f, -300f), portrait.offset)
        val landscape = ReceiptTransform().applyGesture(viewport, IntSize(1200, 300), center, drag, 2f)
        assertEquals(Offset(200f, 0f), landscape.offset)
    }
}
