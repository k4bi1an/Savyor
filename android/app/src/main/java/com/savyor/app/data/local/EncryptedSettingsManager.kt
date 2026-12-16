package com.savyor.app.data.local

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class EncryptedSettingsManager(private val context: Context) {

    private val prefs: SharedPreferences by lazy {
        try {
            val masterKey = MasterKey.Builder(context.applicationContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            EncryptedSharedPreferences.create(
                context.applicationContext,
                "savyor_secure_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            Log.w("EncryptedSettings", "EncryptedSharedPreferences initialization failed, falling back to standard prefs", e)
            context.applicationContext.getSharedPreferences("savyor_prefs_fallback", Context.MODE_PRIVATE)
        }
    }

    companion object {
        const val REMINDER_MODE_HOURS = "HOURS"
        const val REMINDER_MODE_DATETIME = "DATETIME"
        const val DEFAULT_GEMINI_MODEL_MODE = "gemini-3.5-flash-lite"
        val REMINDER_PRESET_HOURS = listOf(1, 6, 24)
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_AUTO_UPDATE_YTDLP = "auto_update_ytdlp"
        private const val KEY_FIRST_RUN_DONE = "first_run_done"
        private const val KEY_LAST_YTDLP_UPDATE_CHECK_MS = "last_ytdlp_update_check_ms"
        private const val KEY_LAST_BACKUP_MS = "last_backup_ms"
        private const val KEY_LIBRARY_VIEW_MODE = "library_view_mode"
        private const val KEY_LIBRARY_SORT_ORDER = "library_sort_order"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_YTDLP_INSTALLED_VERSION = "ytdlp_installed_version"
        private const val KEY_YTDLP_LATEST_VERSION = "ytdlp_latest_version"
        private const val KEY_YTDLP_LAST_CHECKED_EPOCH_MS = "ytdlp_last_checked_epoch_ms"
        private const val KEY_YTDLP_UPDATE_STATUS = "ytdlp_update_status"
        private const val KEY_GEMINI_MODEL_MODE = "gemini_model_mode"
        private const val KEY_LAST_APP_UPDATE_CHECK_MS = "last_app_update_check_ms"
        private const val KEY_DISMISSED_APP_UPDATE_VERSION = "dismissed_app_update_version"
        private const val KEY_SHOW_USE_WHEN_CUES = "show_use_when_cues"
        private const val KEY_HAS_COMPLETED_ONBOARDING = "has_completed_onboarding"
        private const val KEY_ONBOARDING_VERSION_CODE = "onboarding_seen_version_code"
        private const val KEY_SHARE_ANONYMOUS_DIAGNOSTICS = "share_anonymous_diagnostics"
        private const val KEY_REMINDER_DELAY_HOURS = "reminder_delay_hours"
        private const val KEY_REMINDER_MODE = "reminder_mode"
        private const val KEY_REMINDER_TARGET_EPOCH_MS = "reminder_target_epoch_ms"
        private const val KEY_LAST_DAILY_UPDATE_CHECK_DATE = "last_daily_update_check_date"
        private const val KEY_LAST_NOTIFIED_APP_UPDATE_VERSION = "last_notified_app_update_version"
        private const val KEY_LAST_SEEN_VERSION_CODE = "last_seen_version_code"
        private const val KEY_AUTO_BACKUP_ENABLED = "auto_backup_enabled"
        private const val KEY_AUTO_BACKUP_TREE_URI = "auto_backup_tree_uri"
        private const val KEY_LAST_AUTO_BACKUP_MS = "last_auto_backup_ms"
    }

    var geminiApiKey: String
        get() = prefs.getString(KEY_GEMINI_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_GEMINI_API_KEY, value.trim()).apply()

    var isWifiOnly: Boolean
        get() = prefs.getBoolean(KEY_WIFI_ONLY, false)
        set(value) = prefs.edit().putBoolean(KEY_WIFI_ONLY, value).apply()

    var autoUpdateYtDlp: Boolean
        get() = prefs.getBoolean(KEY_AUTO_UPDATE_YTDLP, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_UPDATE_YTDLP, value).apply()

    var isFirstRunDone: Boolean
        get() = prefs.getBoolean(KEY_FIRST_RUN_DONE, false)
        set(value) = prefs.edit().putBoolean(KEY_FIRST_RUN_DONE, value).apply()

    var lastYtDlpUpdateCheckMs: Long
        get() = prefs.getLong(KEY_LAST_YTDLP_UPDATE_CHECK_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_YTDLP_UPDATE_CHECK_MS, value).apply()

    var lastBackupMs: Long
        get() = prefs.getLong(KEY_LAST_BACKUP_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_BACKUP_MS, value).apply()

    var libraryViewMode: String
        get() = prefs.getString(KEY_LIBRARY_VIEW_MODE, "GRID") ?: "GRID"
        set(value) = prefs.edit().putString(KEY_LIBRARY_VIEW_MODE, value).apply()

    var librarySortOrder: String
        get() = prefs.getString(KEY_LIBRARY_SORT_ORDER, "NEWEST") ?: "NEWEST"
        set(value) = prefs.edit().putString(KEY_LIBRARY_SORT_ORDER, value).apply()

    var themeMode: String
        get() {
            val raw = prefs.getString(KEY_THEME_MODE, "SYSTEM") ?: "SYSTEM"
            return when (raw.uppercase()) {
                "OBSIDIAN" -> "DARK"
                "PORCELAIN" -> "LIGHT"
                else -> raw
            }
        }
        set(value) = prefs.edit().putString(KEY_THEME_MODE, value).apply()

    var ytDlpInstalledVersion: String
        get() = prefs.getString(KEY_YTDLP_INSTALLED_VERSION, "") ?: ""
        set(value) = prefs.edit().putString(KEY_YTDLP_INSTALLED_VERSION, value).apply()

    var ytDlpLatestVersion: String
        get() = prefs.getString(KEY_YTDLP_LATEST_VERSION, "") ?: ""
        set(value) = prefs.edit().putString(KEY_YTDLP_LATEST_VERSION, value).apply()

    var ytDlpLastCheckedEpochMs: Long
        get() = prefs.getLong(KEY_YTDLP_LAST_CHECKED_EPOCH_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_YTDLP_LAST_CHECKED_EPOCH_MS, value).apply()

    var ytDlpUpdateStatus: String
        get() = prefs.getString(KEY_YTDLP_UPDATE_STATUS, "UNKNOWN") ?: "UNKNOWN"
        set(value) = prefs.edit().putString(KEY_YTDLP_UPDATE_STATUS, value).apply()

    var geminiModelMode: String
        get() {
            val raw = prefs.getString(KEY_GEMINI_MODEL_MODE, DEFAULT_GEMINI_MODEL_MODE)
                ?: DEFAULT_GEMINI_MODEL_MODE
            return if (raw.equals("gemini-4-hydrogen", ignoreCase = true)) "AUTO" else raw
        }
        set(value) {
            val sanitized = if (value.equals("gemini-4-hydrogen", ignoreCase = true)) "AUTO" else value
            prefs.edit().putString(KEY_GEMINI_MODEL_MODE, sanitized).apply()
        }

    var lastAppUpdateCheckMs: Long
        get() = prefs.getLong(KEY_LAST_APP_UPDATE_CHECK_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_APP_UPDATE_CHECK_MS, value).apply()

    var dismissedAppUpdateVersion: String
        get() = prefs.getString(KEY_DISMISSED_APP_UPDATE_VERSION, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DISMISSED_APP_UPDATE_VERSION, value).apply()

    var showUseWhenCues: Boolean
        get() = prefs.getBoolean(KEY_SHOW_USE_WHEN_CUES, false)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_USE_WHEN_CUES, value).apply()

    var onboardingSeenVersionCode: Int
        get() = prefs.getInt(KEY_ONBOARDING_VERSION_CODE, 0)
        set(value) = prefs.edit().putInt(KEY_ONBOARDING_VERSION_CODE, value).apply()

    var hasCompletedOnboarding: Boolean
        get() = prefs.getBoolean(KEY_HAS_COMPLETED_ONBOARDING, false) &&
            onboardingSeenVersionCode >= com.savyor.app.BuildConfig.VERSION_CODE
        set(value) {
            prefs.edit()
                .putBoolean(KEY_HAS_COMPLETED_ONBOARDING, value)
                .putInt(
                    KEY_ONBOARDING_VERSION_CODE,
                    if (value) com.savyor.app.BuildConfig.VERSION_CODE else 0
                )
                .apply()
        }

    var shareAnonymousDiagnostics: Boolean
        get() = prefs.getBoolean(KEY_SHARE_ANONYMOUS_DIAGNOSTICS, false)
        set(value) = prefs.edit().putBoolean(KEY_SHARE_ANONYMOUS_DIAGNOSTICS, value).apply()

    var reminderDelayHours: Int
        get() = prefs.getInt(KEY_REMINDER_DELAY_HOURS, 6).coerceIn(1, 168)
        set(value) = prefs.edit().putInt(KEY_REMINDER_DELAY_HOURS, value.coerceIn(1, 168)).apply()

    var reminderMode: String
        get() = prefs.getString(KEY_REMINDER_MODE, "HOURS") ?: "HOURS"
        set(value) = prefs.edit().putString(KEY_REMINDER_MODE, if (value == "DATETIME") "DATETIME" else "HOURS").apply()

    var reminderTargetEpochMs: Long
        get() = prefs.getLong(KEY_REMINDER_TARGET_EPOCH_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_REMINDER_TARGET_EPOCH_MS, value.coerceAtLeast(0L)).apply()

    var lastDailyUpdateCheckDate: String
        get() = prefs.getString(KEY_LAST_DAILY_UPDATE_CHECK_DATE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_DAILY_UPDATE_CHECK_DATE, value).apply()

    var lastNotifiedAppUpdateVersion: String
        get() = prefs.getString(KEY_LAST_NOTIFIED_APP_UPDATE_VERSION, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_NOTIFIED_APP_UPDATE_VERSION, value).apply()

    var lastSeenVersionCode: Int
        get() = prefs.getInt(KEY_LAST_SEEN_VERSION_CODE, 0)
        set(value) = prefs.edit().putInt(KEY_LAST_SEEN_VERSION_CODE, value).apply()

    fun computeReminderDelayMs(nowMs: Long = System.currentTimeMillis()): Long {
        if (reminderMode == "DATETIME" && reminderTargetEpochMs > 0L) {
            var delta = reminderTargetEpochMs - nowMs
            // If chosen date/time already passed, remind at the same time tomorrow
            while (delta <= 60_000L) {
                delta += 24L * 3600_000L
            }
            return delta
        }
        return reminderDelayHours.toLong() * 3600_000L
    }

    fun getReminderDisplayLabel(): String {
        if (reminderMode == "DATETIME" && reminderTargetEpochMs > 0L) {
            val fmt = java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault())
            return fmt.format(java.util.Date(reminderTargetEpochMs))
        }
        val h = reminderDelayHours
        return if (h == 1) "1 hour" else "$h hours"
    }

    fun isApiKeyConfigured(): Boolean = geminiApiKey.isNotBlank()

    var autoBackupEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_BACKUP_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_BACKUP_ENABLED, value).apply()

    var autoBackupTreeUri: String
        get() = prefs.getString(KEY_AUTO_BACKUP_TREE_URI, "") ?: ""
        set(value) = prefs.edit().putString(KEY_AUTO_BACKUP_TREE_URI, value).apply()

    var lastAutoBackupMs: Long
        get() = prefs.getLong(KEY_LAST_AUTO_BACKUP_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_AUTO_BACKUP_MS, value).apply()

    fun getMaskedApiKey(): String {
        val key = geminiApiKey
        return when {
            key.isBlank() -> "Not configured"
            key.length <= 8 -> "••••••••"
            else -> "${key.take(6)}••••••••${key.takeLast(4)}"
        }
    }

    fun clear() {
        prefs.edit().clear().apply()
    }
}
