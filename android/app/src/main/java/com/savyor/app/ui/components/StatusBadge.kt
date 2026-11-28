package com.savyor.app.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.savyor.app.ui.theme.LocalSavyorColors
import com.savyor.app.ui.theme.SavyorSansFamily

@Composable
fun StatusBadge(
    status: String,
    modifier: Modifier = Modifier,
    showDropdownArrow: Boolean = false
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

    val (bg, border, fg) = if (colors.isDark) {
        when (upper) {
            "UNREAD" -> Triple(Color(0xFF1F2026), Color(0xFF383A44), Color(0xFFE8E8EE))
            "REVIEWED" -> Triple(Color(0xFF18191D), Color(0xFF2B2D35), Color(0xFFA6A6B2))
            "TRIED" -> Triple(Color(0xFF16201C), Color(0xFF273B33), Color(0xFF8BB8A6))
            "ARCHIVED" -> Triple(Color(0xFF141418), Color(0xFF24242B), Color(0xFF7B7B86))
            "FAILED", "ERROR" -> Triple(Color(0xFF241819), Color(0xFF42282B), Color(0xFFD48080))
            else -> Triple(colors.surfaceCard, colors.hairlineSubtle, colors.inkSecondary)
        }
    } else {
        when (upper) {
            "UNREAD" -> Triple(Color(0xFFEBEBEF), Color(0xFFCFCFD6), Color(0xFF141416))
            "REVIEWED" -> Triple(Color(0xFFF3F3F6), Color(0xFFDEDEE5), Color(0xFF52525B))
            "TRIED" -> Triple(Color(0xFFE8EFEA), Color(0xFFC5D7CB), Color(0xFF2F5D50))
            "ARCHIVED" -> Triple(Color(0xFFEFEFF2), Color(0xFFDFDFE6), Color(0xFF71717A))
            "FAILED", "ERROR" -> Triple(Color(0xFFF5E9E9), Color(0xFFE2C2C2), Color(0xFF9E3B3B))
            else -> Triple(colors.surfaceCard, colors.hairlineSubtle, colors.inkSecondary)
        }
    }

    val shape = RoundedCornerShape(8.dp)

    Surface(
        color = bg,
        shape = shape,
        modifier = modifier.border(width = 0.75.dp, color = border, shape = shape)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(
                start = 9.dp,
                end = if (showDropdownArrow) 6.dp else 9.dp,
                top = 3.dp,
                bottom = 3.dp
            )
        ) {
            Text(
                text = displayLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    fontFamily = SavyorSansFamily,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = fg,
                    letterSpacing = 0.1.sp
                )
            )
            if (showDropdownArrow) {
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = "Change status",
                    tint = fg.copy(alpha = 0.8f),
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}
