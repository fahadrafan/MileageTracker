package com.example.mileagetracker.ui.components.tooltip

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.example.mileagetracker.ui.theme.successColors
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

enum class FGInfoTooltipTone {
    AMBER,
    BLUE,
    GREEN,
    GREY
}

@Immutable
data class FGInfoTooltipContent(
    val tone: FGInfoTooltipTone,
    val title: String,
    val message: String = ""
)

private data class TooltipPlacement(
    val placeAbove: Boolean,
    val pointerCenterX: Float
)

@Composable
fun FGInfoTooltipAnchor(
    metricLabel: String,
    content: FGInfoTooltipContent,
    expanded: Boolean,
    reopenNonce: Int,
    onToggle: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    anchor: (@Composable (Modifier) -> Unit)? = null
) {
    val accessibilityManager = LocalAccessibilityManager.current
    val palette = tooltipPalette(content.tone)

    // Dropping a scrolled-off anchor must not reopen its tooltip when it returns.
    val dismissOnRemoval by rememberUpdatedState(if (expanded) onDismiss else null)
    DisposableEffect(Unit) {
        onDispose { dismissOnRemoval?.invoke() }
    }

    LaunchedEffect(expanded, reopenNonce, content) {
        if (expanded) {
            val timeoutMillis = accessibilityManager?.calculateRecommendedTimeoutMillis(
                originalTimeoutMillis = 10_000L,
                containsIcons = true,
                containsText = true,
                containsControls = false
            ) ?: 10_000L
            delay(timeoutMillis)
            onDismiss()
        }
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        val trigger = Modifier
            .clickable(
                role = Role.Button,
                onClickLabel = if (expanded) "Hide $metricLabel details" else "Show $metricLabel details",
                onClick = onToggle
            )
            .semantics { contentDescription = "$metricLabel information, ${content.title}" }
        if (anchor != null) {
            anchor(trigger)
        } else {
            Box(
                modifier = Modifier.padding(start = 4.dp).size(20.dp).then(trigger),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        if (expanded) {
            FGInfoTooltipPopup(
                content = content,
                palette = palette,
                onDismiss = onDismiss
            )
        }
    }
}

@Composable
private fun FGInfoTooltipPopup(
    content: FGInfoTooltipContent,
    palette: TooltipPalette,
    onDismiss: () -> Unit
) {
    val density = LocalDensity.current
    val safeMarginPx = with(density) { 12.dp.roundToPx() }
    val anchorGapPx = with(density) { 4.dp.roundToPx() }
    val pointerWidthDp = 14.dp
    val pointerHeightDp = 7.dp
    val pointerWidthPx = with(density) { pointerWidthDp.toPx() }
    val cornerInsetPx = with(density) { 16.dp.toPx() }

    var placement by remember { mutableStateOf(TooltipPlacement(placeAbove = true, pointerCenterX = 0f)) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(content) {
        visible = true
    }

    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "FGInfoTooltipAlpha"
    )

    val positionProvider = remember(safeMarginPx, anchorGapPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize
            ): IntOffset {
                val maxX = (windowSize.width - popupContentSize.width - safeMarginPx)
                    .coerceAtLeast(safeMarginPx)
                val idealX = anchorBounds.center.x - (popupContentSize.width / 2)
                val resolvedX = idealX.coerceIn(safeMarginPx, maxX)

                val aboveY = anchorBounds.top - popupContentSize.height - anchorGapPx
                val belowY = anchorBounds.bottom + anchorGapPx
                val canPlaceAbove = aboveY >= safeMarginPx
                val maxY = (windowSize.height - popupContentSize.height - safeMarginPx)
                    .coerceAtLeast(safeMarginPx)
                val resolvedY = if (canPlaceAbove) {
                    aboveY
                } else {
                    belowY.coerceAtMost(maxY)
                }

                val rawPointerCenterX = (anchorBounds.center.x - resolvedX).toFloat()
                val minPointerX = cornerInsetPx + (pointerWidthPx / 2f)
                val maxPointerX = (popupContentSize.width - cornerInsetPx - (pointerWidthPx / 2f))
                    .coerceAtLeast(minPointerX)
                placement = TooltipPlacement(
                    placeAbove = canPlaceAbove,
                    pointerCenterX = rawPointerCenterX.coerceIn(minPointerX, maxPointerX)
                )

                return IntOffset(resolvedX, resolvedY)
            }
        }
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(
            focusable = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Column(
            modifier = Modifier
                .then(
                    if (content.message.isEmpty()) Modifier.widthIn(max = 280.dp).width(IntrinsicSize.Max)
                    else Modifier.widthIn(min = 180.dp, max = 280.dp)
                )
                .graphicsLayer { this.alpha = alpha }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                }
        ) {
            if (!placement.placeAbove) {
                TooltipPointer(
                    pointingUp = true,
                    centerX = placement.pointerCenterX,
                    pointerWidth = pointerWidthDp,
                    pointerHeight = pointerHeightDp,
                    fillColor = palette.container,
                    borderColor = palette.border
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.container,
                border = BorderStroke(1.dp, palette.border),
                shadowElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = content.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.titleText
                        )
                    }

                    if (content.message.isNotEmpty()) {
                        Text(
                            text = content.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.bodyText
                        )
                    }
                }
            }

            if (placement.placeAbove) {
                TooltipPointer(
                    pointingUp = false,
                    centerX = placement.pointerCenterX,
                    pointerWidth = pointerWidthDp,
                    pointerHeight = pointerHeightDp,
                    fillColor = palette.container,
                    borderColor = palette.border
                )
            }
        }
    }
}

