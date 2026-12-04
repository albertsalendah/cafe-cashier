package com.albertsalendah.cafecashier

import android.content.Context
import android.os.Bundle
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settingsDao = (application as CafeCashierApp).database.settingsDao()
        setContent {
            // Wait for the first read of the settings so the app doesn't flash the wrong colours.
            // A saved accent colour applies at once, everywhere.
            val accent by remember { settingsDao.observe().map { AccentState(it?.accentColor) } }
                .collectAsStateWithLifecycle(initialValue = null)
            accent?.let { state ->
                CafeCashierTheme(accentColor = state.argb) {
                    AppGate()
                }
            }
        }
    }
}
