package com.savyor.app.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.savyor.app.R
import com.savyor.app.ui.MainActivity

object ReelNotificationHelper {

    const val CHANNEL_SAVED_ID = "savyor_saved_reels"
    const val CHANNEL_REMINDERS_ID = "savyor_reel_reminders"
    const val CHANNEL_UPDATES_ID = "savyor_app_updates"

    const val EXTRA_SHORTCODE = "extra_shortcode"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    const val ACTION_FAVORITE = "com.savyor.app.ACTION_NOTIFICATION_FAVORITE"
    const val ACTION_MARK_REVIEWED = "com.savyor.app.ACTION_NOTIFICATION_MARK_REVIEWED"
    const val ACTION_REMIND_LATER = "com.savyor.app.ACTION_NOTIFICATION_REMIND_LATER"

    const val ACTION_REMIND_DISMISS = "com.savyor.app.ACTION_REMINDER_DISMISS"
    const val ACTION_REMIND_AGAIN = "com.savyor.app.ACTION_REMINDER_AGAIN"
    const val ACTION_REMIND_COMPLETED = "com.savyor.app.ACTION_REMINDER_COMPLETED"

    private const val UPDATE_NOTIF_ID = 7701

    fun notificationIdFor(shortcode: String): Int = 5200 + (shortcode.hashCode() and 0x0FFF)
    fun reminderNotificationIdFor(shortcode: String): Int = 6200 + (shortcode.hashCode() and 0x0FFF)

    fun ensureSavedChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_SAVED_ID,
                "Saved Reel Notes",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Alerts when a saved Instagram Reel or post finishes analyzing"
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 90L, 60L, 90L)
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun ensureRemindersChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_REMINDERS_ID,
                "Saved Reel Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Scheduled reminders for saved Instagram Reels and posts"
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 120L, 70L, 120L)
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun ensureUpdatesChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_UPDATES_ID,
                "App Updates",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies when a new Savyor update is available on GitHub"
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildRoutePendingIntent(context: Context, requestCode: Int, route: String): PendingIntent {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", route)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildActionPendingIntent(
        context: Context,
        requestCode: Int,
        action: String,
        shortcode: String,
        notifId: Int
    ): PendingIntent {
        val intent = Intent(context, ReelNotificationActionReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_SHORTCODE, shortcode)
            putExtra(EXTRA_NOTIFICATION_ID, notifId)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun postReelSavedNotification(
        context: Context,
        shortcode: String,
        title: String,
        category: String,
        @Suppress("UNUSED_PARAMETER") summary: String = ""
    ) {
        ensureSavedChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notifId = notificationIdFor(shortcode)

        val contentPending = buildRoutePendingIntent(context, notifId, "detail/$shortcode")
        val favoritePending = buildActionPendingIntent(context, notifId * 10 + 1, ACTION_FAVORITE, shortcode, notifId)
        val reviewPending = buildActionPendingIntent(context, notifId * 10 + 2, ACTION_MARK_REVIEWED, shortcode, notifId)
        val remindLaterPending = buildActionPendingIntent(context, notifId * 10 + 3, ACTION_REMIND_LATER, shortcode, notifId)

        val displayTitle = title.ifBlank { "Saved Reel" }
        val subtitle = "Saved to $category"

        val notification = NotificationCompat.Builder(context, CHANNEL_SAVED_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(displayTitle)
            .setContentText(subtitle)
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .setVibrate(longArrayOf(0L, 90L, 60L, 90L))
            .addAction(0, "★ Favorite", favoritePending)
            .addAction(0, "Mark Reviewed", reviewPending)
            .addAction(0, "Remind Later", remindLaterPending)
            .build()

        runCatching { nm.notify(notifId, notification) }
    }

    fun postReminderNotification(
        context: Context,
        shortcode: String,
        title: String,
        category: String
    ) {
        ensureRemindersChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notifId = reminderNotificationIdFor(shortcode)

        val contentPending = buildRoutePendingIntent(context, notifId, "detail/$shortcode")
        val dismissPending = buildActionPendingIntent(context, notifId * 10 + 1, ACTION_REMIND_DISMISS, shortcode, notifId)
        val remindAgainPending = buildActionPendingIntent(context, notifId * 10 + 2, ACTION_REMIND_AGAIN, shortcode, notifId)
        val completedPending = buildActionPendingIntent(context, notifId * 10 + 3, ACTION_REMIND_COMPLETED, shortcode, notifId)

        val displayTitle = title.ifBlank { "Saved Reel Reminder" }
        val subtitle = "Reminder · Saved in $category"

        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(displayTitle)
            .setContentText(subtitle)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .setVibrate(longArrayOf(0L, 120L, 70L, 120L))
            .addAction(0, "Dismiss", dismissPending)
            .addAction(0, "Remind Again", remindAgainPending)
            .addAction(0, "Completed", completedPending)
            .build()

        runCatching { nm.notify(notifId, notification) }
    }

    fun postAppUpdateNotification(
        context: Context,
        versionName: String,
        releaseNotes: String
    ) {
        ensureUpdatesChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val contentPending = buildRoutePendingIntent(context, UPDATE_NOTIF_ID, "update")
        val summary = releaseNotes.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() }
            ?.take(100)
            ?: "Tap to view release notes and download."

        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Savyor v$versionName is available")
            .setContentText(summary)
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .build()

        runCatching { nm.notify(UPDATE_NOTIF_ID, notification) }
    }
}
