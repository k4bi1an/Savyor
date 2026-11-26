package com.savyor.app.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.savyor.app.ui.theme.LocalSavyorColors
import com.savyor.app.ui.theme.SavyorSansFamily

@Composable
fun StatusBadge(
    status: String,
    modifier: Modifier = Modifier,
    isFrosted: Boolean = false
) {
    val colors = LocalSavyorColors.current
    val upper = status.uppercase()

    val displayLabel = when (upper) {
        "UNREAD" -> "Unread"
        "REVIEWED" -> "Reviewed"
        "TRIED" -> "Tried"
        "ARCHIVED" -> "Archived"
        "FAILED", "ERROR" -> "Failed"
        else -> upper.lowercase().replaceFirstChar { it.uppercase() }
    }

    val (bg, text) = when {
        upper == "UNREAD" -> colors.unreadBg to colors.unreadFg
        upper == "REVIEWED" -> colors.reviewedBg to colors.reviewedFg
        upper == "TRIED" -> colors.triedBg to colors.triedFg
        upper == "ARCHIVED" -> colors.surfaceRecessed to colors.inkMuted
        upper == "FAILED" || upper == "ERROR" -> colors.errorBg to colors.errorFg
        else -> colors.surfaceRecessed to colors.inkSecondary
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Text(
            text = displayLabel,
            style = TextStyle(
                fontFamily = SavyorSansFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = text
            ),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}
