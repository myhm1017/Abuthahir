package com.cooldown.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cooldown.app.ui.CooldownTheme
import com.cooldown.app.ui.Palette
import com.cooldown.app.ui.formatClock
import com.cooldown.app.ui.formatEndTime
import kotlinx.coroutines.delay

/** Shown when you try to open a locked app (or a screen that could switch Cooldown off). */
class BlockedActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_APP
        val label = intent.getStringExtra(EXTRA_LABEL) ?: ""
        val endAt = intent.getLongExtra(EXTRA_END, 0L)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goHome()
        })

        setContent {
            CooldownTheme {
                BlockedScreen(mode, label, endAt, onClose = ::goHome)
            }
        }
    }

    private fun goHome() {
        startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }

    companion object {
        const val MODE_APP = "app"
        const val MODE_GUARD = "guard"
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_LABEL = "label"
        private const val EXTRA_END = "end"

        fun intent(context: Context, mode: String, label: String, endAt: Long): Intent =
            Intent(context, BlockedActivity::class.java)
                .putExtra(EXTRA_MODE, mode)
                .putExtra(EXTRA_LABEL, label)
                .putExtra(EXTRA_END, endAt)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
    }
}

private val reminders = listOf(
    "No plan, no trade.",
    "The market will be here tomorrow. Make sure your account is too.",
    "Missing a trade is cheaper than a revenge trade.",
    "Discipline is choosing what you want most over what you want now.",
    "You set this lock for a reason. Trust that version of you.",
)

@Composable
private fun BlockedScreen(mode: String, label: String, endAt: Long, onClose: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val reminder = remember { reminders.random() }
    val guard = mode == BlockedActivity.MODE_GUARD

    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .safeDrawingPadding()
            .padding(28.dp)
    ) {
        Column(
            Modifier.align(Alignment.Center).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier.size(88.dp).background(Palette.DangerDim, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Lock, null, tint = Palette.Danger, modifier = Modifier.size(40.dp))
            }
            Spacer(Modifier.height(28.dp))
            Text(
                if (guard) "Cooldown is protecting your locks" else "$label is locked",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (guard) "Settings for Cooldown can't be opened while an app is locked."
                else "Unlocks ${formatEndTime(endAt)}",
                color = Palette.TextDim,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(36.dp))
            Text(
                formatClock(endAt - now),
                fontSize = 48.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = Palette.Text,
            )
            Text("remaining", color = Palette.TextDim, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(36.dp))
            Text(
                "“$reminder”",
                color = Palette.TextDim,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Button(
            onClick = onClose,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Palette.SurfaceHigh, contentColor = Palette.Text),
        ) { Text("Close") }
    }
}
