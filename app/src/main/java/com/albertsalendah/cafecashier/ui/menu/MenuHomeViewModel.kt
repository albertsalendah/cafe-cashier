package com.albertsalendah.cafecashier.ui.menu

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.albertsalendah.cafecashier.data.db.AppUserDao
import com.albertsalendah.cafecashier.data.db.AuditDao
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

// What the Menu tab shows about the Admin's own attention (G1.8: no more database reads in the screen):
// how many active Admins there are (#16c: suggest a second one) and how many changes wait for a review (N3,
// shown on the Audit log row and on the Menu tab itself, G2.7).
class MenuHomeViewModel(
    appUserDao: AppUserDao,
    auditDao: AuditDao
) : ViewModel() {

    // Starts at 2 so the "only one Admin" banner never flashes while loading.
    val adminCount: StateFlow<Int> = appUserDao.observeActiveAdminCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 2)

    val waiting: StateFlow<Int> = auditDao.observePendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
}
