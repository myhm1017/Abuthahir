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
import androidx.compose.material.icons.filled.CheckCircle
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
import com.cooldown.app.data.BlockStore
import com.cooldown.app.ui.CooldownTheme
import com.cooldown.app.ui.Palette
import com.cooldown.app.ui.formatClock
import com.cooldown.app.ui.formatEndTime
import kotlinx.coroutines.delay

/** Shown when you try to open a locked app (or the page that switches Cooldown off). */
class BlockedActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BlockStore.init(this)
        val pkg = intent.getStringExtra(EXTRA_PKG) // null = tamper-protection page

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goHome()
        })

        setContent {
            CooldownTheme {
                BlockedScreen(pkg, onClose = ::goHome, onOpen = { openApp(it) })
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

    private fun openApp(pkg: String) {
        packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
        finish()
    }

    companion object {
        private const val EXTRA_PKG = "pkg"
        private const val FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TASK or
            Intent.FLAG_ACTIVITY_NO_ANIMATION

        fun forApp(context: Context, pkg: String): Intent =
            Intent(context, BlockedActivity::class.java).putExtra(EXTRA_PKG, pkg).addFlags(FLAGS)

        fun forGuard(context: Context): Intent =
            Intent(context, BlockedActivity::class.java).addFlags(FLAGS)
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
private fun BlockedScreen(pkg: String?, onClose: () -> Unit, onOpen: (String) -> Unit) {
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            BlockStore.refresh()
            tick++
            delay(1000)
        }
    }
    val reminder = remember { reminders.random() }
    val guard = pkg == null
    val context = androidx.compose.ui.platform.LocalContext.current

    // Re-read every second so the countdown always matches the real lock.
    val block = remember(tick) {
        if (guard) BlockStore.blocks.value.maxByOrNull { BlockStore.remaining(it) }
        else BlockStore.blocks.value.firstOrNull { it.packageName == pkg }
    }
    val remaining = block?.let { BlockStore.remaining(it) } ?: 0L
    val label = block?.label ?: pkg?.let { p ->
        runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString()
        }.getOrNull()
    } ?: "This app"
    val unlocked = remaining <= 0L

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
                Modifier.size(88.dp).background(if (unlocked) Palette.AccentDim else Palette.DangerDim, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (unlocked) Icons.Filled.CheckCircle else Icons.Filled.Lock, null,
                    tint = if (unlocked) Palette.Accent else Palette.Danger,
                    modifier = Modifier.size(40.dp),
                )
            }
            Spacer(Modifier.height(28.dp))
            Text(
                when {
                    unlocked && guard -> "No apps are locked"
                    unlocked -> "$label is unlocked"
                    guard -> "Blocking can't be switched off right now"
                    else -> "$label is locked"
                },
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    unlocked -> "The timer has ended."
                    guard -> "Cooldown's blocking switch is protected until your locks end. " +
                        "To remove Cooldown completely, uninstall it — that always works."
                    else -> "Unlocks ${formatEndTime(System.currentTimeMillis() + remaining)}"
                },
                color = Palette.TextDim,
                textAlign = TextAlign.Center,
            )
            if (!unlocked) {
                Spacer(Modifier.height(36.dp))
                Text(
                    formatClock(remaining),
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
        }
        if (unlocked && pkg != null) {
            Button(
                onClick = { onOpen(pkg) },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent, contentColor = Palette.Bg),
            ) { Text("Open $label") }
        } else {
            Button(
                onClick = onClose,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Palette.SurfaceHigh, contentColor = Palette.Text),
            ) { Text("Close") }
        }
    }
}
