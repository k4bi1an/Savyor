package com.savyor.app.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Single horizontal page margin token enforced across all screens (Home, Detail, Settings, Onboarding).
 */
val SavyorPageMargin = 20.dp

/**
 * Standard outer card radius & nested inner radius helpers (inner = outer - padding).
 */
val SavyorCardRadius = 16.dp
val SavyorCardInnerPadding = 10.dp
val SavyorCardNestedRadius = 6.dp

/**
 * Debug/test overlay drawing exact 20.dp page margin guides and 4-column grid lines.
 */
@Composable
fun LayoutGridOverlay(visible: Boolean, modifier: Modifier = Modifier) {
    if (!visible) return
    Canvas(modifier = modifier.fillMaxSize()) {
        val marginPx = SavyorPageMargin.toPx()
        val gutterPx = 12.dp.toPx()
        val guideColor = Color(0x55FF3B30)
        val colColor = Color(0x28007AFF)

        // Left & right 20.dp margin lines
        drawLine(guideColor, Offset(marginPx, 0f), Offset(marginPx, size.height), strokeWidth = 2f)
        drawLine(guideColor, Offset(size.width - marginPx, 0f), Offset(size.width - marginPx, size.height), strokeWidth = 2f)

        // 2-column grid inner gutter lines inside content width
        val contentWidth = size.width - 2f * marginPx
        val colWidth = (contentWidth - gutterPx) / 2f
        if (colWidth > 0f) {
            drawRect(
                color = colColor,
                topLeft = Offset(marginPx, 0f),
                size = androidx.compose.ui.geometry.Size(colWidth, size.height)
            )
            drawRect(
                color = colColor,
                topLeft = Offset(marginPx + colWidth + gutterPx, 0f),
                size = androidx.compose.ui.geometry.Size(colWidth, size.height)
            )
        }
    }
}
