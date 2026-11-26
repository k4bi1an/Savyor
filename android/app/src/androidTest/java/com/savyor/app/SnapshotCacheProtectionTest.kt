package com.savyor.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.savyor.app.data.local.SnapshotCacheManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SnapshotCacheProtectionTest {

    @Test
    fun clearSnapshotsCacheDeletesMomentsAndPreservesCoverThumbnails() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testFilesDir = File(context.cacheDir, "snap_protect_test_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val reelA = File(testFilesDir, "snapshots/REEL_A").apply { mkdirs() }
            val reelB = File(testFilesDir, "snapshots/REEL_B").apply { mkdirs() }

            val thumbA = File(reelA, "thumb.webp").apply { writeBytes(ByteArray(300) { 1 }) }
            val thumbB = File(reelB, "thumb.webp").apply { writeBytes(ByteArray(350) { 2 }) }
            val momentA1 = File(reelA, "moment_0_4s.webp").apply { writeBytes(ByteArray(500) { 3 }) }
            val momentA2 = File(reelA, "moment_1_9s.webp").apply { writeBytes(ByteArray(500) { 4 }) }
            val momentB1 = File(reelB, "moment_0_6s.webp").apply { writeBytes(ByteArray(500) { 5 }) }

            val deletedCount = SnapshotCacheManager.clearMomentSnapshotsPreservingCovers(testFilesDir)

            assertEquals(3, deletedCount)
            assertFalse("momentA1 must be deleted", momentA1.exists())
            assertFalse("momentA2 must be deleted", momentA2.exists())
            assertFalse("momentB1 must be deleted", momentB1.exists())
            assertTrue("thumbA cover thumbnail MUST remain intact", thumbA.exists() && thumbA.length() == 300L)
            assertTrue("thumbB cover thumbnail MUST remain intact", thumbB.exists() && thumbB.length() == 350L)
        } finally {
            testFilesDir.deleteRecursively()
        }
    }
}
