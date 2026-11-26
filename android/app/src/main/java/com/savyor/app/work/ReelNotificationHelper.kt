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
    const val EXTRA_SHORTCODE = "extra_shortcode"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    const val ACTION_FAVORITE = "com.savyor.app.ACTION_NOTIFICATION_FAVORITE"
    const val ACTION_MARK_REVIEWED = "com.savyor.app.ACTION_NOTIFICATION_MARK_REVIEWED"

    fun notificationIdFor(shortcode: String): Int = 5200 + (shortcode.hashCode() and 0x0FFF)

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

    fun postReelSavedNotification(
        context: Context,
        shortcode: String,
        title: String,
        category: String,
        summary: String
    ) {
        ensureSavedChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val notifId = notificationIdFor(shortcode)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", "detail/$shortcode")
        }
        val contentPending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val favoriteIntent = Intent(context, ReelNotificationActionReceiver::class.java).apply {
            action = ACTION_FAVORITE
            putExtra(EXTRA_SHORTCODE, shortcode)
            putExtra(EXTRA_NOTIFICATION_ID, notifId)
        }
        val favoritePending = PendingIntent.getBroadcast(
            context,
            notifId * 10 + 1,
            favoriteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val reviewIntent = Intent(context, ReelNotificationActionReceiver::class.java).apply {
            action = ACTION_MARK_REVIEWED
            putExtra(EXTRA_SHORTCODE, shortcode)
            putExtra(EXTRA_NOTIFICATION_ID, notifId)
        }
        val reviewPending = PendingIntent.getBroadcast(
            context,
            notifId * 10 + 2,
            reviewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val displayTitle = title.ifBlank { "Saved Reel" }
        val subtitle = "Saved to $category"
        val bigText = if (summary.isNotBlank()) "$subtitle\n$summary" else subtitle

        val notification = NotificationCompat.Builder(context, CHANNEL_SAVED_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(displayTitle)
            .setContentText(subtitle)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .setVibrate(longArrayOf(0L, 90L, 60L, 90L))
            .addAction(0, "★ Favorite", favoritePending)
            .addAction(0, "Mark Reviewed", reviewPending)
            .build()

        runCatching { nm.notify(notifId, notification) }
    }
}
