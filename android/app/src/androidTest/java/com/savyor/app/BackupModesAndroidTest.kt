package com.savyor.app

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.savyor.app.data.local.BackupRestoreManager
import com.savyor.app.data.local.SavyorDatabase
import com.savyor.app.data.local.entity.ReelEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class BackupModesAndroidTest {

    @Test
    fun notesOnlyAndFullBackupExportRestoreAndRejectZipSlip(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = SavyorDatabase.getInstance(context)
        val sc = "BACKUP_MODES_1"
        db.reelDao().deleteByShortcode(sc)

        val snapDir = File(context.filesDir, "snapshots/$sc").apply { mkdirs() }
        val thumb = File(snapDir, "thumb.webp").apply { writeBytes("WEBP_SAMPLE".toByteArray()) }

        db.reelDao().insert(
            ReelEntity(
                shortcode = sc,
                originalUrl = "https://www.instagram.com/reel/$sc/",
                cleanUrl = "https://www.instagram.com/reel/$sc/",
                title = "Backup Mode Reel",
                userNote = "Preserved note",
                thumbnailPath = thumb.absolutePath,
                processingState = "COMPLETED"
            )
        )

        // 1. Notes-only export (.zip) must exclude snapshots/
        val notesOnlyZip = File(context.cacheDir, "notes_only_${System.currentTimeMillis()}.zip")
        val notesRes = BackupRestoreManager.exportBackup(context, Uri.fromFile(notesOnlyZip), includeSnapshots = false)
        assertTrue(notesRes.isSuccess)
        assertEquals(0, notesRes.getOrThrow().snapshotCount)
        ZipInputStream(notesOnlyZip.inputStream()).use { zis ->
            val names = mutableListOf<String>()
            var e = zis.nextEntry
            while (e != null) {
                names.add(e.name)
                e = zis.nextEntry
            }
            assertTrue(names.contains("database/savyor.db"))
            assertFalse(names.any { it.startsWith("snapshots/") })
        }

        // 2. Full backup export (.zip) must include snapshots/
        val fullZip = File(context.cacheDir, "full_backup_${System.currentTimeMillis()}.zip")
        val fullRes = BackupRestoreManager.exportBackup(context, Uri.fromFile(fullZip), includeSnapshots = true)
        assertTrue(fullRes.isSuccess)
        assertTrue(fullRes.getOrThrow().snapshotCount >= 1)

        // 3. Simulate wipe & restore Notes-only backup
        db.reelDao().deleteByShortcode(sc)
        thumb.delete()
        val restoreNotes = BackupRestoreManager.importBackup(context, Uri.fromFile(notesOnlyZip))
        assertTrue(restoreNotes.isSuccess)
        assertNotNull(SavyorDatabase.getInstance(context).reelDao().getReelByShortcode(sc))
        assertFalse(thumb.exists())

        // 4. Restore Full backup -> snapshot restored too
        SavyorDatabase.getInstance(context).reelDao().deleteByShortcode(sc)
        val restoreFull = BackupRestoreManager.importBackup(context, Uri.fromFile(fullZip))
        assertTrue(restoreFull.isSuccess)
        assertNotNull(SavyorDatabase.getInstance(context).reelDao().getReelByShortcode(sc))
        assertTrue(thumb.exists())

        // 5. Reject Zip Slip archive
        val evilZip = File(context.cacheDir, "evil_slip_${System.currentTimeMillis()}.zip")
        ZipOutputStream(FileOutputStream(evilZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../../outside.txt"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
        }
        val evilRes = BackupRestoreManager.importBackup(context, Uri.fromFile(evilZip))
        assertTrue(evilRes.isFailure)

        // Cleanup
        SavyorDatabase.getInstance(context).reelDao().deleteByShortcode(sc)
        snapDir.deleteRecursively()
        notesOnlyZip.delete()
        fullZip.delete()
        evilZip.delete()
    }
}
