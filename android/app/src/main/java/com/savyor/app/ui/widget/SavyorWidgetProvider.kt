package com.savyor.app.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.savyor.app.R
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SavyorWidgetProvider : AppWidgetProvider() {

    companion object {
        fun refreshAll(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(ComponentName(appContext, SavyorWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                val intent = Intent(appContext, SavyorWidgetProvider::class.java).apply {
                    action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                }
                appContext.sendBroadcast(intent)
            }
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val reels = SavyorDatabase.getInstance(context.applicationContext)
                    .reelDao()
                    .getAllReelsOnce()
                val unread = reels.filter {
                    it.status.equals("UNREAD", ignoreCase = true) &&
                        it.processingState == "COMPLETED"
                }
                val highlight = unread.firstOrNull { it.isStarred } ?: unread.firstOrNull()
                    ?: reels.firstOrNull { it.processingState == "COMPLETED" }

                val unreadLabel = if (unread.isEmpty()) "All caught up" else "${unread.size} unread"
                val titleText = highlight?.title?.ifBlank { "Saved Reel" }
                    ?: "Save your first Instagram Reel"
                val cueText = highlight?.useWhen?.takeIf { it.isNotBlank() }
                    ?: highlight?.summary?.takeIf { it.isNotBlank() }
                    ?: "Tap + Save to capture a reel link"

                for (widgetId in appWidgetIds) {
                    val views = RemoteViews(context.packageName, R.layout.widget_savyor)
                    views.setTextViewText(R.id.widget_unread_badge, unreadLabel)
                    views.setTextViewText(R.id.widget_reel_title, titleText)
                    views.setTextViewText(R.id.widget_reel_cue, cueText)

                    val openIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        if (highlight != null) {
                            putExtra("navigate_to", "detail/${highlight.shortcode}")
                            putExtra("shortcode", highlight.shortcode)
                        }
                    }
                    val openPending = PendingIntent.getActivity(
                        context,
                        widgetId * 10 + 1,
                        openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_root, openPending)

                    val saveIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra("open_save_dialog", true)
                    }
                    val savePending = PendingIntent.getActivity(
                        context,
                        widgetId * 10 + 2,
                        saveIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_save_button, savePending)

                    appWidgetManager.updateAppWidget(widgetId, views)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
