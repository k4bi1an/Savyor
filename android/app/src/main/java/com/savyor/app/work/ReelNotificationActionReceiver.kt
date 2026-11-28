package com.savyor.app.work

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.savyor.app.data.local.SavyorDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReelNotificationActionReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "ReelNotifAction"

        suspend fun handleAction(
            db: SavyorDatabase,
            action: String?,
            shortcode: String,
            context: Context? = null
        ): Boolean {
            if (shortcode.isBlank()) return false
            val reelDao = db.reelDao()
            return when (action) {
                ReelNotificationHelper.ACTION_FAVORITE -> {
                    reelDao.updateStarred(shortcode, true)
                    true
                }
                ReelNotificationHelper.ACTION_MARK_REVIEWED -> {
                    reelDao.updateStatus(shortcode, "REVIEWED")
                    true
                }
                ReelNotificationHelper.ACTION_REMIND_LATER,
                ReelNotificationHelper.ACTION_REMIND_AGAIN -> {
                    if (context != null) {
                        ReelReminderWorker.scheduleReminderFromSettings(context.applicationContext, shortcode)
                    }
                    true
                }
                ReelNotificationHelper.ACTION_REMIND_DISMISS -> {
                    true
                }
                ReelNotificationHelper.ACTION_REMIND_COMPLETED -> {
                    val existing = reelDao.getReelByShortcode(shortcode)
                    if (existing != null && existing.status.equals("UNREAD", ignoreCase = true)) {
                        reelDao.updateStatus(shortcode, "REVIEWED")
                    }
                    true
                }
                else -> false
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val shortcode = intent.getStringExtra(ReelNotificationHelper.EXTRA_SHORTCODE).orEmpty()
        val notifId = intent.getIntExtra(
            ReelNotificationHelper.EXTRA_NOTIFICATION_ID,
            ReelNotificationHelper.notificationIdFor(shortcode)
        )
        if (shortcode.isBlank()) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val appContext = context.applicationContext
                val db = SavyorDatabase.getInstance(appContext)
                val handled = handleAction(db, action, shortcode, appContext)
                if (handled) {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.cancel(notifId)
                    Log.i(TAG, "Applied notification action $action to $shortcode")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed handling notification action $action: ${e.message}", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
