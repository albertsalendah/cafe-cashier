package com.albertsalendah.cafecashier.data

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.sqlite.db.SupportSQLiteDatabase
import com.albertsalendah.cafecashier.data.db.AppDatabase
import com.albertsalendah.cafecashier.domain.BACKUP_DATABASE_ENTRY
import com.albertsalendah.cafecashier.domain.BACKUP_FORMAT_VERSION
import com.albertsalendah.cafecashier.domain.BackupCheck
import com.albertsalendah.cafecashier.domain.BackupManifest
import com.albertsalendah.cafecashier.domain.BackupTooLargeException
import com.albertsalendah.cafecashier.domain.LostFigures
import com.albertsalendah.cafecashier.domain.PREVIOUS_IMAGES_FOLDER
import com.albertsalendah.cafecashier.domain.PreviousCopy
import com.albertsalendah.cafecashier.domain.RestoreComparison
import com.albertsalendah.cafecashier.domain.RestoreFigures
import com.albertsalendah.cafecashier.domain.RestoreNote
import com.albertsalendah.cafecashier.domain.RestorePerson
import com.albertsalendah.cafecashier.domain.STAGING_READY_MARKER
import com.albertsalendah.cafecashier.domain.checkBackup
import com.albertsalendah.cafecashier.domain.compareRestore
import com.albertsalendah.cafecashier.domain.deleteOldPreviousCopies
import com.albertsalendah.cafecashier.domain.formatRestoreNote
import com.albertsalendah.cafecashier.domain.latestPreviousCopy
import com.albertsalendah.cafecashier.domain.parseRestoreNote
import com.albertsalendah.cafecashier.domain.extractBackupZip
import com.albertsalendah.cafecashier.domain.writeBackupZip
import com.albertsalendah.cafecashier.domain.FolderFile
import com.albertsalendah.cafecashier.domain.backupFileName
import com.albertsalendah.cafecashier.domain.backupsToDelete
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.ZoneId

/** File name of the Room database inside the app's databases folder. */
const val DATABASE_FILE_NAME = "cafe_cashier.db"

/** Result of [BackupManager.stageRestore]. Nothing live has been touched in any case. */
sealed interface RestoreStage {
    /**
     * The file is a good backup, unzipped and checked. Show [comparison] (null if the numbers could not be
     * read), ask the user, then call confirmRestore().
     */
    data class Ready(val manifest: BackupManifest, val comparison: RestoreComparison?) : RestoreStage

    /** Not a backup of this app, or the database inside is damaged. */
    data object NotABackup : RestoreStage

    /** Made by a newer version of the app. */
    data object MadeByNewerApp : RestoreStage

    /** Made by an old test version whose database cannot be upgraded. */
    data object MadeByOldApp : RestoreStage

    /** The file could not be read or unzipped (damaged zip, too big, phone out of space...). */
    data object Failed : RestoreStage
}

/** The automatic backup that follows closing a book (Phase 5c), as the closing screen shows it. */
sealed interface AutoRun {
    /** Nothing started since the app opened. */
    data object Idle : AutoRun

    /** Writing the file into the Admin's folder. */
    data class Running(val folderName: String) : AutoRun

    data class Saved(val folderName: String) : AutoRun

    /** The folder is gone, no longer allowed, or the save failed. */
    data object Failed : AutoRun

    /** No folder has been chosen. */
    data object NoFolder : AutoRun
}

