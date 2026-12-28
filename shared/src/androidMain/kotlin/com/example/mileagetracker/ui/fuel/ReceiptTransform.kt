package com.example.mileagetracker.ui.fuel

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize

internal data class ReceiptTransform(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    fun doubleTap(viewport: IntSize, image: IntSize, position: Offset): ReceiptTransform =
        if (scale > 1f) ReceiptTransform()
        else applyGesture(viewport, image, position, Offset.Zero, 2f)

    fun applyGesture(
        viewport: IntSize,
        image: IntSize,
        centroid: Offset,
        pan: Offset,
        zoom: Float
    ): ReceiptTransform {
        val nextScale = (scale * zoom).coerceIn(1f, 5f)
        if (nextScale == 1f || viewport == IntSize.Zero) return ReceiptTransform()

        // Keep the point between the fingers stationary while scaling around the layer centre.
        val focus = centroid - Offset(viewport.width / 2f, viewport.height / 2f)
        val next = focus + (offset - focus) * (nextScale / scale) + pan

        // Only pan where the fitted image extends beyond the viewport.
        val fit = minOf(viewport.width.toFloat() / image.width, viewport.height.toFloat() / image.height)
        fun bounded(value: Float, imageEdge: Int, viewportEdge: Int): Float {
            val limit = (imageEdge * fit * nextScale - viewportEdge) / 2f
            return if (limit > 0f) value.coerceIn(-limit, limit) else 0f
        }
        return ReceiptTransform(
            nextScale,
            Offset(bounded(next.x, image.width, viewport.width), bounded(next.y, image.height, viewport.height))
        )
    }
}
