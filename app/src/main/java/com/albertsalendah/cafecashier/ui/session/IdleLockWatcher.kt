package com.albertsalendah.cafecashier.ui.session

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.albertsalendah.cafecashier.CafeCashierApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map

// How often the idle time is checked while the app is on screen. Coming back to the app is checked at once.
private const val TICK_MILLIS = 5_000L

// Phase 5a-2 (findings #8 / Q54): calls [onIdle] (sign out) once the time chosen in Settings has passed
// without a touch or key press, also when the app spent that time in the background or the screen was off.
// No prompt: a cart in progress is saved for the person like with the Lock button (Phase 4d). Does nothing
// when the setting is Off. Only shown while someone is signed in.
@Composable
fun IdleLockWatcher(onIdle: () -> Unit) {
    val app = LocalContext.current.applicationContext as CafeCashierApp
    val tracker = app.idleTracker
    val view = LocalView.current

    val minutes by remember { app.database.settingsDao().observe().map { it?.idleLockMinutes ?: 0 } }
        .collectAsStateWithLifecycle(initialValue = 0)
    val minutesNow = rememberUpdatedState(minutes)
    val onIdleNow = rememberUpdatedState(onIdle)

    // True between ON_RESUME and ON_PAUSE. Only then can the keyboard or a dialog be "in front" of the app.
    val resumed = remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed.value = true }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { resumed.value = false }

    // Touches on the keyboard or inside a dialog / menu do not reach the activity, so while one is showing
    // a person who is working there looks idle: the wait is then at least five minutes (see IdleRules).
    fun check(considerInput: Boolean) {
        val inputInFront = considerInput && resumed.value &&
            (imeVisible(view) || !view.hasWindowFocus())
        if (tracker.shouldLock(minutesNow.value, inputInFront)) onIdleNow.value()
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(TICK_MILLIS)
            check(considerInput = true)
        }
    }
    // Back from the background or a switched-on screen: decide before anything is shown for long.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { check(considerInput = false) }
}

private fun imeVisible(view: android.view.View): Boolean =
    ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true

/**
 * While this is in the composition the idle lock is off, for a screen whose content is shown only once
 * (the recovery code). Leaving it counts as use.
 */
@Composable
fun HoldIdleLock() {
    val tracker = (LocalContext.current.applicationContext as CafeCashierApp).idleTracker
    DisposableEffect(tracker) {
        tracker.hold()
        onDispose { tracker.release() }
    }
}