// Makes and checks backups (the zip layout: domain/BackupRules.kt and BackupZip.kt).
//
// Backup: the file goes wherever the user picked in the system "save as" screen, so no storage
// permission is needed. Restore is two steps: stageRestore() unzips and checks a picked file in a
// staging folder, and only after the user confirms, confirmRestore() marks it; the swap itself
// happens at the next app start, before the database is opened (see RestoreApplier).
class BackupManager(
    context: Context,
    private val database: AppDatabase,
    private val imagesDir: File
) {
    private val context = context.applicationContext

    /** Last backup time, the automatic-backup folder and its failure flag (per phone, not in a backup). */
    val status = BackupStatusStore(context)

    // One backup file is built at a time (they share the snapshot file), by hand or automatic.
    private val backupLock = Mutex()

    // The automatic backups run here, not in a screen's scope, so leaving the closing screen cannot cut one short.
    private val autoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _autoRun = MutableStateFlow<AutoRun>(AutoRun.Idle)
    val autoRun: StateFlow<AutoRun> = _autoRun.asStateFlow()

    /** When the last backup was made on this phone (epoch ms), or null if never. */
    fun lastBackupMillis(): Long? = status.lastBackupAt.value

    /** Writes a backup zip to [target] (a Uri from the "save as" screen). True if it worked. */
    suspend fun createBackup(target: Uri): Boolean = withContext(Dispatchers.IO) {
        var wroteSomething = false
        try {
            val out = context.contentResolver.openOutputStream(target, "w") ?: return@withContext false
            wroteSomething = true
            writeBackupFile(out)
            true
        } catch (e: Exception) {
            // Do not leave a half-written file behind that looks like a backup.
            if (wroteSomething) {
                try {
                    DocumentsContract.deleteDocument(context.contentResolver, target)
                } catch (ignored: Exception) {
                }
            }
            false
        }
    }

    // Takes a consistent copy of the database and zips it with the photos into [out] (closed at the end).
    // Records the time as "last backup" once the whole file is written.
    private suspend fun writeBackupFile(out: OutputStream) = backupLock.withLock {
        val snapshot = File(context.cacheDir, SNAPSHOT_NAME)
        try {
            val now = System.currentTimeMillis()
            val schemaVersion = snapshotDatabase(snapshot)
            val manifest = BackupManifest(BACKUP_FORMAT_VERSION, appVersionName(), schemaVersion, now)
            BufferedOutputStream(out).use { writeBackupZip(it, manifest, snapshot, imagesDir) }
            status.recordBackup(now)
        } finally {
            snapshot.delete()
            try {
                out.close()
            } catch (ignored: IOException) {
            }
        }
    }

    // ---- the automatic backup folder (Phase 5c, findings #16a) ----

    /**
     * Remembers the folder the Admin picked ([tree] from the system folder picker): keeps the permission across
     * restarts and stores its name. Changing the folder gives the old permission back. False if the system
     * would not keep the permission.
     */
    fun setBackupFolder(tree: Uri): Boolean = try {
        val resolver = context.contentResolver
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        resolver.takePersistableUriPermission(tree, flags)
        val old = status.folder.value
        if (old != null && old.uri != tree.toString()) releasePermission(Uri.parse(old.uri))
        status.setFolder(BackupFolder(tree.toString(), folderDisplayName(tree)))
        true
    } catch (e: Exception) {
        false
    }

    /** "Stop automatic backups": forgets the folder (files already in it stay). */
    fun clearBackupFolder() {
        status.folder.value?.let { releasePermission(Uri.parse(it.uri)) }
        status.clearFolder()
        _autoRun.value = AutoRun.Idle
    }

    private fun releasePermission(tree: Uri) {
        try {
            context.contentResolver.releasePersistableUriPermission(
                tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (ignored: Exception) {
        }
    }

    private fun folderDisplayName(tree: Uri): String {
        val folderDoc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return try {
            context.contentResolver.query(
                folderDoc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null
            )?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (e: Exception) {
            null
        } ?: tree.lastPathSegment ?: tree.toString()
    }

    /**
     * Starts the automatic backup that follows closing a book. Returns at once; [autoRun] says how it went.
     * With no folder chosen it only sets [AutoRun.NoFolder]. Safe to call again: a second call waits for the first.
     */
    fun startAutoBackup() {
        val folder = status.folder.value
        if (folder == null) {
            _autoRun.value = AutoRun.NoFolder
            return
        }
        _autoRun.value = AutoRun.Running(folder.name)
        autoScope.launch { _autoRun.value = autoBackupTo(folder) }
    }

    // Writes a dated file into the folder, then removes our oldest ones beyond the newest 14.
    private suspend fun autoBackupTo(folder: BackupFolder): AutoRun {
        val tree = Uri.parse(folder.uri)
        val resolver = context.contentResolver
        var created: Uri? = null
        try {
            val allowed = resolver.persistedUriPermissions.any {
                it.uri == tree && it.isReadPermission && it.isWritePermission
            }
            if (!allowed) throw IOException("The folder is no longer allowed")
            val folderDoc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val name = backupFileName(System.currentTimeMillis(), ZoneId.systemDefault())
            created = DocumentsContract.createDocument(resolver, folderDoc, "application/zip", name)
                ?: throw IOException("The folder did not accept a new file")
            val out = resolver.openOutputStream(created, "w") ?: throw IOException("The new file cannot be written")
            writeBackupFile(out)
            status.clearFailure()
            removeOldBackups(tree, DocumentsContract.getDocumentId(created))
            return AutoRun.Saved(folder.name)
        } catch (e: Exception) {
            created?.let {
                try {
                    DocumentsContract.deleteDocument(resolver, it)
                } catch (ignored: Exception) {
                }
            }
            status.recordFailure(System.currentTimeMillis())
            return AutoRun.Failed
        }
    }

    // A failure here is not a failed backup: the new file is already safe. The next backup tries again.
    private fun removeOldBackups(tree: Uri, justWrittenId: String) {
        try {
            val resolver = context.contentResolver
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val files = buildList {
                resolver.query(
                    children,
                    arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null, null, null
                )?.use { c ->
                    while (c.moveToNext()) add(FolderFile(c.getString(0), c.getString(1) ?: ""))
                }
            }
            for (file in backupsToDelete(files, protectedId = justWrittenId)) {
                DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, file.id))
            }
        } catch (ignored: Exception) {
        }
    }

    /**
     * Unzips the picked file into the staging folder and checks it (manifest, database integrity,
     * schema version). Never touches the live data.
     */
    suspend fun stageRestore(source: Uri): RestoreStage = withContext(Dispatchers.IO) {
        val staging = stagingDir(context)
        try {
            val extracted = context.contentResolver.openInputStream(source)?.use {
                extractBackupZip(BufferedInputStream(it), staging)
            }
            if (extracted == null) {
                discardStaged()
                return@withContext RestoreStage.Failed
            }
            val manifest = extracted.manifest
            if (manifest == null || !extracted.hasDatabase) {
                discardStaged()
                return@withContext RestoreStage.NotABackup
            }
            val staged = inspectStagedDatabase(File(staging, BACKUP_DATABASE_ENTRY))
            if (staged == null) {
                discardStaged()
                return@withContext RestoreStage.NotABackup
            }
            val liveDb = database.openHelper.readableDatabase
            val current = liveDb.version
            // Same version number but another layout = a test build whose schema was edited in place (G5.2).
            val liveHash = liveIdentityHash(liveDb)
            val sameLayout = liveHash == null || staged.identityHash == liveHash
            when (checkBackup(manifest, staged.version, current, sameLayout)) {
                BackupCheck.OK -> RestoreStage.Ready(
                    manifest,
                    compareWithLiveData(File(staging, BACKUP_DATABASE_ENTRY), manifest.createdAtMillis)
                )
                BackupCheck.NOT_A_BACKUP -> {
                    discardStaged()
                    RestoreStage.NotABackup
                }

                BackupCheck.MADE_BY_NEWER_APP -> {
                    discardStaged()
                    RestoreStage.MadeByNewerApp
                }

                BackupCheck.MADE_BY_OLD_APP -> {
                    discardStaged()
                    RestoreStage.MadeByOldApp
                }
            }
        } catch (e: BackupTooLargeException) {
            discardStaged()
            RestoreStage.Failed
        } catch (e: Exception) {
            discardStaged()
            RestoreStage.Failed
        }
    }

    /**
     * The user said yes: write the note of who confirmed (it survives the restart), then mark the staged backup
     * so the next app start swaps it in. [adminName] is null at first run.
     */
    fun confirmRestore(adminName: String?, backupAtMillis: Long): Boolean = try {
        val note = RestoreNote(adminName, backupAtMillis, System.currentTimeMillis())
        restoreNoteFile(context).writeText(formatRestoreNote(note))
        File(stagingDir(context), STAGING_READY_MARKER).writeText("1")
        true
    } catch (e: IOException) {
        restoreNoteFile(context).delete()
        false
    }

    /** Throws away a staged backup (the user said no, or the check failed). */
    fun discardStaged() {
        stagingDir(context).deleteRecursively()
        restoreNoteFile(context).delete()
    }

    // ---- the data a restore replaced (kept 30 days, Q50) ----

    /** The newest kept copy of the data before a restore, or null. */
    fun previousCopy(): PreviousCopy? = latestPreviousCopy(previousDataRoot(context), DATABASE_FILE_NAME)

    /** Deletes kept copies older than 30 days. Called at app start. */
    fun deleteExpiredPreviousCopies() {
        deleteOldPreviousCopies(previousDataRoot(context), System.currentTimeMillis())
    }

    /** Writes the kept copy as a normal backup zip to [target] ("Save that copy to phone"). True if it worked. */
    suspend fun savePreviousCopy(target: Uri): Boolean = withContext(Dispatchers.IO) {
        val copy = previousCopy() ?: return@withContext false
        // Its own scratch file: a backup of the live data may be running at the same time.
        val snapshot = File(context.cacheDir, PREVIOUS_SNAPSHOT_NAME)
        var wroteSomething = false
        try {
            // Open the old database as a plain file (never with Room) and fold its log in, so one file is everything.
            val schemaVersion = checkpointAndVersion(File(copy.folder, DATABASE_FILE_NAME))
            File(copy.folder, DATABASE_FILE_NAME).copyTo(snapshot, overwrite = true)
            val manifest = BackupManifest(BACKUP_FORMAT_VERSION, appVersionName(), schemaVersion, copy.madeAt)
            val out = context.contentResolver.openOutputStream(target, "w") ?: return@withContext false
            wroteSomething = true
            BufferedOutputStream(out).use {
                writeBackupZip(it, manifest, snapshot, File(copy.folder, PREVIOUS_IMAGES_FOLDER))
            }
            true
        } catch (e: Exception) {
            if (wroteSomething) {
                try {
                    DocumentsContract.deleteDocument(context.contentResolver, target)
                } catch (ignored: Exception) {
                }
            }
            false
        } finally {
            snapshot.delete()
        }
    }

    private fun checkpointAndVersion(file: File): Int {
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            return db.version
        } finally {
            db.close()
        }
    }

    // ---- what the restore screen shows ----

    // The figures of the live data and of the staged backup, side by side, plus what was made after the
    // backup (that is what would be lost). Null if anything cannot be read: the screen then says so and
    // still lets the Admin decide.
    private fun compareWithLiveData(stagedDatabase: File, backupAt: Long): RestoreComparison? = try {
        val live = database.openHelper.readableDatabase
        val nowFigures = readFigures { sql -> live.query(sql) }
        val lost = LostFigures(
            paidSales = count(live, "SELECT COUNT(*) FROM sale WHERE status = 'PAID' AND paidAt > $backupAt"),
            salesTotal = sum(live, "SELECT COALESCE(SUM(total), 0) FROM sale WHERE status = 'PAID' AND paidAt > $backupAt"),
            expenses = count(live, "SELECT COUNT(*) FROM expense WHERE cancelled = 0 AND createdAt > $backupAt"),
            expensesTotal = sum(live, "SELECT COALESCE(SUM(total), 0) FROM expense WHERE cancelled = 0 AND createdAt > $backupAt"),
            openBills = count(live, "SELECT COUNT(*) FROM sale WHERE status = 'OPEN' AND createdAt > $backupAt")
        )
        val staged = SQLiteDatabase.openDatabase(stagedDatabase.path, null, SQLiteDatabase.OPEN_READWRITE)
        val backupFigures = try {
            readFigures { sql -> staged.rawQuery(sql, null) }
        } finally {
            staged.close()
        }
        compareRestore(nowFigures, backupFigures, lost)
    } catch (e: Exception) {
        null
    }

    private fun count(db: SupportSQLiteDatabase, sql: String): Int =
        db.query(sql).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    private fun sum(db: SupportSQLiteDatabase, sql: String): Long =
        db.query(sql).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    // Only paid sales and expenses that are not cancelled count; open bills are sales still open.
    private fun readFigures(query: (String) -> Cursor): RestoreFigures {
        fun long(sql: String): Long = query(sql).use { if (it.moveToFirst()) it.getLong(0) else 0L }
        val people = query("SELECT name, role, active FROM app_user").use { c ->
            buildList {
                while (c.moveToNext()) add(RestorePerson(c.getString(0), c.getString(1) == "ADMIN", c.getInt(2) != 0))
            }
        }
        return RestoreFigures(
            paidSales = long("SELECT COUNT(*) FROM sale WHERE status = 'PAID'").toInt(),
            salesTotal = long("SELECT COALESCE(SUM(total), 0) FROM sale WHERE status = 'PAID'"),
            expenses = long("SELECT COUNT(*) FROM expense WHERE cancelled = 0").toInt(),
            expensesTotal = long("SELECT COALESCE(SUM(total), 0) FROM expense WHERE cancelled = 0"),
            openBills = long("SELECT COUNT(*) FROM sale WHERE status = 'OPEN'").toInt(),
            books = long("SELECT COUNT(*) FROM book").toInt(),
            people = people
        )
    }

    // A copy of the database file that is complete in itself: the write-ahead log is folded back
    // into the main file first, then the main file is copied while holding the write lock, so no
    // sale can slip in and change it half way. The copy is quick; the slower zip and save-as step
    // runs afterwards from the copy, with the lock already released. Returns the schema version.
    private fun snapshotDatabase(snapshot: File): Int {
        val db = database.openHelper.writableDatabase
        val source = context.getDatabasePath(DATABASE_FILE_NAME)
        val wal = File(source.path + "-wal")
        repeat(SNAPSHOT_ATTEMPTS) {
            if (checkpoint(db)) {
                db.beginTransaction()
                try {
                    // Empty log = the main file is everything. A sale saved in between leaves
                    // something in the log; then try again instead of backing up a stale file.
                    if (!wal.exists() || wal.length() == 0L) {
                        source.copyTo(snapshot, overwrite = true)
                        return db.version
                    }
                } finally {
                    db.endTransaction() // never marked successful: nothing is written
                }
            }
            Thread.sleep(RETRY_DELAY_MS)
        }
        throw IOException("Could not get a consistent copy of the database")
    }

    // First column of the result is 0 when the log was fully folded in, 1 if a reader blocked it.
    private fun checkpoint(db: SupportSQLiteDatabase): Boolean =
        db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() && it.getInt(0) == 0 }

    // Opens the staged copy (our own private file, never the live database) and returns its schema
    // version, or null if it is damaged or is not this app's database.
    private class StagedDatabase(val version: Int, val identityHash: String?)

    // Room's fingerprint of the layout this app expects (kept in its own table), or null if it cannot be read.
    private fun liveIdentityHash(db: SupportSQLiteDatabase): String? = try {
        db.query("SELECT identity_hash FROM room_master_table WHERE id = 42").use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Exception) {
        null
    }

    private fun inspectStagedDatabase(file: File): StagedDatabase? {
        val db = try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
        } catch (e: SQLiteException) {
            return null
        }
        try {
            if (DatabaseUtils.stringForQuery(db, "PRAGMA integrity_check", null) != "ok") return null
            for (table in IDENTITY_TABLES) {
                val found = DatabaseUtils.longForQuery(
                    db, "SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(table)
                )
                if (found != 1L) return null
            }
            val hash = try {
                DatabaseUtils.stringForQuery(db, "SELECT identity_hash FROM room_master_table WHERE id = 42", null)
            } catch (e: SQLiteException) {
                null
            }
            return StagedDatabase(db.version, hash)
        } catch (e: SQLiteException) {
            return null
        } finally {
            db.close()
        }
    }

    private fun appVersionName(): String {
        val info = if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(
                context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        return info.versionName ?: "unknown"
    }

    companion object {
        private const val SNAPSHOT_NAME = "backup_snapshot.db"
        private const val PREVIOUS_SNAPSHOT_NAME = "previous_copy_snapshot.db"
        private const val SNAPSHOT_ATTEMPTS = 4
        private const val RETRY_DELAY_MS = 300L

        // A backup must contain these tables to count as ours. If a future migration ever renames
        // one, change this list in the same step.
        private val IDENTITY_TABLES = listOf("settings", "sale", "product")

        /** Where a picked backup is unzipped. In filesDir (not cache), so Android never clears it between steps. */
        fun stagingDir(context: Context): File = File(context.filesDir, "restore_staging")

        /** One sub-folder per restore holds the data that restore replaced (kept 30 days). */
        fun previousDataRoot(context: Context): File = File(context.filesDir, "previous_data")

        /** Who confirmed the restore; outside the staging folder, which is deleted. */
        fun restoreNoteFile(context: Context): File = File(context.filesDir, "restore_note")

        /** The note after the restore went through, until its audit entry is written. */
        fun appliedNoteFile(context: Context): File = File(context.filesDir, "restore_note.applied")

        /** The note, read back; null if there is none or it is not readable. */
        fun readNote(file: File): RestoreNote? = try {
            if (file.isFile) parseRestoreNote(file.readText()) else null
        } catch (e: IOException) {
            null
        }
    }
}
