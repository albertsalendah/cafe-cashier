package com.albertsalendah.cafecashier.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RestoreNoteTest {

    @Test
    fun aNoteSurvivesWritingAndReading() {
        val note = RestoreNote("Richard", 1_700_000_000_000, 1_800_000_000_000)
        assertEquals(note, parseRestoreNote(formatRestoreNote(note)))
    }

    @Test
    fun noAdminNameComesBackAsNull() {
        val note = RestoreNote(null, 1, 2)
        assertEquals(note, parseRestoreNote(formatRestoreNote(note)))
    }

    @Test
    fun aNameWithALineBreakCannotBreakTheFile() {
        val read = parseRestoreNote(formatRestoreNote(RestoreNote("Ri\nchard", 1, 2)))!!
        assertEquals("Ri chard", read.adminName)
        assertEquals(1L, read.backupAtMillis)
    }

    @Test
    fun aNameWithAnEqualsSignKeepsItsFullText() {
        assertEquals("A=B", parseRestoreNote(formatRestoreNote(RestoreNote("A=B", 1, 2)))!!.adminName)
    }

    @Test
    fun aDamagedNoteIsNull() {
        assertNull(parseRestoreNote(""))
        assertNull(parseRestoreNote("admin=Richard\nbackup_at=abc\nconfirmed_at=2"))
        assertNull(parseRestoreNote("admin=Richard\nbackup_at=1"))
    }
}
