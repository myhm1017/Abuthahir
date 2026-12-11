package com.cooldown.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cooldown.app.data.Block
import com.cooldown.app.data.BlockStore
import com.cooldown.app.data.InstalledApps
import com.cooldown.app.service.BlockerService
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(onAddLock: () -> Unit) {
    val context = LocalContext.current
    val blocks by BlockStore.blocks.collectAsState()
    val guard by BlockStore.tamperGuard.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var serviceOn by remember { mutableStateOf(BlockerService.isEnabled(context)) }

    // One tick per second: live countdowns, automatic release, service status.
    LaunchedEffect(Unit) {
        while (true) {
            BlockStore.refresh()
            now = System.currentTimeMillis()
            serviceOn = BlockerService.isEnabled(context)
            delay(1000)
        }
    }

    Scaffold(
        containerColor = Palette.Bg,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddLock,
                containerColor = Palette.Accent,
                contentColor = Palette.Bg,
                shape = RoundedCornerShape(18.dp),
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Lock apps", style = MaterialTheme.typography.labelLarge) },
            )
        },
    ) { inner ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp, end = 20.dp,
                top = inner.calculateTopPadding() + 24.dp,
                bottom = inner.calculateBottomPadding() + 110.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(Modifier.padding(bottom = 8.dp)) {
                    Text("Cooldown", style = MaterialTheme.typography.headlineLarge)
                    Spacer(Modifier.height(4.dp))
                    Text("Lock the app. Keep the plan.", color = Palette.TextDim)
                }
            }

            if (!serviceOn) item { SetupCard(hasLocks = blocks.isNotEmpty()) }

            item {
                SectionLabel(if (blocks.isEmpty()) "LOCKED NOW" else "LOCKED NOW · ${blocks.size}")
            }
            if (blocks.isEmpty()) {
                item { EmptyCard() }
            } else {
                items(blocks, key = { it.packageName }) { BlockCard(it, now) }
            }

            item { Spacer(Modifier.height(8.dp)); SectionLabel("PROTECTION") }
            item {
                GuardCard(
                    enabled = guard,
                    locked = blocks.isNotEmpty(),
                    onChange = { on ->
                        if (!BlockStore.setTamperGuard(on)) {
                            Toast.makeText(context, "Can't turn off while apps are locked", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
            item { SafetyCard() }
        }
    }
}

@Composable
private fun SafetyCard() {
    CardBox {
        Column {
            Text("Emergency exit", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Uninstalling Cooldown always works, even during a lock, and instantly releases every app. " +
                    "Cooldown changes nothing else on your phone, so everything goes back to normal.",
                style = MaterialTheme.typography.bodySmall,
                color = Palette.TextDim,
            )
        }
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.SemiBold,
        color = Palette.TextDim,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
    )
}

@Composable
fun CardBox(
    modifier: Modifier = Modifier,
    color: androidx.compose.ui.graphics.Color = Palette.Surface,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(color)
            .border(1.dp, Palette.Outline, RoundedCornerShape(20.dp))
            .padding(18.dp)
    ) { content() }
}

@Composable
fun AppIcon(packageName: String, size: Int = 44) {
    val context = LocalContext.current
    val icon = remember(packageName) { InstalledApps.icon(context, packageName) }
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(12.dp)).background(Palette.SurfaceHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Image(icon, null, Modifier.fillMaxSize())
    }
}

@Composable
private fun BlockCard(block: Block, now: Long) {
    // `now` changes every second, which re-runs this and keeps the countdown live.
    val remaining = remember(now, block) { BlockStore.remaining(block) }
    val progress = remember(now, block) { BlockStore.progress(block) }
    CardBox {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    AppIcon(block.packageName)
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(0.dp)
                            .size(18.dp)
                            .background(Palette.Danger, CircleShape)
                            .border(2.dp, Palette.Surface, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Lock, null, tint = Palette.Bg, modifier = Modifier.size(10.dp))
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(block.label, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Text(
                        "Unlocks ${formatEndTime(now + remaining)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Palette.TextDim,
                    )
                }
                Text(
                    formatRemaining(remaining),
                    color = Palette.Accent,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(14.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = Palette.Accent,
                trackColor = Palette.SurfaceHigh,
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}

@Composable
private fun EmptyCard() {
    CardBox {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(56.dp).background(Palette.AccentDim, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Lock, null, tint = Palette.Accent) }
            Spacer(Modifier.height(12.dp))
            Text("Nothing locked", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Done trading for the day? Tap Lock apps and choose until when.",
                color = Palette.TextDim,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun SetupCard(hasLocks: Boolean) {
    val context = LocalContext.current
    CardBox(color = Palette.WarnDim) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, null, tint = Palette.Warn)
                Spacer(Modifier.width(10.dp))
                Text(
                    if (hasLocks) "Blocking is OFF – your locks aren't enforced" else "Turn on blocking",
                    style = MaterialTheme.typography.titleMedium,
                    color = Palette.Warn,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Cooldown uses an Accessibility service to stop locked apps from opening. " +
                    "In Settings, open Installed apps (or Downloaded apps) → Cooldown → turn it on.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Switch greyed out (\"Restricted setting\")? Tap App info → ⋮ (top right) → " +
                    "Allow restricted settings, then try again.",
                style = MaterialTheme.typography.bodySmall,
                color = Palette.TextDim,
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.Warn, contentColor = Palette.Bg),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("Open settings") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }) { Text("App info", color = Palette.Warn) }
            }
        }
    }
}

@Composable
private fun GuardCard(enabled: Boolean, locked: Boolean, onChange: (Boolean) -> Unit) {
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Tamper protection", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (locked && enabled) "Active: the switch that turns Cooldown's blocking off is protected until your locks end."
                    else "While apps are locked, protect the switch that turns Cooldown's blocking off. " +
                        "Can only be turned off when nothing is locked.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.TextDim,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = enabled,
                onCheckedChange = onChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Palette.Bg,
                    checkedTrackColor = Palette.Accent,
                    uncheckedTrackColor = Palette.SurfaceHigh,
                ),
            )
        }
    }
}
