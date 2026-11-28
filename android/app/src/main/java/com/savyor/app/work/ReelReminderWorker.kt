package com.savyor.app.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.SavyorDatabase
import java.util.concurrent.TimeUnit

class ReelReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val KEY_SHORTCODE = "shortcode"
        private const val TAG = "ReelReminderWorker"

        fun uniqueWorkName(shortcode: String): String = "reel_reminder_$shortcode"

        fun scheduleReminder(context: Context, shortcode: String, delayHours: Int) {
            val safeHours = delayHours.coerceIn(1, 168).toLong()
            scheduleReminderDelayMs(context, shortcode, safeHours * 3600_000L)
        }

        fun scheduleReminderFromSettings(context: Context, shortcode: String) {
            val delayMs = EncryptedSettingsManager(context.applicationContext).computeReminderDelayMs()
            scheduleReminderDelayMs(context, shortcode, delayMs)
        }

        fun scheduleReminderDelayMs(context: Context, shortcode: String, delayMs: Long) {
            val safeDelayMs = delayMs.coerceAtLeast(60_000L)
            val request = OneTimeWorkRequestBuilder<ReelReminderWorker>()
                .setInitialDelay(safeDelayMs, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(KEY_SHORTCODE to shortcode))
                .addTag("reel_reminder")
                .addTag("reel_reminder_$shortcode")
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                uniqueWorkName(shortcode),
                ExistingWorkPolicy.REPLACE,
                request
            )
            Log.i(TAG, "Scheduled reminder for $shortcode in ${safeDelayMs / 60_000L}m")
        }
    }

    override suspend fun doWork(): Result {
        val shortcode = inputData.getString(KEY_SHORTCODE) ?: return Result.failure()
        val db = SavyorDatabase.getInstance(applicationContext)
        val reel = db.reelDao().getReelByShortcode(shortcode) ?: run {
            Log.i(TAG, "Skipping reminder for deleted reel $shortcode")
            return Result.success()
        }

        // Push reminder even if the reel's status is already REVIEWED / TRIED / ARCHIVED (seen)
        ReelNotificationHelper.postReminderNotification(
            context = applicationContext,
            shortcode = shortcode,
            title = reel.title,
            category = reel.category
        )
        return Result.success()
    }
}
