package com.savyor.app.work

import android.content.Context
import android.util.Log
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.savyor.app.data.local.ReminderPreferences
import com.savyor.app.data.local.SavyorDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Schedules and manages periodic unread-reel reminders via WorkManager.
 */
object ReminderScheduler {

    private const val TAG = "ReminderScheduler"
    const val WORK_NAME = "savyor_periodic_reel_reminder"
    const val WORK_TAG = "savyor_reminder"

    fun computeInitialDelayMs(
        preferredHour: Int,
        now: ZonedDateTime = ZonedDateTime.now()
    ): Long {
        val targetHour = preferredHour.coerceIn(0, 23)
        var target = now.toLocalDate()
            .atTime(targetHour, 0)
            .atZone(now.zone)

        if (!target.isAfter(now.plusMinutes(1))) {
            target = target.plusDays(1)
        }
        return Duration.between(now, target)
            .toMillis()
            .coerceAtLeast(60_000L)
    }

    fun syncSchedule(context: Context) {
        val appContext = context.applicationContext
        val prefs = ReminderPreferences(appContext)
        if (!prefs.enabled) {
            cancel(appContext)
            return
        }

        val intervalHours = prefs.intervalHours.toLong()
        val initialDelayMs = computeInitialDelayMs(prefs.preferredHour)

        val request = PeriodicWorkRequestBuilder<ReminderWorker>(intervalHours, TimeUnit.HOURS)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .addTag(WORK_TAG)
            .build()

        WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
        Log.i(
            TAG,
            "Scheduled periodic reminder every ${intervalHours}h (initialDelay=${initialDelayMs / 60_000L}m, preferredHour=${prefs.preferredHour})"
        )
    }

    fun scheduleOrUpdate(context: Context) = syncSchedule(context)

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
        Log.i(TAG, "Cancelled periodic reminder work")
    }

    fun snooze(context: Context, hours: Int = 24) {
        ReminderPreferences(context.applicationContext).snoozeForHours(hours)
    }

    /**
     * Immediately sends a reminder notification for Settings testing, bypassing quiet hours and interval checks.
     * Returns true once the notification has been dispatched.
     */
    suspend fun sendTestReminderNow(context: Context): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val prefs = ReminderPreferences(appContext)
        val reels = SavyorDatabase.getInstance(appContext).reelDao().getAllReelsOnce()
        val selection = ReminderWorker.selectHighlightReel(reels, prefs.includeStarredOnly)
        if (selection != null) {
            ReminderWorker.postDigestReminderNotification(appContext, selection)
        } else {
            ReminderWorker.postEmptyTestReminderNotification(appContext)
        }
        true
    }
}
