package com.albertsalendah.cafecashier.domain

// The small file that carries who confirmed a restore across the app restart (Phase 5b, design D3). The
// session is lost at the restart, the file in filesDir survives. After the restore went through, the app
// reads it, writes the audit entry "Restored backup made at ..., by Admin ..." and deletes it.

data class RestoreNote(
    /** Who confirmed it; null at first run (nobody was signed in). Kept as text: ids may differ in the restored database. */
    val adminName: String?,
    /** When the restored backup was made. */
    val backupAtMillis: Long,
    /** When the Admin said yes. */
    val confirmedAtMillis: Long
)

fun formatRestoreNote(note: RestoreNote): String =
    listOf(
        "admin=${note.adminName.orEmpty().replace('\r', ' ').replace('\n', ' ')}",
        "backup_at=${note.backupAtMillis}",
        "confirmed_at=${note.confirmedAtMillis}"
    ).joinToString("\n") + "\n"

/** Null if a needed field is missing or not a number. A blank admin name is read as null. */
fun parseRestoreNote(text: String): RestoreNote? {
    val values = HashMap<String, String>()
    for (rawLine in text.lines()) {
        val line = rawLine.trim()
        val eq = line.indexOf('=')
        if (eq <= 0) continue
        values[line.substring(0, eq).trim()] = line.substring(eq + 1).trim()
    }
    val backupAt = values["backup_at"]?.toLongOrNull() ?: return null
    val confirmedAt = values["confirmed_at"]?.toLongOrNull() ?: return null
    return RestoreNote(values["admin"]?.takeIf { it.isNotEmpty() }, backupAt, confirmedAt)
}
