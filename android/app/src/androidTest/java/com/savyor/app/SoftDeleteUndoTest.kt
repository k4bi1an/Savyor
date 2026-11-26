package com.savyor.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.SoftDeleteController
import com.savyor.app.data.local.entity.ReelEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SoftDeleteUndoTest {

    @Test
    fun undoRestoresReelAndTimerExpiryDeletesRoomRowAndSnapshots(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = SavyorDatabase.getInstance(context)
        val dao = db.reelDao()

        val scUndo = "SOFT_UNDO_1"
        val scExpire = "SOFT_EXPIRE_2"
        dao.deleteByShortcode(scUndo)
        dao.deleteByShortcode(scExpire)

        val snapExpireDir = File(context.filesDir, "snapshots/$scExpire").apply { mkdirs() }
        val snapExpireThumb = File(snapExpireDir, "thumb.webp").apply { writeBytes(ByteArray(64)) }

        dao.insert(
            ReelEntity(
                shortcode = scUndo,
                originalUrl = "https://www.instagram.com/reel/$scUndo/",
                cleanUrl = "https://www.instagram.com/reel/$scUndo/",
                title = "Undo Reel",
                processingState = "COMPLETED"
            )
        )
        dao.insert(
            ReelEntity(
                shortcode = scExpire,
                originalUrl = "https://www.instagram.com/reel/$scExpire/",
                cleanUrl = "https://www.instagram.com/reel/$scExpire/",
                title = "Expire Reel",
                thumbnailPath = snapExpireThumb.absolutePath,
                processingState = "COMPLETED"
            )
        )

        val controller = SoftDeleteController(
            scope = this,
            countdownSeconds = 6,
            tickDelayMs = 60L, // Fast deterministic tick representing 6-second countdown
            onCommitDelete = { sc ->
                File(context.filesDir, "snapshots/$sc").deleteRecursively()
                dao.deleteByShortcode(sc)
            }
        )

        // 1. Soft-delete scUndo -> hidden immediately, banner shows 6s, then Undo restores it
        controller.softDelete(scUndo, "Undo Reel")
        assertTrue(scUndo in controller.hiddenShortcodes.value)
        assertEquals(6, controller.banner.value?.secondsRemaining)
        delay(80L)
        assertTrue(controller.undo())
        assertFalse(scUndo in controller.hiddenShortcodes.value)
        assertNull(controller.banner.value)
        assertNotNull("Restored reel must still exist in Room", dao.getReelByShortcode(scUndo))

        // 2. Soft-delete scExpire and let timer expire -> Room row + snapshot dir deleted
        controller.softDelete(scExpire, "Expire Reel")
        assertTrue(scExpire in controller.hiddenShortcodes.value)
        delay(550L)

        assertNull("Expired soft-deleted reel must be removed from Room", dao.getReelByShortcode(scExpire))
        assertFalse("Expired snapshot directory must be deleted", snapExpireDir.exists())

        // Cleanup
        dao.deleteByShortcode(scUndo)
    }
}
