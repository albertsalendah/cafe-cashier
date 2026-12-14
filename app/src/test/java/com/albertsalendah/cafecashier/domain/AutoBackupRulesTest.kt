package com.albertsalendah.cafecashier.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoBackupRulesTest {

    private fun file(id: String, name: String) = FolderFile(id, name)

    private fun named(stamp: String, id: String = stamp) = file(id, "cafe-cashier-backup-$stamp.zip")

    @Test
    fun ourFileNamesAreRecognisedAndOthersAreNot() {
        assertTrue(isOwnBackupName("cafe-cashier-backup-2026-11-25-1930.zip"))
        assertTrue(isOwnBackupName("cafe-cashier-backup-2026-11-25-1930 (1).zip"))
        assertFalse(isOwnBackupName("holiday-photos.zip"))
        assertFalse(isOwnBackupName("cafe-cashier-backup-2026-11-25-1930.zip.bak"))
        assertFalse(isOwnBackupName("my-cafe-cashier-backup-2026-11-25-1930.zip"))
        assertFalse(isOwnBackupName("cafe-cashier-backup-latest.zip"))
    }

    @Test
    fun nothingIsDeletedWhileFourteenOrFewerExist() {
        val files = (1..14).map { named("2026-11-%02d-1000".format(it)) }
        assertTrue(backupsToDelete(files).isEmpty())
    }

    @Test
    fun theOldestBeyondTheNewestFourteenAreDeleted() {
        val files = (1..16).map { named("2026-11-%02d-1000".format(it)) }.shuffled()
        val deleted = backupsToDelete(files).map { it.name }.sorted()
        assertEquals(
            listOf("cafe-cashier-backup-2026-11-01-1000.zip", "cafe-cashier-backup-2026-11-02-1000.zip"),
            deleted
        )
    }

    @Test
    fun otherFilesInTheFolderAreNeverDeleted() {
        val files = (1..20).map { named("2026-11-%02d-1000".format(it)) } +
            listOf(file("x1", "photos.zip"), file("x2", "notes.txt"), file("x3", "cafe-cashier-backup-old.zip"))
        val deleted = backupsToDelete(files)
        assertEquals(6, deleted.size)
        assertTrue(deleted.all { isOwnBackupName(it.name) })
    }

    @Test
    fun theFileJustWrittenIsNeverDeletedEvenIfItsNameLooksOld() {
        // The phone clock went back: the new file's time is the oldest.
        val files = (10..24).map { named("2026-11-$it-1000") } + named("2026-01-01-0900", id = "new")
        val deleted = backupsToDelete(files, protectedId = "new")
        assertFalse(deleted.any { it.id == "new" })
    }

    @Test
    fun theTimeInTheNameDecidesNotTheOrderOfTheList() {
        val files = listOf(named("2026-12-02-0900"), named("2026-12-01-2359"), named("2026-12-02-0901"))
        val deleted = backupsToDelete(files, keep = 2)
        assertEquals(listOf("cafe-cashier-backup-2026-12-01-2359.zip"), deleted.map { it.name })
    }

    @Test
    fun aClashRenamedFileCountsLikeTheOthers() {
        val files = listOf(
            named("2026-12-02-0900"),
            file("b", "cafe-cashier-backup-2026-12-02-0900 (1).zip"),
            named("2026-12-01-0900")
        )
        val deleted = backupsToDelete(files, keep = 2)
        assertEquals(listOf("cafe-cashier-backup-2026-12-01-0900.zip"), deleted.map { it.name })
    }

    private val hour = 60L * 60 * 1000
    private val now = 1_800_000_000_000L

    @Test
    fun noReminderWhenTheLastBackupIsFromTheLastDay() {
        assertEquals(BackupReminder.NONE, backupReminder(now, now - 23 * hour, hasData = true))
        assertEquals(BackupReminder.NONE, backupReminder(now, now - 24 * hour, hasData = true))
    }

    @Test
    fun reminderWhenTheLastBackupIsOlderThanADay() {
        assertEquals(BackupReminder.OLD, backupReminder(now, now - 25 * hour, hasData = true))
        assertEquals(BackupReminder.OLD, backupReminder(now, now - 25 * hour, hasData = false))
    }

    @Test
    fun neverBackedUpOnlyMattersOnceThereIsSomethingToSave() {
        assertEquals(BackupReminder.NEVER, backupReminder(now, null, hasData = true))
        assertEquals(BackupReminder.NONE, backupReminder(now, null, hasData = false))
    }

    @Test
    fun aBackupFromTheFutureIsNotOld() {
        assertEquals(BackupReminder.NONE, backupReminder(now, now + 5 * hour, hasData = true))
    }

    @Test
    fun daysCountWholeDaysAndShowAtLeastOne() {
        assertEquals(1, daysSinceBackup(now, now - 25 * hour))
        assertEquals(2, daysSinceBackup(now, now - 49 * hour))
        assertEquals(1, daysSinceBackup(now, now - 2 * hour))
    }
}
