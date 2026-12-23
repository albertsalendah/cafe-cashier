package com.albertsalendah.cafecashier.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Pure rules for backup and restore (no Android classes, so they are unit-tested on the JVM).
//
// A backup is one zip file with exactly these entries:
//   manifest.txt              small text file, see BackupManifest
//   cafe_cashier.db           the database, after a WAL checkpoint (no -wal or -shm file)
//   product_images/<file>     product photos and the café logo, one flat folder

const val BACKUP_MANIFEST_ENTRY = "manifest.txt"
const val BACKUP_DATABASE_ENTRY = "cafe_cashier.db"
const val BACKUP_IMAGES_PREFIX = "product_images/"

/** Version of the zip layout itself. Raise it only if the layout above ever changes. */
const val BACKUP_FORMAT_VERSION = 1

// The oldest database version this app can open. Schema 3 was made without a migration from 2 (no real
// data yet, H6), so an older backup would make Room fail at every start: it is refused instead.
const val OLDEST_RESTORABLE_SCHEMA = 3

/** [schemaVersion] is the Room database version the backup was made with. */
data class BackupManifest(
    val formatVersion: Int,
    val appVersionName: String,
    val schemaVersion: Int,
    val createdAtMillis: Long
)

/** The manifest as text: one `key=value` per line. */
fun formatManifest(manifest: BackupManifest): String =
    listOf(
        "format=${manifest.formatVersion}",
        "app_version=${manifest.appVersionName.replace('\r', ' ').replace('\n', ' ')}",
        "schema_version=${manifest.schemaVersion}",
        "created_at=${manifest.createdAtMillis}"
    ).joinToString("\n") + "\n"

/**
 * Reads a manifest written by [formatManifest]. Blank lines, CRLF line ends and unknown keys are
 * tolerated; null if a needed field is missing or not a number (then the file is not a backup).
 */
fun parseManifest(text: String): BackupManifest? {
    val values = HashMap<String, String>()
    for (rawLine in text.lines()) {
        val line = rawLine.trim()
        val eq = line.indexOf('=')
        if (eq <= 0) continue
        values[line.substring(0, eq).trim()] = line.substring(eq + 1).trim()
    }
    val format = values["format"]?.toIntOrNull() ?: return null
    val appVersion = values["app_version"] ?: return null
    val schema = values["schema_version"]?.toIntOrNull() ?: return null
    val createdAt = values["created_at"]?.toLongOrNull() ?: return null
    return BackupManifest(format, appVersion, schema, createdAt)
}

enum class BackupCheck {
    /** Safe to restore. */
    OK,

    /** No readable manifest, or the database inside is not a usable database. */
    NOT_A_BACKUP,

    /** Made by a newer version of the app than this one; restoring could break things. */
    MADE_BY_NEWER_APP,

    /** Made by an old test version whose database this app cannot upgrade (before [OLDEST_RESTORABLE_SCHEMA]). */
    MADE_BY_OLD_APP
}

/**
 * Decides whether a staged backup may be restored.
 * [databaseVersion] is the `user_version` read from the database inside the zip (Room stores its
 * schema version there; 0 or less means it is not one of ours). It is checked instead of the
 * manifest's own schema number, because the database file is what actually gets restored.
 * An older backup is fine as long as Room can upgrade it with its migrations, which is from
 * [OLDEST_RESTORABLE_SCHEMA] on; anything older is refused.
 * [sameLayout] says whether the database inside has the very layout this app expects (Room's identity hash
 * matches). A backup with the same version number but another layout comes from a test build whose schema was
 * edited in place: Room would refuse to open it, so it is refused here, before anything is replaced (G5.2).
 */
fun checkBackup(
    manifest: BackupManifest?,
    databaseVersion: Int,
    currentSchemaVersion: Int,
    sameLayout: Boolean = true
): BackupCheck {
    if (manifest == null) return BackupCheck.NOT_A_BACKUP
    if (manifest.formatVersion > BACKUP_FORMAT_VERSION) return BackupCheck.MADE_BY_NEWER_APP
    if (manifest.formatVersion < 1 || databaseVersion <= 0) return BackupCheck.NOT_A_BACKUP
    if (databaseVersion > currentSchemaVersion) return BackupCheck.MADE_BY_NEWER_APP
    if (databaseVersion < OLDEST_RESTORABLE_SCHEMA) return BackupCheck.MADE_BY_OLD_APP
    if (databaseVersion == currentSchemaVersion && !sameLayout) return BackupCheck.MADE_BY_OLD_APP
    return BackupCheck.OK
}

/**
 * Whether a zip entry name may be read while restoring. Anything else is skipped or refused, which
 * also stops "zip slip" names such as `../x` or `/data/...` from writing outside the staging folder.
 * Photos must be plain files directly in `product_images/`.
 */
fun isAllowedBackupEntry(name: String): Boolean {
    if (name == BACKUP_MANIFEST_ENTRY || name == BACKUP_DATABASE_ENTRY) return true
    if (!name.startsWith(BACKUP_IMAGES_PREFIX)) return false
    val file = name.substring(BACKUP_IMAGES_PREFIX.length)
    if (file.isEmpty() || file == "." || file == "..") return false
    return file.none { it == '/' || it == '\\' || it == ':' || it == '\u0000' }
}

private val fileNameStamp = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm")

/** Suggested file name for a new backup, in the café's local time: cafe-cashier-backup-2026-11-25-1930.zip */
fun backupFileName(createdAtMillis: Long, zone: ZoneId): String =
    "cafe-cashier-backup-" + fileNameStamp.format(Instant.ofEpochMilli(createdAtMillis).atZone(zone)) + ".zip"
