package com.savyor.app.data.local

import android.content.Context
import android.content.SharedPreferences

/**
 * Persistent preferences for Savyor's periodic unread-reel reminder system.
 */
class ReminderPreferences(private val store: KeyValueStore) {

    constructor(context: Context) : this(
        SharedPreferencesStore(
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        )
    )

    interface KeyValueStore {
        fun getBoolean(key: String, defaultValue: Boolean): Boolean
        fun putBoolean(key: String, value: Boolean)
        fun getInt(key: String, defaultValue: Int): Int
        fun putInt(key: String, value: Int)
        fun getLong(key: String, defaultValue: Long): Long
        fun putLong(key: String, value: Long)
    }

    private class SharedPreferencesStore(private val prefs: SharedPreferences) : KeyValueStore {
        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            prefs.getBoolean(key, defaultValue)

        override fun putBoolean(key: String, value: Boolean) {
            prefs.edit().putBoolean(key, value).apply()
        }

        override fun getInt(key: String, defaultValue: Int): Int =
            prefs.getInt(key, defaultValue)

        override fun putInt(key: String, value: Int) {
            prefs.edit().putInt(key, value).apply()
        }

        override fun getLong(key: String, defaultValue: Long): Long =
            prefs.getLong(key, defaultValue)

        override fun putLong(key: String, value: Long) {
            prefs.edit().putLong(key, value).apply()
        }
    }

    class InMemoryKeyValueStore : KeyValueStore {
        private val booleans = mutableMapOf<String, Boolean>()
        private val ints = mutableMapOf<String, Int>()
        private val longs = mutableMapOf<String, Long>()

        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            booleans[key] ?: defaultValue

        override fun putBoolean(key: String, value: Boolean) {
            booleans[key] = value
        }

        override fun getInt(key: String, defaultValue: Int): Int =
            ints[key] ?: defaultValue

        override fun putInt(key: String, value: Int) {
            ints[key] = value
        }

        override fun getLong(key: String, defaultValue: Long): Long =
            longs[key] ?: defaultValue

        override fun putLong(key: String, value: Long) {
            longs[key] = value
        }
    }

    companion object {
        const val PREFS_NAME = "savyor_reminder_prefs"

        val VALID_INTERVAL_HOURS = listOf(12, 24, 48, 72, 168)
        const val DEFAULT_INTERVAL_HOURS = 24
        const val DEFAULT_PREFERRED_HOUR = 19

        private const val KEY_ENABLED = "reminder_enabled"
        private const val KEY_INTERVAL_HOURS = "reminder_interval_hours"
        private const val KEY_PREFERRED_HOUR = "reminder_preferred_hour"
        private const val KEY_INCLUDE_STARRED_ONLY = "reminder_include_starred_only"
        private const val KEY_QUIET_HOURS_ENABLED = "reminder_quiet_hours_enabled"
        private const val KEY_LAST_REMINDER_SENT_MS = "reminder_last_sent_ms"
        private const val KEY_SNOOZED_UNTIL_MS = "reminder_snoozed_until_ms"

        fun normalizeIntervalHours(hours: Int): Int {
            if (hours in VALID_INTERVAL_HOURS) return hours
            return VALID_INTERVAL_HOURS.minByOrNull { kotlin.math.abs(it - hours) } ?: DEFAULT_INTERVAL_HOURS
        }

        fun formatIntervalLabel(hours: Int): String = when (normalizeIntervalHours(hours)) {
            12 -> "Every 12 hours"
            24 -> "Daily"
            48 -> "Every 2 days"
            72 -> "Every 3 days"
            168 -> "Weekly"
            else -> "Every $hours hours"
        }

        fun formatPreferredHourLabel(hour: Int): String {
            val h = hour.coerceIn(0, 23)
            return when {
                h == 0 -> "12:00 AM"
                h < 12 -> "$h:00 AM"
                h == 12 -> "12:00 PM"
                else -> "${h - 12}:00 PM"
            }
        }
    }

    var enabled: Boolean
        get() = store.getBoolean(KEY_ENABLED, false)
        set(value) = store.putBoolean(KEY_ENABLED, value)

    var intervalHours: Int
        get() = normalizeIntervalHours(store.getInt(KEY_INTERVAL_HOURS, DEFAULT_INTERVAL_HOURS))
        set(value) = store.putInt(KEY_INTERVAL_HOURS, normalizeIntervalHours(value))

    var preferredHour: Int
        get() = store.getInt(KEY_PREFERRED_HOUR, DEFAULT_PREFERRED_HOUR).coerceIn(0, 23)
        set(value) = store.putInt(KEY_PREFERRED_HOUR, value.coerceIn(0, 23))

    var includeStarredOnly: Boolean
        get() = store.getBoolean(KEY_INCLUDE_STARRED_ONLY, false)
        set(value) = store.putBoolean(KEY_INCLUDE_STARRED_ONLY, value)

    var quietHoursEnabled: Boolean
        get() = store.getBoolean(KEY_QUIET_HOURS_ENABLED, true)
        set(value) = store.putBoolean(KEY_QUIET_HOURS_ENABLED, value)

    var lastReminderSentMs: Long
        get() = store.getLong(KEY_LAST_REMINDER_SENT_MS, 0L)
        set(value) = store.putLong(KEY_LAST_REMINDER_SENT_MS, value.coerceAtLeast(0L))

    var snoozedUntilMs: Long
        get() = store.getLong(KEY_SNOOZED_UNTIL_MS, 0L)
        set(value) = store.putLong(KEY_SNOOZED_UNTIL_MS, value.coerceAtLeast(0L))

    fun isSnoozed(nowMs: Long = System.currentTimeMillis()): Boolean {
        return snoozedUntilMs > nowMs
    }

    fun snoozeForHours(hours: Int = 24, nowMs: Long = System.currentTimeMillis()) {
        val safeHours = hours.coerceAtLeast(1).toLong()
        snoozedUntilMs = nowMs + safeHours * 3_600_000L
    }

    fun clearSnooze() {
        snoozedUntilMs = 0L
    }

    fun getIntervalLabel(): String = formatIntervalLabel(intervalHours)

    fun getPreferredHourLabel(): String = formatPreferredHourLabel(preferredHour)
}
