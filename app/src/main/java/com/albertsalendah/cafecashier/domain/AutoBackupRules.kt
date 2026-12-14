package com.albertsalendah.cafecashier.domain

// Rules for the automatic backup (Phase 5c, findings #16a): which files in the Admin's backup folder are ours,
// which of them to remove (newest 14 stay), and when the Home banner reminds the Admin. Pure, no Android.

/** How many automatic backups stay in the folder; older ones of ours are removed (nothing else is touched). */
const val BACKUPS_KEPT = 14

/** The Admin is reminded when the last backup is older than this (one day). */
const val BACKUP_REMINDER_AFTER_MILLIS = 24L * 60 * 60 * 1000

/** A file of a backup folder: the id the system gave it (to delete it) and its name. */
data class FolderFile(val id: String, val name: String)

// cafe-cashier-backup-2026-11-25-1930.zip, or the same with " (1)" when the system had to avoid a clash.
private val OWN_BACKUP_NAME = Regex("""^cafe-cashier-backup-(\d{4}-\d{2}-\d{2}-\d{4})(?: \((\d+)\))?\.zip$""")

/** True for a file this app made (by name). Anything else in the folder is never touched. */
fun isOwnBackupName(name: String): Boolean = OWN_BACKUP_NAME.matches(name)

/**
 * The files to remove so that only the newest [keep] backups of ours stay. The newest is the one with the latest
 * time in its name; [protectedId] (the file just written) is never removed, even if the phone clock was moved back.
 */
fun backupsToDelete(files: List<FolderFile>, keep: Int = BACKUPS_KEPT, protectedId: String? = null): List<FolderFile> {
    val own = files.mapNotNull { file ->
        val match = OWN_BACKUP_NAME.matchEntire(file.name) ?: return@mapNotNull null
        Triple(file, match.groupValues[1], match.groupValues[2].toIntOrNull() ?: 0)
    }
    val newestFirst = own.sortedWith(
        compareByDescending<Triple<FolderFile, String, Int>> { it.second }.thenByDescending { it.third }
    )
    return newestFirst.drop(keep).map { it.first }.filter { it.id != protectedId }
}

enum class BackupReminder { NONE, NEVER, OLD }

/**
 * What the Admin's Home banner says. [hasData]: at least one book exists, so there is something worth saving.
 * A last backup in the future (phone clock moved back) is not "old".
 */
fun backupReminder(now: Long, lastBackupAt: Long?, hasData: Boolean): BackupReminder = when {
    lastBackupAt == null -> if (hasData) BackupReminder.NEVER else BackupReminder.NONE
    now - lastBackupAt > BACKUP_REMINDER_AFTER_MILLIS -> BackupReminder.OLD
    else -> BackupReminder.NONE
}

/** Whole days since [lastBackupAt] (at least 1 once the reminder shows), for the banner text. */
fun daysSinceBackup(now: Long, lastBackupAt: Long): Int =
    ((now - lastBackupAt) / BACKUP_REMINDER_AFTER_MILLIS).toInt().coerceAtLeast(1)
