package com.albertsalendah.cafecashier

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.albertsalendah.cafecashier.data.LanguageStore
import com.albertsalendah.cafecashier.data.withLanguage
import com.albertsalendah.cafecashier.ui.session.AppGate
import com.albertsalendah.cafecashier.ui.theme.CafeCashierTheme
import kotlinx.coroutines.flow.map

// The accent colour once the settings have been read (the colour itself may still be null = none).
private data class AccentState(val argb: Int?)

class MainActivity : ComponentActivity() {

    // Every screen reads its texts, dates and so on through this context, so the chosen language
    // (Settings > Language) applies everywhere. Changing it recreates the activity.
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withLanguage(LanguageStore(newBase).get()))
    }

    private val idleTracker get() = (application as CafeCashierApp).idleTracker

    // Idle lock (Phase 5a-2): every touch and key press in the app's own window counts as use. The event
    // is only noted, never consumed.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        idleTracker.touch()
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        idleTracker.touch()
        return super.dispatchKeyEvent(event)
    }

    // The camera, photo picker and file pickers are opened through the Activity Result API, which ends here.
    // While one of them is in front the app is not used but must not lock (a typed form would be lost).
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        super.startActivityForResult(intent, requestCode, options)
        idleTracker.externalOpened()
    }

    @Deprecated("Called by the framework when a screen opened for a result returns")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        idleTracker.externalClosed()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settingsDao = (application as CafeCashierApp).database.settingsDao()
        val businessClock = (application as CafeCashierApp).businessClock
        setContent {
            // Wait for the first read of the settings so the app doesn't flash the wrong colours.
            // A saved accent colour applies at once, everywhere.
            val accent by remember { settingsDao.observe().map { AccentState(it?.accentColor) } }
                .collectAsStateWithLifecycle(initialValue = null)
            // Also wait for the new-day hour, so no screen ever works out "today" with the default hour (G0.1).
            val clockReady by businessClock.isLoaded.collectAsStateWithLifecycle()
            accent?.let { state ->
                if (clockReady) {
                    CafeCashierTheme(accentColor = state.argb) {
                        AppGate()
                    }
                }
            }
        }
    }
}
