package com.cooldown.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cooldown.app.data.AppEntry
import com.cooldown.app.data.BlockStore
import com.cooldown.app.data.InstalledApps

@Composable
fun PickAppsScreen(onBack: () -> Unit, onLocked: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onBack)

    val apps by produceState<List<AppEntry>?>(null) { value = InstalledApps.load(context) }
    val locked by BlockStore.blocks.collectAsState()
    val lockedByPkg = remember(locked) { locked.associateBy { it.packageName } }
    var query by rememberSaveable { mutableStateOf("") }
    val selected = remember { mutableStateListOf<String>() }
    var showDuration by remember { mutableStateOf(false) }

    val filtered = remember(apps, query) {
        apps.orEmpty().filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }
    }

    Column(
        Modifier.fillMaxSize().background(Palette.Bg).statusBarsPadding().navigationBarsPadding()
    ) {
        Row(Modifier.padding(start = 8.dp, end = 20.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text("Choose apps to lock", style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (selected.isEmpty()) "Tap to select" else "${selected.size} selected",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.TextDim,
                )
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            placeholder = { Text("Search apps") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, "Clear") }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Palette.Surface,
                unfocusedContainerColor = Palette.Surface,
                focusedBorderColor = Palette.Accent,
                unfocusedBorderColor = Palette.Outline,
            ),
        )

        Box(Modifier.weight(1f)) {
            if (apps == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center), color = Palette.Accent)
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(filtered, key = { it.packageName }) { app ->
                        val isSelected = app.packageName in selected
                        val lockedUntil = lockedByPkg[app.packageName]?.let { BlockStore.unlockTime(it) }
                        AppRow(app, isSelected, lockedUntil) {
                            if (isSelected) selected.remove(app.packageName) else selected.add(app.packageName)
                        }
                    }
                }
            }
        }

        Button(
            onClick = { showDuration = true },
            enabled = selected.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(20.dp).height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Palette.Accent,
                contentColor = Palette.Bg,
                disabledContainerColor = Palette.SurfaceHigh,
                disabledContentColor = Palette.TextDim,
            ),
        ) {
            Text(
                if (selected.isEmpty()) "Select at least one app" else "Next: choose how long",
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }

    if (showDuration) {
        val chosen = apps.orEmpty().filter { it.packageName in selected }
        DurationSheet(
            apps = chosen,
            onDismiss = { showDuration = false },
            onConfirm = { endAt ->
                BlockStore.lock(chosen.map { it.packageName to it.label }, endAt)
                showDuration = false
                onLocked()
            },
        )
    }
}

@Composable
private fun AppRow(app: AppEntry, selected: Boolean, lockedUntil: Long?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Palette.AccentDim else Palette.Bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app.packageName, size = 40)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(app.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (lockedUntil != null) {
                Text(
                    "Locked · until ${formatEndTime(lockedUntil)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.Danger,
                )
            }
        }
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(if (selected) Palette.Accent else Palette.Bg)
                .border(2.dp, if (selected) Palette.Accent else Palette.Outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Filled.Check, null, tint = Palette.Bg, modifier = Modifier.size(16.dp))
        }
    }
}
