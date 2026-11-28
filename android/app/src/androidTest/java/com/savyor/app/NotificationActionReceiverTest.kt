package com.savyor.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.work.ReelNotificationActionReceiver
import com.savyor.app.work.ReelNotificationHelper
import com.savyor.app.work.ReelReminderWorker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationActionReceiverTest {

    @Test
    fun notificationQuickActionsUpdateStarredAndReviewedAndScheduleReminderInRoom(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = SavyorDatabase.getInstance(context)
        val dao = db.reelDao()
        val sc = "NOTIF_ACT_1"
        dao.deleteByShortcode(sc)

        val settings = EncryptedSettingsManager(context)
        settings.reminderDelayHours = 8
        assertEquals(8, settings.reminderDelayHours)

        dao.insert(
            ReelEntity(
                shortcode = sc,
                originalUrl = "https://www.instagram.com/reel/$sc/",
                cleanUrl = "https://www.instagram.com/reel/$sc/",
                title = "Notification Action Test",
                status = "UNREAD",
                isStarred = false,
                processingState = "COMPLETED"
            )
        )

        assertTrue(
            ReelNotificationActionReceiver.handleAction(
                db = db,
                action = ReelNotificationHelper.ACTION_FAVORITE,
                shortcode = sc,
                context = context
            )
        )
        assertTrue(dao.getReelByShortcode(sc)!!.isStarred)

        assertTrue(
            ReelNotificationActionReceiver.handleAction(
                db = db,
                action = ReelNotificationHelper.ACTION_MARK_REVIEWED,
                shortcode = sc,
                context = context
            )
        )
        assertEquals("REVIEWED", dao.getReelByShortcode(sc)!!.status)

        assertTrue(
            ReelNotificationActionReceiver.handleAction(
                db = db,
                action = ReelNotificationHelper.ACTION_REMIND_LATER,
                shortcode = sc,
                context = context
            )
        )
        val workInfos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(ReelReminderWorker.uniqueWorkName(sc))
            .get()
        assertTrue(workInfos.any { it.state == WorkInfo.State.ENQUEUED })
        WorkManager.getInstance(context).cancelUniqueWork(ReelReminderWorker.uniqueWorkName(sc))

        // Reset back to UNREAD and test reminder notification Completed / Remind Again / Dismiss actions
        dao.updateStatus(sc, "UNREAD")
        assertTrue(
            ReelNotificationActionReceiver.handleAction(
                db = db,
                action = ReelNotificationHelper.ACTION_REMIND_AGAIN,
                shortcode = sc,
                context = context
            )
        )
        val againWork = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(ReelReminderWorker.uniqueWorkName(sc))
            .get()
        assertTrue(againWork.any { it.state == WorkInfo.State.ENQUEUED })
        WorkManager.getInstance(context).cancelUniqueWork(ReelReminderWorker.uniqueWorkName(sc))

        assertTrue(
            ReelNotificationActionReceiver.handleAction(
                db = db,
                action = ReelNotificationHelper.ACTION_REMIND_COMPLETED,
                shortcode = sc,
                context = context
            )
        )
        assertEquals("REVIEWED", dao.getReelByShortcode(sc)!!.status)

        // Already TRIED should remain TRIED when Completed is tapped
        dao.updateStatus(sc, "TRIED")
        assertTrue(
            ReelNotificationActionReceiver.handleAction(
                db = db,
                action = ReelNotificationHelper.ACTION_REMIND_COMPLETED,
                shortcode = sc,
                context = context
            )
        )
        assertEquals("TRIED", dao.getReelByShortcode(sc)!!.status)

        assertTrue(
            ReelNotificationActionReceiver.handleAction(
                db = db,
                action = ReelNotificationHelper.ACTION_REMIND_DISMISS,
                shortcode = sc,
                context = context
            )
        )

        // Check custom datetime delay computation
        settings.reminderMode = EncryptedSettingsManager.REMINDER_MODE_DATETIME
        settings.reminderTargetEpochMs = System.currentTimeMillis() + 3_600_000L
        assertTrue(settings.computeReminderDelayMs() >= 3_500_000L)

        dao.deleteByShortcode(sc)
    }
}
