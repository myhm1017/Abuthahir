package com.cooldown.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.cooldown.app.data.BlockStore
import com.cooldown.app.ui.CooldownTheme
import com.cooldown.app.ui.HomeScreen
import com.cooldown.app.ui.PickAppsScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Always light status/navigation icons: the app is dark even when the phone is in light mode.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        BlockStore.init(this)
        setContent {
            CooldownTheme {
                var picking by rememberSaveable { mutableStateOf(false) }
                if (picking) {
                    PickAppsScreen(onBack = { picking = false }, onLocked = { picking = false })
                } else {
                    HomeScreen(onAddLock = { picking = true })
                }
            }
        }
    }
}
