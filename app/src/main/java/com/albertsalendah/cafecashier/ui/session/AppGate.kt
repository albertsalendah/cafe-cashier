package com.albertsalendah.cafecashier.ui.session

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.albertsalendah.cafecashier.CafeCashierApp
import com.albertsalendah.cafecashier.domain.Access
import com.albertsalendah.cafecashier.ui.lock.LockScreen
import com.albertsalendah.cafecashier.ui.navigation.AppNav

// The door of the app: the first-run screen while no user exists, the lock screen while nobody is
// signed in, the app otherwise (which locks itself again after the idle time). The app (with its back stack and screen state) is rebuilt whenever the
// person, their role or their switches change, and is left completely while locked, so the next user
// never inherits an open screen or a tab.
@Composable
fun AppGate() {
    val session = (LocalContext.current.applicationContext as CafeCashierApp).session
    val access by remember { session.access }.collectAsStateWithLifecycle(initialValue = null)

    when (val current = access) {
        // Still reading the users: show nothing rather than flash a screen.
        null -> Unit

        Access.FirstRun -> FirstRunScreen()

        Access.Locked -> {
            // Forget a stale sign-in, so a user who was deactivated and later reactivated is not let back in.
            LaunchedEffect(Unit) { session.signOut() }
            LockScreen()
        }

        is Access.SignedIn -> {
            // Signs the person out after the idle time chosen in Settings (Phase 5a-2).
            IdleLockWatcher(onIdle = session::signOut)
            key(current.user.id, current.user.role, current.user.permissions) {
                AppNav(currentUser = current.user, onLock = session::signOut)
            }
        }
    }
}
