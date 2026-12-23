package com.albertsalendah.cafecashier

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import androidx.room.Room
import com.albertsalendah.cafecashier.data.BackupManager
import com.albertsalendah.cafecashier.data.BusinessClock
import com.albertsalendah.cafecashier.data.DATABASE_FILE_NAME
import com.albertsalendah.cafecashier.data.LanguageStore
import com.albertsalendah.cafecashier.data.LastUserStore
import com.albertsalendah.cafecashier.data.PrefsAttemptStore
import com.albertsalendah.cafecashier.data.PrefsLastUserStore
import com.albertsalendah.cafecashier.data.ProductImageStore
import com.albertsalendah.cafecashier.data.ReportDisplayStore
import com.albertsalendah.cafecashier.data.RestoreNoticeStore
import com.albertsalendah.cafecashier.data.db.AppDatabase
import com.albertsalendah.cafecashier.data.db.DEFAULT_EXPENSE_CATEGORIES
import com.albertsalendah.cafecashier.data.db.MIGRATION_1_2
import com.albertsalendah.cafecashier.data.db.Settings
import com.albertsalendah.cafecashier.data.withLanguage
import com.albertsalendah.cafecashier.domain.IdleTracker
import com.albertsalendah.cafecashier.domain.PinAttempts
import com.albertsalendah.cafecashier.domain.RestoreOutcome
import com.albertsalendah.cafecashier.domain.applyStagedRestore
import com.albertsalendah.cafecashier.domain.restoredBackupEntry
import com.albertsalendah.cafecashier.ui.order.BillSaver
import com.albertsalendah.cafecashier.ui.order.OrderDraftHolder
import com.albertsalendah.cafecashier.ui.order.SavedCartKeeper
import com.albertsalendah.cafecashier.ui.order.WaitingCartService
import com.albertsalendah.cafecashier.ui.session.SessionHolder
import com.jakewharton.processphoenix.ProcessPhoenix
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class CafeCashierApp : Application() {

    // The language chosen in Settings (this phone only).
    val languageStore: LanguageStore by lazy { LanguageStore(this) }

    // Texts the app itself shows (such as the "Backup restored" toast) use the chosen language too.
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base.withLanguage(LanguageStore(base).get()))
    }

    // Created once, on first use. No destructive-migration fallback: the data belongs to the café.
    // Schema v3 has no migration from v2 (no real data yet, H6): a phone with v2 data must be cleared.
    val database: AppDatabase by lazy {
        Room.databaseBuilder(this, AppDatabase::class.java, DATABASE_FILE_NAME)
            .addMigrations(MIGRATION_1_2)
            .build()
    }

    // Product photos live in the app's own storage; see ProductImageStore.
    val imageStore: ProductImageStore by lazy { ProductImageStore(this) }

    // Backup and restore of the database and the photos; see BackupManager.
    val backupManager: BackupManager by lazy { BackupManager(this, database, imageStore.dir) }

    // The "Restored from backup" notice on Home (Phase 5b).
    val restoreNotice: RestoreNoticeStore by lazy { RestoreNoticeStore(this) }

    // "The recovery code was never saved" reminder for the Admin (G1.6).
    val recoveryReminder: com.albertsalendah.cafecashier.data.RecoveryReminderStore by lazy {
        com.albertsalendah.cafecashier.data.RecoveryReminderStore(this)
    }

    // Simple or Full view of the Reports screen, remembered on this phone (Phase 6a).
    val reportDisplay: ReportDisplayStore by lazy { ReportDisplayStore(this) }

    // The order being taken (in memory only), shared by the Order screen, the cart and the checkout.
    val orderDraftHolder: OrderDraftHolder = OrderDraftHolder()

    // Keeps each person's cart in the database (H5): their cart comes back when they sign in again, and
    // another person starts with their own.
    val savedCartKeeper: SavedCartKeeper by lazy {
        SavedCartKeeper(database.savedCartDao(), orderDraftHolder, { System.currentTimeMillis() }, appScope)
    }

    // Saving an order as a bill, and acting on waiting carts (save as bill, discard), for the Bills tab,
    // the closing flow and the Lock prompt (H5, Phase 4d).
    val billSaver: BillSaver by lazy { BillSaver(database.settingsDao(), database.saleWriteDao(), businessClock) }
    val waitingCartService: WaitingCartService by lazy {
        WaitingCartService(
            database.savedCartDao(), database.appUserDao(), database.settingsDao(),
            billSaver, orderDraftHolder, session, businessClock
        )
    }

    // Who is signed in (in memory only; accounts are always on).
    val session: SessionHolder by lazy {
        SessionHolder(database.appUserDao(), savedCartKeeper::signedIn, savedCartKeeper::signedOut)
    }

    // Who signed in last (the lock screen preselects them).
    val lastUserStore: LastUserStore by lazy { PrefsLastUserStore(this) }

    // The last touch in the app, for the idle lock (Phase 5a-2). Fed by MainActivity, read by IdleLockWatcher.
    val idleTracker: IdleTracker by lazy { IdleTracker { SystemClock.elapsedRealtime() } }

    // Wrong-PIN counters for the lock screen, kept in SharedPreferences so killing the app does not reset them.
    val pinAttempts: PinAttempts by lazy {
        PinAttempts(
            PrefsAttemptStore(this),
            wallClock = { System.currentTimeMillis() },
            elapsedClock = { SystemClock.elapsedRealtime() }
        )
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // The café's business date (new-day hour from Settings), for every "today" in the app.
    val businessClock: BusinessClock by lazy { BusinessClock(database.settingsDao().observe(), appScope) }

    override fun onCreate() {
        super.onCreate()

        // After a restore the app restarts through ProcessPhoenix, which starts a short-lived helper
        // process that also creates this class while the old process may still be closing. That
        // helper must not touch the data, so it stops here.
        if (ProcessPhoenix.isPhoenixProcess(this)) return

        // The "type your PIN again" checks share the lock screen's wrong-PIN counters (G4.5).
        com.albertsalendah.cafecashier.ui.users.PinGates.attempts = pinAttempts

        // First thing, before anything can open the database: if the user confirmed a restore,
        // swap the backup in now (see RestoreApplier for how it stays safe if anything goes wrong).
        applyPendingRestore()

        appScope.launch {
            // Make sure the single Settings row (id 1) exists. Does nothing if it is already there.
            database.settingsDao().insertIfAbsent(Settings())
            // First run only: add the default expense categories. Does nothing once the table has any row.
            database.expenseCategoryDao().seedIfEmpty(DEFAULT_EXPENSE_CATEGORIES)
            // Start reading the new-day hour now, so it is known before the first screen asks for "today".
            businessClock.newDayHour
            finishRestoreRecord()
            // Data replaced by a restore is kept 30 days (Q50), then deleted.
            backupManager.deleteExpiredPreviousCopies()
        }
    }

    private fun applyPendingRestore() {
        val stagingDir = BackupManager.stagingDir(this)
        val outcome = applyStagedRestore(
            stagingDir = stagingDir,
            databaseFile = getDatabasePath(DATABASE_FILE_NAME),
            imagesDir = imageStore.dir,
            previousDataRoot = BackupManager.previousDataRoot(this),
            now = System.currentTimeMillis()
        )
        val note = BackupManager.restoreNoteFile(this)
        when (outcome) {
            RestoreOutcome.RESTORED -> {
                // The restored users may have other ids: start the wrong-PIN counters again.
                pinAttempts.clearAll()
                // A restored database has its own users and recovery code: the old reminder no longer applies.
                recoveryReminder.clear()
                // Keep the note of who confirmed until the audit entry is written (finishRestoreRecord).
                if (note.isFile) note.renameTo(BackupManager.appliedNoteFile(this))
                Toast.makeText(this, R.string.restore_done, Toast.LENGTH_LONG).show()
            }
            RestoreOutcome.FAILED -> {
                note.delete()
                Toast.makeText(this, R.string.restore_failed_kept, Toast.LENGTH_LONG).show()
            }
            // A note with nothing staged belongs to a restore that never happened.
            RestoreOutcome.NOTHING_PENDING -> if (!stagingDir.exists()) note.delete()
        }
    }

    // After a restore: the audit entry "Restored backup made at ..., by Admin ..." and the notice on Home.
    // The note stays until this worked, so a start that was cut short does not lose the entry.
    private suspend fun finishRestoreRecord() {
        val file = BackupManager.appliedNoteFile(this)
        if (!file.isFile) return
        val note = BackupManager.readNote(file)
        if (note == null) {
            file.delete()
            return
        }
        try {
            database.auditedWriteDao().insertAudit(restoredBackupEntry(System.currentTimeMillis(), note.adminName, note.backupAtMillis))
            restoreNotice.show(note.backupAtMillis)
            file.delete()
        } catch (e: Exception) {
            // Tried again at the next start.
        }
    }
}
