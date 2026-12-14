package com.albertsalendah.cafecashier.ui.backup

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// 26 Nov 2026, 19:30 (the phone's time zone). Used by the Backup screen, the restore comparison, the Home
// notice after a restore and the audit log.
fun formatBackupTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.getDefault()))
