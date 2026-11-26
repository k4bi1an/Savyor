package com.savyor.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

enum class SavyorThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark");

    companion object {
        fun fromString(raw: String): SavyorThemeMode = when (raw.trim().uppercase()) {
            "LIGHT", "PORCELAIN" -> LIGHT
            "DARK", "OBSIDIAN" -> DARK
            else -> SYSTEM
        }
    }
}

@Immutable
data class SavyorColors(
    val isDark: Boolean,
    val bgCanvas: Color,
    val surfaceCard: Color,
    val surfaceElevated: Color,
    val surfaceRecessed: Color,
    val surfacePressed: Color,
    val pillFill: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val hairlineSubtle: Color,
    val borderSubtle: Color,
    val borderFocus: Color,
    val ctaBg: Color,
    val ctaFg: Color,
    // Status tokens
    val unreadFg: Color,
    val unreadBg: Color,
    val reviewedFg: Color,
    val reviewedBg: Color,
    val triedFg: Color,
    val triedBg: Color,
    val errorFg: Color,
    val errorBg: Color,
    // Caveat callout tokens
    val caveatBg: Color,
    val caveatBorder: Color,
    val caveatText: Color,
    // Starred highlight
    val starAccent: Color
)

val DarkSavyorColors = SavyorColors(
    isDark = true,
    bgCanvas = Color(0xFF0D0D0F),
    surfaceCard = Color(0xFF17171B),
    surfaceElevated = Color(0xFF1E1E24),
    surfaceRecessed = Color(0xFF131317),
    surfacePressed = Color(0xFF25252C),
    pillFill = Color(0xFF1E1E24),
    inkPrimary = Color(0xFFF3F3F5),
    inkSecondary = Color(0xFFB4B4BE),
    inkMuted = Color(0xFF8C8C96),
    hairlineSubtle = Color(0x14FFFFFF), // 8% white hairline
    borderSubtle = Color(0x14FFFFFF),
    borderFocus = Color(0xFF6B6B76),
    ctaBg = Color(0xFFF3F3F5),
    ctaFg = Color(0xFF0D0D0F),
    unreadFg = Color(0xFF7CB4FA),
    unreadBg = Color(0xFF1B2432),
    reviewedFg = Color(0xFFE9BA57),
    reviewedBg = Color(0xFF2A2417),
    triedFg = Color(0xFF4CC99B),
    triedBg = Color(0xFF162923),
    errorFg = Color(0xFFEC7070),
    errorBg = Color(0xFF2B1C1E),
    caveatBg = Color(0xFF1E1A15),
    caveatBorder = Color(0x1FFBBF24),
    caveatText = Color(0xFFE9BA57),
    starAccent = Color(0xFFE9BA57)
)

val LightSavyorColors = SavyorColors(
    isDark = false,
    bgCanvas = Color(0xFFFAFAFA),
    surfaceCard = Color(0xFFF0F0F3),
    surfaceElevated = Color(0xFFF6F6F9),
    surfaceRecessed = Color(0xFFE8E8ED),
    surfacePressed = Color(0xFFDFDFE6),
    pillFill = Color(0xFFEFEFF3),
    inkPrimary = Color(0xFF141416),
    inkSecondary = Color(0xFF4A4A53),
    inkMuted = Color(0xFF6E6E78),
    hairlineSubtle = Color(0x14141416), // 8% dark hairline
    borderSubtle = Color(0x14141416),
    borderFocus = Color(0xFF6E6E78),
    ctaBg = Color(0xFF141416),
    ctaFg = Color(0xFFFAFAFA),
    unreadFg = Color(0xFF2563EB),
    unreadBg = Color(0xFFE7EEFC),
    reviewedFg = Color(0xFF92400E),
    reviewedBg = Color(0xFFF6ECDD),
    triedFg = Color(0xFF047857),
    triedBg = Color(0xFFE3F0EA),
    errorFg = Color(0xFFB91C1C),
    errorBg = Color(0xFFF6E7E7),
    caveatBg = Color(0xFFF6F1E7),
    caveatBorder = Color(0x1F92400E),
    caveatText = Color(0xFF92400E),
    starAccent = Color(0xFFD97706)
)

val LocalSavyorColors = staticCompositionLocalOf { LightSavyorColors }

val SavyorLightAccent = Color(0xFF141416)
val SavyorDarkAccent = Color(0xFFF3F3F5)

// --- CURATED CATEGORY SWATCHES & THEME-AWARE DOT COLORS ---
data class CategoryColorSwatch(
    val hex: String,
    val name: String,
    val color: Color
)

val CategorySwatches = listOf(
    CategoryColorSwatch("#2563EB", "Cobalt", Color(0xFF2563EB)),
    CategoryColorSwatch("#C2410C", "Terracotta", Color(0xFFC2410C)),
    CategoryColorSwatch("#047857", "Emerald", Color(0xFF047857)),
    CategoryColorSwatch("#7E22CE", "Plum", Color(0xFF7E22CE)),
    CategoryColorSwatch("#BE185D", "Rose", Color(0xFFBE185D)),
    CategoryColorSwatch("#854D0E", "Espresso", Color(0xFF854D0E)),
    CategoryColorSwatch("#0369A1", "Cerulean", Color(0xFF0369A1)),
    CategoryColorSwatch("#52525B", "Graphite", Color(0xFF52525B)),
    CategoryColorSwatch("#2F5D50", "Forest", Color(0xFF2F5D50)),
    CategoryColorSwatch("#9E5A63", "Dusty Rose", Color(0xFF9E5A63))
)

fun categoryDotColor(categoryName: String, colorHex: String, isDark: Boolean): Color {
    return when (categoryName.lowercase()) {
        "tech & code" -> if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
        "recipes & cooking" -> if (isDark) Color(0xFFFB923C) else Color(0xFFC2410C)
        "health & fitness" -> if (isDark) Color(0xFF34D399) else Color(0xFF047857)
        "design & ui" -> if (isDark) Color(0xFFC084FC) else Color(0xFF7E22CE)
        "motion design" -> if (isDark) Color(0xFFF472B6) else Color(0xFFBE185D)
        "coffee & brews" -> if (isDark) Color(0xFFD6A77A) else Color(0xFF854D0E)
        "productivity" -> if (isDark) Color(0xFF38BDF8) else Color(0xFF0369A1)
        "other" -> if (isDark) Color(0xFF9CA3AF) else Color(0xFF52525B)
        else -> parseCategoryColor(colorHex, if (isDark) Color(0xFF9CA3AF) else Color(0xFF52525B))
    }
}

fun parseCategoryColor(hex: String, fallback: Color = SavyorLightAccent): Color {
    return try {
        val cleanHex = if (hex.startsWith("#")) hex else "#$hex"
        Color(android.graphics.Color.parseColor(cleanHex))
    } catch (e: Exception) {
        fallback
    }
}
