package com.savyor.app.work

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.savyor.app.data.local.BackupRestoreManager
import com.savyor.app.data.local.EncryptedSettingsManager
import com.savyor.app.data.local.SavyorDatabase
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class AutoBackupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "AutoBackupWorker"
        private const val UNIQUE_WORK_NAME = "savyor_weekly_auto_backup"
        private const val BACKUP_PREFIX = "savyor_auto_backup_"
        private const val MAX_BACKUPS_RETAINED = 3
        private const val TRASH_RETENTION_MS = 30L * 24L * 3600_000L

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(7, TimeUnit.DAYS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
        }

        fun selectExpiredBackupIds(
            entries: List<Pair<String, Long>>,
            retainCount: Int = MAX_BACKUPS_RETAINED
        ): List<String> {
            if (entries.size <= retainCount) return emptyList()
            return entries
                .sortedByDescending { it.second }
                .drop(retainCount)
                .map { it.first }
        }
    }

    override suspend fun doWork(): Result {
        // 1. Always purge expired trash older than 30 days
        runCatching {
            val cutoff = System.currentTimeMillis() - TRASH_RETENTION_MS
            SavyorDatabase.getInstance(applicationContext).reelDao().purgeExpiredTrash(cutoff)
        }

        val settings = EncryptedSettingsManager(applicationContext)
        if (!settings.autoBackupEnabled || settings.autoBackupTreeUri.isBlank()) {
            return Result.success()
        }

        return try {
            val treeUri = Uri.parse(settings.autoBackupTreeUri)
            val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)

            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val fileName = "$BACKUP_PREFIX$stamp.zip"
            val destUri = DocumentsContract.createDocument(
                applicationContext.contentResolver,
                parentDocUri,
                "application/zip",
                fileName
            ) ?: throw IllegalStateException("Could not create backup file in selected folder")

            val exportResult = BackupRestoreManager.exportBackup(
                context = applicationContext,
                destUri = destUri,
                includeSnapshots = true
            )
            if (exportResult.isFailure) {
                runCatching { DocumentsContract.deleteDocument(applicationContext.contentResolver, destUri) }
                throw exportResult.exceptionOrNull() ?: IllegalStateException("Auto-backup export failed")
            }

            val now = System.currentTimeMillis()
            settings.lastAutoBackupMs = now
            settings.lastBackupMs = now

            pruneOldBackups(treeUri, parentDocId)
            Log.i(TAG, "Auto-backup completed: $fileName")
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "Auto-backup failed: ${e.message}", e)
            Result.retry()
        }
    }

    private fun pruneOldBackups(treeUri: Uri, parentDocId: String) {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val found = mutableListOf<Pair<String, Long>>()
        applicationContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            while (cursor.moveToNext()) {
                val id = if (idIdx >= 0) cursor.getString(idIdx) else continue
                val name = if (nameIdx >= 0) cursor.getString(nameIdx) else ""
                val mod = if (modIdx >= 0) cursor.getLong(modIdx) else 0L
                if (name.startsWith(BACKUP_PREFIX) && name.endsWith(".zip")) {
                    found.add(id to mod)
                }
            }
        }
        val toDelete = selectExpiredBackupIds(found, MAX_BACKUPS_RETAINED)
        toDelete.forEach { docId ->
            runCatching {
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                DocumentsContract.deleteDocument(applicationContext.contentResolver, docUri)
            }
        }
    }
}
