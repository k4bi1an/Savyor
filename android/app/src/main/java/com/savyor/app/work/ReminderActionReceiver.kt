package com.savyor.app.work

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.savyor.app.data.local.ReminderPreferences
import com.savyor.app.data.local.SavyorDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Handles notification action buttons ('Mark Reviewed', 'Snooze 24h') for periodic reminders.
 */
class ReminderActionReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "ReminderActionReceiver"

        const val ACTION_MARK_REVIEWED = "com.savyor.app.ACTION_PERIODIC_REMINDER_MARK_REVIEWED"
        const val ACTION_SNOOZE_24H = "com.savyor.app.ACTION_PERIODIC_REMINDER_SNOOZE_24H"

        const val EXTRA_SHORTCODE = "extra_shortcode"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

        suspend fun handleAction(
            db: SavyorDatabase,
            prefs: ReminderPreferences,
            action: String?,
            shortcode: String,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean {
            return when (action) {
                ACTION_MARK_REVIEWED -> {
                    if (shortcode.isBlank()) return false
                    db.reelDao().updateStatus(shortcode, "REVIEWED")
                    true
                }
                ACTION_SNOOZE_24H -> {
                    prefs.snoozeForHours(hours = 24, nowMs = nowMs)
                    true
                }
                else -> false
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val shortcode = intent.getStringExtra(EXTRA_SHORTCODE).orEmpty()
        val notifId = intent.getIntExtra(
            EXTRA_NOTIFICATION_ID,
            ReminderWorker.REMINDER_NOTIFICATION_ID
        )

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val appContext = context.applicationContext
                val db = SavyorDatabase.getInstance(appContext)
                val prefs = ReminderPreferences(appContext)
                val handled = handleAction(db, prefs, action, shortcode)
                if (handled) {
                    val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.cancel(notifId)
                    Log.i(TAG, "Handled reminder action=$action shortcode=$shortcode")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed handling reminder action=$action: ${e.message}", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