@Composable
private fun TooltipPointer(
    pointingUp: Boolean,
    centerX: Float,
    pointerWidth: androidx.compose.ui.unit.Dp,
    pointerHeight: androidx.compose.ui.unit.Dp,
    fillColor: Color,
    borderColor: Color
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(pointerHeight)
    ) {
        val w = pointerWidth.toPx()
        val h = size.height
        val cx = if (centerX > 0f) centerX else size.width / 2f
        val left = (cx - w / 2f).roundToInt().toFloat()
        val right = (cx + w / 2f).roundToInt().toFloat()

        val fillPath = Path().apply {
            if (pointingUp) {
                moveTo(left, h)
                lineTo(cx, 0f)
                lineTo(right, h)
            } else {
                moveTo(left, 0f)
                lineTo(cx, h)
                lineTo(right, 0f)
            }
            close()
        }
        drawPath(path = fillPath, color = fillColor)

        val borderPath = Path().apply {
            if (pointingUp) {
                moveTo(left, h)
                lineTo(cx, 0f)
                lineTo(right, h)
            } else {
                moveTo(left, 0f)
                lineTo(cx, h)
                lineTo(right, 0f)
            }
        }
        drawPath(
            path = borderPath,
            color = borderColor,
            style = Stroke(width = 1.dp.toPx())
        )
    }
}

@Immutable
private data class TooltipPalette(
    val accent: Color,
    val container: Color,
    val border: Color,
    val titleText: Color,
    val bodyText: Color
)

@Composable
private fun tooltipPalette(tone: FGInfoTooltipTone): TooltipPalette {
    val colorScheme = MaterialTheme.colorScheme
    val isDark = colorScheme.surface.luminance() < 0.5f

    return when (tone) {
        FGInfoTooltipTone.AMBER -> {
            val accent = if (isDark) Color(0xFFFFB74D) else Color(0xFFD97706)
            TooltipPalette(
                accent = accent,
                container = if (isDark) Color(0xFF2D2416) else Color(0xFFFFFBEB),
                border = accent.copy(alpha = 0.45f),
                titleText = colorScheme.onSurface,
                bodyText = colorScheme.onSurfaceVariant
            )
        }
        FGInfoTooltipTone.BLUE -> {
            val accent = colorScheme.primary
            TooltipPalette(
                accent = accent,
                container = if (isDark) Color(0xFF1A2538) else Color(0xFFEFF6FF),
                border = accent.copy(alpha = 0.45f),
                titleText = colorScheme.onSurface,
                bodyText = colorScheme.onSurfaceVariant
            )
        }
        FGInfoTooltipTone.GREEN -> {
            val success = colorScheme.successColors
            TooltipPalette(
                accent = success.accent,
                container = success.container,
                border = success.border,
                titleText = colorScheme.onSurface,
                bodyText = colorScheme.onSurfaceVariant
            )
        }
        FGInfoTooltipTone.GREY -> {
            val accent = colorScheme.onSurfaceVariant
            TooltipPalette(
                accent = accent,
                container = colorScheme.surfaceContainerHigh,
                border = colorScheme.outlineVariant,
                titleText = colorScheme.onSurface,
                bodyText = colorScheme.onSurfaceVariant
            )
        }
    }
}
