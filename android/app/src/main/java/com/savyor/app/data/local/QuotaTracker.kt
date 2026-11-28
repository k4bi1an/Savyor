package com.savyor.app.data.local

import android.content.Context
import android.content.SharedPreferences
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

data class QuotaSnapshot(
    val dateKeyPt: String,
    val requestsUsed: Int,
    val tokensUsed: Long,
    val hit429: Boolean,
    val remainingPercent: Int
)

/**
 * Tracks local Gemini API daily usage (requests + usageMetadata.totalTokenCount)
 * against a conservative Free Tier daily budget, resetting at midnight Pacific Time.
 * Immediately drops to 0% when HTTP 429 is encountered.
 */
class QuotaTracker(
    private val store: KeyValueStore,
    private val nowMillisProvider: () -> Long = { System.currentTimeMillis() }
) {
    interface KeyValueStore {
        fun getString(key: String, default: String): String
        fun getInt(key: String, default: Int): Int
        fun getLong(key: String, default: Long): Long
        fun getBoolean(key: String, default: Boolean): Boolean
        fun putValues(
            dateKey: String,
            requests: Int,
            tokens: Long,
            hit429: Boolean
        )
    }

    class PrefsKeyValueStore(prefs: SharedPreferences) : KeyValueStore {
        private val sp = prefs
        override fun getString(key: String, default: String): String = sp.getString(key, default) ?: default
        override fun getInt(key: String, default: Int): Int = sp.getInt(key, default)
        override fun getLong(key: String, default: Long): Long = sp.getLong(key, default)
        override fun getBoolean(key: String, default: Boolean): Boolean = sp.getBoolean(key, default)
        override fun putValues(dateKey: String, requests: Int, tokens: Long, hit429: Boolean) {
            sp.edit()
                .putString(KEY_DATE_PT, dateKey)
                .putInt(KEY_REQUESTS_USED, requests)
                .putLong(KEY_TOKENS_USED, tokens)
                .putBoolean(KEY_HIT_429, hit429)
                .apply()
        }
    }

    class InMemoryKeyValueStore : KeyValueStore {
        private var dateKey = ""
        private var reqs = 0
        private var tokens = 0L
        private var rateLimited = false
        override fun getString(key: String, default: String): String = if (key == KEY_DATE_PT) dateKey.ifEmpty { default } else default
        override fun getInt(key: String, default: Int): Int = if (key == KEY_REQUESTS_USED) reqs else default
        override fun getLong(key: String, default: Long): Long = if (key == KEY_TOKENS_USED) tokens else default
        override fun getBoolean(key: String, default: Boolean): Boolean = if (key == KEY_HIT_429) rateLimited else default
        override fun putValues(dateKey: String, requests: Int, tokens: Long, hit429: Boolean) {
            this.dateKey = dateKey
            this.reqs = requests
            this.tokens = tokens
            this.rateLimited = hit429
        }
    }

    constructor(context: Context) : this(
        PrefsKeyValueStore(
            context.applicationContext.getSharedPreferences("savyor_quota_prefs", Context.MODE_PRIVATE)
        )
    )

    companion object {
        private const val KEY_DATE_PT = "quota_date_pt"
        private const val KEY_REQUESTS_USED = "quota_requests_used"
        private const val KEY_TOKENS_USED = "quota_tokens_used"
        private const val KEY_HIT_429 = "quota_hit_429"

        // Free-tier conservative daily budget (requests/day and tokens/day)
        const val DAILY_REQUEST_BUDGET = 250
        const val DAILY_TOKEN_BUDGET = 1_000_000L

        private val PACIFIC_ZONE: ZoneId = ZoneId.of("America/Los_Angeles")

        fun currentPacificDateKey(epochMillis: Long): String {
            val localDate: LocalDate = Instant.ofEpochMilli(epochMillis).atZone(PACIFIC_ZONE).toLocalDate()
            return localDate.toString()
        }

        /**
         * Converts the next midnight Pacific Time quota reset instant into the user's local timezone (e.g., "1:30 PM").
         */
        fun formattedLocalResetTime(
            epochMillis: Long = System.currentTimeMillis(),
            localZone: ZoneId = ZoneId.systemDefault()
        ): String {
            val nextMidnightPt: ZonedDateTime = Instant.ofEpochMilli(epochMillis)
                .atZone(PACIFIC_ZONE)
                .toLocalDate()
                .plusDays(1)
                .atStartOfDay(PACIFIC_ZONE)
            return nextMidnightPt
                .withZoneSameInstant(localZone)
                .format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
        }
    }

    @Synchronized
    fun getSnapshot(): QuotaSnapshot {
        val todayKey = currentPacificDateKey(nowMillisProvider())
        val storedKey = store.getString(KEY_DATE_PT, "")
        if (storedKey != todayKey) {
            store.putValues(todayKey, 0, 0L, false)
            return QuotaSnapshot(
                dateKeyPt = todayKey,
                requestsUsed = 0,
                tokensUsed = 0L,
                hit429 = false,
                remainingPercent = 100
            )
        }
        val reqs = store.getInt(KEY_REQUESTS_USED, 0).coerceAtLeast(0)
        val tokens = store.getLong(KEY_TOKENS_USED, 0L).coerceAtLeast(0L)
        val hit429 = store.getBoolean(KEY_HIT_429, false)
        return QuotaSnapshot(
            dateKeyPt = todayKey,
            requestsUsed = reqs,
            tokensUsed = tokens,
            hit429 = hit429,
            remainingPercent = computeRemainingPercent(reqs, tokens, hit429)
        )
    }

    @Synchronized
    fun recordSuccess(totalTokenCount: Long): QuotaSnapshot {
        val current = getSnapshot()
        val nextReqs = current.requestsUsed + 1
        val nextTokens = current.tokensUsed + totalTokenCount.coerceAtLeast(0L)
        store.putValues(current.dateKeyPt, nextReqs, nextTokens, false)
        return QuotaSnapshot(
            dateKeyPt = current.dateKeyPt,
            requestsUsed = nextReqs,
            tokensUsed = nextTokens,
            hit429 = false,
            remainingPercent = computeRemainingPercent(nextReqs, nextTokens, false)
        )
    }

    @Synchronized
    fun recordRateLimit429(): QuotaSnapshot {
        val current = getSnapshot()
        val nextReqs = current.requestsUsed + 1
        store.putValues(current.dateKeyPt, nextReqs, current.tokensUsed, true)
        return QuotaSnapshot(
            dateKeyPt = current.dateKeyPt,
            requestsUsed = nextReqs,
            tokensUsed = current.tokensUsed,
            hit429 = true,
            remainingPercent = 0
        )
    }

    private fun computeRemainingPercent(requests: Int, tokens: Long, hit429: Boolean): Int {
        if (hit429) return 0
        val reqRemaining = (1.0 - (requests.toDouble() / DAILY_REQUEST_BUDGET.toDouble())).coerceIn(0.0, 1.0)
        val tokRemaining = (1.0 - (tokens.toDouble() / DAILY_TOKEN_BUDGET.toDouble())).coerceIn(0.0, 1.0)
        return (minOf(reqRemaining, tokRemaining) * 100.0).roundToInt().coerceIn(0, 100)
    }
}
