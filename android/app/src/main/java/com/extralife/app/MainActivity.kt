package com.extralife.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.extralife.app.ui.AppRoot
import com.extralife.app.ui.theme.ExtraLifeTheme
import com.extralife.app.ui.theme.AppLook
import com.extralife.app.ui.theme.DarkMode
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

class MainActivity : ComponentActivity() {

    private val startRoute = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        startRoute.value = intent?.getStringExtra("route")
        setContent {
            val settings by (application as ExtraLifeApp).graph.settings.flow
                .collectAsState(initial = null)
            val s = settings
            if (s != null) {
                ExtraLifeTheme(
                    look = runCatching { AppLook.valueOf(s.look) }.getOrDefault(AppLook.NITIDO),
                    mode = runCatching { DarkMode.valueOf(s.darkMode) }.getOrDefault(DarkMode.SYSTEM),
                ) {
                    AppRoot(startRoute.value) { startRoute.value = null }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        startRoute.value = intent.getStringExtra("route")
    }
}
