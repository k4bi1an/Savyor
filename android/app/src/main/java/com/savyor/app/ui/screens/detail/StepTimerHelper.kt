package com.savyor.app.ui.screens.detail

import kotlin.math.abs
import kotlin.math.roundToInt

object StepTimerParser {

    private val HOUR_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(?:-\s*\d+(?:\.\d+)?\s*)?(?:hours?|hrs?|hr)\b""", RegexOption.IGNORE_CASE)
    private val MIN_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(?:-\s*\d+(?:\.\d+)?\s*)?(?:minutes?|mins?|min)\b""", RegexOption.IGNORE_CASE)
    private val SEC_REGEX = Regex("""(\d+)\s*(?:-\s*\d+\s*)?(?:seconds?|secs?|sec)\b""", RegexOption.IGNORE_CASE)

    fun extractWaitSeconds(text: String): Int? {
        if (text.isBlank()) return null
        var totalSeconds = 0
        HOUR_REGEX.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { hrs ->
            totalSeconds += (hrs * 3600.0).roundToInt()
        }
        MIN_REGEX.find(text)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { mins ->
            totalSeconds += (mins * 60.0).roundToInt()
        }
        SEC_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { secs ->
            totalSeconds += secs
        }
        return totalSeconds.takeIf { it > 0 }
    }

    fun formatCompactDurationBadge(totalSeconds: Int): String {
        return when {
            totalSeconds >= 3600 -> "${totalSeconds / 3600}h"
            totalSeconds >= 60 -> "${totalSeconds / 60}m"
            else -> "${totalSeconds}s"
        }
    }

    fun formatCountdown(seconds: Int): String {
        val negative = seconds < 0
        val absSec = abs(seconds)
        val h = absSec / 3600
        val m = (absSec % 3600) / 60
        val s = absSec % 60
        val body = if (h > 0) {
            "%d:%02d:%02d".format(h, m, s)
        } else {
            "%02d:%02d".format(m, s)
        }
        return if (negative) "-$body" else body
    }
}
