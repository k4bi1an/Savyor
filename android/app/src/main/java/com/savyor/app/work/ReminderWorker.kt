package com.savyor.app.work

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.savyor.app.R
import com.savyor.app.data.local.ReminderPreferences
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.ui.MainActivity
import java.time.ZonedDateTime

data class ReminderSelection(
    val totalCount: Int,
    val starredCount: Int,
    val highlightReel: ReelEntity
)

data class ReminderNotificationContent(
    val title: String,
    val collapsedText: String,
    val expandedText: String,
    val shortcode: String
)

/**
 * Periodic background worker that reminds the user about unread/starred reels
 * while respecting quiet hours, snooze state, and minimum interval spacing.
 */
class ReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "ReminderWorker"
        const val REMINDER_NOTIFICATION_ID = 6901
        private const val QUIET_START_HOUR = 22
        private const val QUIET_END_HOUR = 8
        private const val INTERVAL_JITTER_TOLERANCE_MS = 15L * 60_000L

        fun isWithinQuietHours(hourOfDay: Int, quietHoursEnabled: Boolean): Boolean {
            if (!quietHoursEnabled) return false
            val h = hourOfDay.coerceIn(0, 23)
            return h >= QUIET_START_HOUR || h < QUIET_END_HOUR
        }

        fun shouldSendReminder(
            prefs: ReminderPreferences,
            now: ZonedDateTime = ZonedDateTime.now(),
            force: Boolean = false
        ): Boolean {
            if (force) return true
            if (!prefs.enabled) return false

            val nowMs = now.toInstant().toEpochMilli()
            if (prefs.isSnoozed(nowMs)) return false
            if (isWithinQuietHours(now.hour, prefs.quietHoursEnabled)) return false

            val lastSent = prefs.lastReminderSentMs
            if (lastSent > 0L) {
                val minGapMs = (prefs.intervalHours.toLong() * 3_600_000L - INTERVAL_JITTER_TOLERANCE_MS)
                    .coerceAtLeast(60_000L)
                if (nowMs - lastSent < minGapMs) return false
            }
            return true
        }

        fun selectHighlightReel(
            reels: List<ReelEntity>,
            includeStarredOnly: Boolean
        ): ReminderSelection? {
            val unread = reels.filter { reel ->
                reel.status.equals("UNREAD", ignoreCase = true) &&
                    (!includeStarredOnly || reel.isStarred)
            }
            if (unread.isEmpty()) return null

            val highlight = unread.sortedWith(
                compareByDescending<ReelEntity> { it.isStarred }
                    .thenBy { it.createdAt }
                    .thenBy { it.shortcode }
            ).first()

            return ReminderSelection(
                totalCount = unread.size,
                starredCount = unread.count { it.isStarred },
                highlightReel = highlight
            )
        }

        fun formatNotificationContent(selection: ReminderSelection): ReminderNotificationContent {
            val reel = selection.highlightReel
            val countLabel = if (selection.totalCount == 1) {
                "1 Unread Reel waiting"
            } else {
                "${selection.totalCount} Unread Reels waiting"
            }

            val highlightTitle = reel.title.trim().ifBlank { "Saved Reel" }
            val useWhen = reel.useWhen.trim()

            val collapsed = if (useWhen.isNotBlank()) {
                "$highlightTitle — $useWhen"
            } else if (reel.category.isNotBlank()) {
                "$highlightTitle · ${reel.category}"
            } else {
                highlightTitle
            }

            val expandedLines = buildList {
                val prefix = if (reel.isStarred) "★ " else ""
                add("$prefix$highlightTitle")
                if (useWhen.isNotBlank()) {
                    add("Use when: $useWhen")
                }
                if (selection.totalCount > 1) {
                    val remaining = selection.totalCount - 1
                    add("+$remaining more unread in your library")
                }
            }

            return ReminderNotificationContent(
                title = countLabel,
                collapsedText = collapsed,
                expandedText = expandedLines.joinToString("\n"),
                shortcode = reel.shortcode
            )
        }

        fun postDigestReminderNotification(
            context: Context,
            selection: ReminderSelection
        ) {
            ReelNotificationHelper.ensureRemindersChannel(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val content = formatNotificationContent(selection)
            val shortcode = content.shortcode

            val tapIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_to", "detail/$shortcode")
                putExtra("shortcode", shortcode)
            }
            val tapPendingIntent = PendingIntent.getActivity(
                context,
                REMINDER_NOTIFICATION_ID,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val markReviewedIntent = Intent(context, ReminderActionReceiver::class.java).apply {
                action = ReminderActionReceiver.ACTION_MARK_REVIEWED
                putExtra(ReminderActionReceiver.EXTRA_SHORTCODE, shortcode)
                putExtra(ReminderActionReceiver.EXTRA_NOTIFICATION_ID, REMINDER_NOTIFICATION_ID)
            }
            val markReviewedPending = PendingIntent.getBroadcast(
                context,
                REMINDER_NOTIFICATION_ID * 10 + 1,
                markReviewedIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val snoozeIntent = Intent(context, ReminderActionReceiver::class.java).apply {
                action = ReminderActionReceiver.ACTION_SNOOZE_24H
                putExtra(ReminderActionReceiver.EXTRA_SHORTCODE, shortcode)
                putExtra(ReminderActionReceiver.EXTRA_NOTIFICATION_ID, REMINDER_NOTIFICATION_ID)
            }
            val snoozePending = PendingIntent.getBroadcast(
                context,
                REMINDER_NOTIFICATION_ID * 10 + 2,
                snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, ReelNotificationHelper.CHANNEL_REMINDERS_ID)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle(content.title)
                .setContentText(content.collapsedText)
                .setStyle(NotificationCompat.BigTextStyle().bigText(content.expandedText))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(tapPendingIntent)
                .setVibrate(longArrayOf(0L, 120L, 70L, 120L))
                .addAction(0, "Mark Reviewed", markReviewedPending)
                .addAction(0, "Snooze 24h", snoozePending)
                .build()

            runCatching { nm.notify(REMINDER_NOTIFICATION_ID, notification) }
        }

        fun postEmptyTestReminderNotification(context: Context) {
            ReelNotificationHelper.ensureRemindersChannel(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val tapIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_to", "library")
            }
            val tapPendingIntent = PendingIntent.getActivity(
                context,
                REMINDER_NOTIFICATION_ID,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, ReelNotificationHelper.CHANNEL_REMINDERS_ID)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle("Reminders are active")
                .setContentText("0 unread reels right now — you'll be notified when new saves await review.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(tapPendingIntent)
                .build()

            runCatching { nm.notify(REMINDER_NOTIFICATION_ID, notification) }
        }
    }

    override suspend fun doWork(): Result {
        val appContext = applicationContext
        val prefs = ReminderPreferences(appContext)
        val now = ZonedDateTime.now()

        if (!shouldSendReminder(prefs, now = now, force = false)) {
            Log.d(TAG, "Skipping reminder (disabled, snoozed, quiet hours, or interval not elapsed)")
            return Result.success()
        }

        val allReels = SavyorDatabase.getInstance(appContext).reelDao().getAllReelsOnce()
        val selection = selectHighlightReel(allReels, prefs.includeStarredOnly)
        if (selection == null) {
            Log.d(TAG, "Skipping reminder: 0 eligible unread reels")
            return Result.success()
        }

        postDigestReminderNotification(appContext, selection)
        prefs.lastReminderSentMs = now.toInstant().toEpochMilli()
        Log.i(
            TAG,
            "Posted reminder for ${selection.highlightReel.shortcode} (${selection.totalCount} unread)"
        )
        return Result.success()
    }
}
