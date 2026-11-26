package com.savyor.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape

enum class CrystalTier {
    CHROME,
    PILL,
    SHEET,
    THUMB_BADGE
}

/**
 * Flat matte tonal surface modifier (zero outline soup, zero faux-glass gradients).
 */
fun Modifier.savyorMatteSurface(
    tier: CrystalTier,
    shape: Shape = RectangleShape,
    selected: Boolean = false
): Modifier = composed {
    val colors = LocalSavyorColors.current
    val fill = when (tier) {
        CrystalTier.CHROME -> colors.bgCanvas
        CrystalTier.PILL -> if (selected) colors.surfaceElevated else colors.pillFill
        CrystalTier.THUMB_BADGE -> colors.surfaceElevated.copy(alpha = 0.92f)
        CrystalTier.SHEET -> colors.surfaceElevated
    }
    this
        .clip(shape)
        .background(fill, shape)
}

fun Modifier.savyorLiquidCrystal(
    tier: CrystalTier,
    shape: Shape = RectangleShape,
    activeRim: Boolean = false
): Modifier = savyorMatteSurface(tier = tier, shape = shape, selected = activeRim)

fun Modifier.savyorCardBorder(shape: Shape): Modifier = this

@Composable
fun ApplySheetWindowBlur(
    backgroundBlurRadiusPx: Int = 0,
    blurBehindRadiusPx: Int = 0
) {
    // Matte flat sheets — no faux-glass blur overlay needed.
}
