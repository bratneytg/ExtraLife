package com.extralife.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.extralife.app.ui.AppRoot
import com.extralife.app.ui.theme.ExtraLifeTheme

class MainActivity : ComponentActivity() {

    private val startRoute = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        startRoute.value = intent?.getStringExtra("route")
        setContent {
            ExtraLifeTheme {
                AppRoot(startRoute.value) { startRoute.value = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        startRoute.value = intent.getStringExtra("route")
    }
}
