package com.albertsalendah.cafecashier.domain

import java.io.File
import java.io.IOException

// Swaps a confirmed, staged backup in for the live data. Runs at app start, before the database is
// opened (see CafeCashierApp), so nothing holds the old files open. Plain java.io, unit-tested on the JVM.
//
// Order of work, chosen so that a crash or a full phone at any moment never loses data:
//   1. the live database files (+ its -wal, -shm, -journal) and the photo folder are renamed aside
//      (name + ".before-restore"), not deleted
//   2. the staged database and photos are COPIED into place (the staging folder stays complete)
//   3. the READY marker is deleted: this is the point of no return
//   4. the renamed-aside files are MOVED into previous_data/<time>/ (kept for 30 days, Q50; the app
//      can save that copy to the phone) and the staging folder is deleted
// Failure before step 3 puts the old files back. If the app dies before step 3 the leftovers are seen
// at the next start (aside files + READY marker) and the old files are put back, then the restore
// is tried again. If it dies after step 3 (aside files, no marker) only the clean-up is finished, and
// that start reports RESTORED too, so the audit entry and the banner (Phase 5b) are not lost.

enum class RestoreOutcome {
    /** No restore was waiting. */
    NOTHING_PENDING,

    /** The backup is now the live data. */
    RESTORED,

    /** It could not be done; the data from before is back in place and the staged backup is deleted. */
    FAILED
}

private const val ASIDE = ".before-restore"
private val DATABASE_SUFFIXES = listOf("", "-wal", "-shm", "-journal")

/** How long the data replaced by a restore is kept (Q50). */
const val PREVIOUS_DATA_KEEP_MILLIS = 30L * 24 * 60 * 60 * 1000

// [previousDataRoot] is the folder that gets one sub-folder per restore, named by [now] (epoch millis).
fun applyStagedRestore(
    stagingDir: File,
    databaseFile: File,
    imagesDir: File,
    previousDataRoot: File,
    now: Long
): RestoreOutcome {
    val marker = File(stagingDir, STAGING_READY_MARKER)
    val databaseAsides = DATABASE_SUFFIXES.map { File(databaseFile.path + it + ASIDE) }
    val imagesAside = File(imagesDir.path + ASIDE)

    // Left over from an earlier start that did not finish?
    if (databaseAsides.any { it.exists() } || imagesAside.exists()) {
        if (!marker.exists()) {
            // Past the point of no return: the restore went through, only clean-up is left.
            keepReplacedData(databaseFile, databaseAsides, imagesAside, previousDataRoot, now)
            stagingDir.deleteRecursively()
            return RestoreOutcome.RESTORED
        }
        putOldFilesBack(databaseFile, imagesDir, databaseAsides, imagesAside)
    }

    if (!stagingDir.exists()) return RestoreOutcome.NOTHING_PENDING
    if (!marker.exists()) {
        // Staged but the user never confirmed (they left the screen, or declined).
        stagingDir.deleteRecursively()
        return RestoreOutcome.NOTHING_PENDING
    }
    val stagedDatabase = File(stagingDir, BACKUP_DATABASE_ENTRY)
    if (!stagedDatabase.isFile) {
        stagingDir.deleteRecursively()
        return RestoreOutcome.FAILED
    }

    try {
        // 1. set the live files aside
        DATABASE_SUFFIXES.forEachIndexed { i, suffix ->
            val live = File(databaseFile.path + suffix)
            if (live.exists() && !live.renameTo(databaseAsides[i])) throw IOException("Cannot move ${live.name}")
        }
        if (imagesDir.exists() && !imagesDir.renameTo(imagesAside)) throw IOException("Cannot move photos")

        // 2. copy the staged files in
        databaseFile.parentFile?.mkdirs()
        stagedDatabase.copyTo(databaseFile, overwrite = true)
        val stagedImages = File(stagingDir, BACKUP_IMAGES_PREFIX.trimEnd('/'))
        if (stagedImages.isDirectory) {
            if (!stagedImages.copyRecursively(imagesDir, overwrite = true)) throw IOException("Cannot copy photos")
        } else {
            imagesDir.mkdirs() // the backup had no photos
        }

        // 3. point of no return
        if (!marker.delete()) throw IOException("Cannot clear the restore marker")
    } catch (e: Exception) {
        putOldFilesBack(databaseFile, imagesDir, databaseAsides, imagesAside)
        stagingDir.deleteRecursively()
        return RestoreOutcome.FAILED
    }

    // 4. keep the replaced data, clean up
    keepReplacedData(databaseFile, databaseAsides, imagesAside, previousDataRoot, now)
    stagingDir.deleteRecursively()
    return RestoreOutcome.RESTORED
}

// Moves the set-aside files into previous_data/<now>/ under their normal names (a rename inside the app's
// own storage, so it is quick and never copies). Anything that cannot be moved is deleted instead, so no
// ".before-restore" name is ever left to confuse the next start.
private fun keepReplacedData(
    databaseFile: File,
    databaseAsides: List<File>,
    imagesAside: File,
    previousDataRoot: File,
    now: Long
) {
    val folder = File(previousDataRoot, now.toString())
    // Only make the folder when there is something to put in it (a first-ever restore replaces nothing).
    val folderReady = (databaseAsides.any { it.exists() } || imagesAside.exists()) &&
        (folder.isDirectory || folder.mkdirs())
    DATABASE_SUFFIXES.forEachIndexed { i, suffix ->
        val aside = databaseAsides[i]
        if (!aside.exists()) return@forEachIndexed
        if (!folderReady || !aside.renameTo(File(folder, databaseFile.name + suffix))) aside.delete()
    }
    if (imagesAside.exists()) {
        if (!folderReady || !imagesAside.renameTo(File(folder, PREVIOUS_IMAGES_FOLDER))) imagesAside.deleteRecursively()
    }
}

/** The photo folder's name inside a kept copy. */
const val PREVIOUS_IMAGES_FOLDER = "product_images"

/** One kept copy of the data a restore replaced. [madeAt] is the time of that restore. */
data class PreviousCopy(val madeAt: Long, val folder: File)

/** The newest kept copy that still has a database, or null. */
fun latestPreviousCopy(previousDataRoot: File, databaseName: String): PreviousCopy? =
    previousDataRoot.listFiles()
        ?.mapNotNull { dir ->
            val at = dir.name.toLongOrNull()
            if (dir.isDirectory && at != null && File(dir, databaseName).isFile) PreviousCopy(at, dir) else null
        }
        ?.maxByOrNull { it.madeAt }

/** Deletes kept copies older than [PREVIOUS_DATA_KEEP_MILLIS]. Folders that are not ours are left alone. */
fun deleteOldPreviousCopies(previousDataRoot: File, now: Long) {
    previousDataRoot.listFiles()?.forEach { dir ->
        val at = dir.name.toLongOrNull() ?: return@forEach
        if (dir.isDirectory && now - at > PREVIOUS_DATA_KEEP_MILLIS) dir.deleteRecursively()
    }
}

// Throws away whatever is at the live names (a half-copied new file) and renames the asides back.
private fun putOldFilesBack(databaseFile: File, imagesDir: File, databaseAsides: List<File>, imagesAside: File) {
    DATABASE_SUFFIXES.forEachIndexed { i, suffix ->
        val aside = databaseAsides[i]
        if (aside.exists()) {
            File(databaseFile.path + suffix).delete()
            aside.renameTo(File(databaseFile.path + suffix))
        }
    }
    if (imagesAside.exists()) {
        imagesDir.deleteRecursively()
        imagesAside.renameTo(imagesDir)
    }
}
