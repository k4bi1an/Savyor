package com.savyor.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.entity.ReelEntity
import com.savyor.app.work.ReelNotificationActionReceiver
import com.savyor.app.work.ReelNotificationHelper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationActionReceiverTest {

    @Test
    fun notificationQuickActionsUpdateStarredAndReviewedInRoom(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = SavyorDatabase.getInstance(context)
        val dao = db.reelDao()
        val sc = "NOTIF_ACT_1"
        dao.deleteByShortcode(sc)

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
                shortcode = sc
            )
        )
        assertTrue(dao.getReelByShortcode(sc)!!.isStarred)

        assertTrue(
            ReelNotificationActionReceiver.handleAction(
                db = db,
                action = ReelNotificationHelper.ACTION_MARK_REVIEWED,
                shortcode = sc
            )
        )
        assertEquals("REVIEWED", dao.getReelByShortcode(sc)!!.status)

        dao.deleteByShortcode(sc)
    }
}
