package com.cooldown.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cooldown.app.data.AppEntry
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class Preset(val title: String) {
    OneHour("1 hour"),
    FourHours("4 hours"),
    RestOfToday("Rest of today"),
    Tomorrow("Until tomorrow"),
    Custom("Pick date & time"),
}

private val zone: ZoneId get() = ZoneId.systemDefault()
private fun LocalDateTime.toEpoch() = atZone(zone).toInstant().toEpochMilli()
private val timeFmt get() = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DurationSheet(apps: List<AppEntry>, onDismiss: () -> Unit, onConfirm: (Long) -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var preset by remember { mutableStateOf(Preset.Tomorrow) }
    var tomorrowAt by remember { mutableStateOf(LocalTime.of(9, 0)) }
    var custom by remember { mutableStateOf<LocalDateTime?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var pickTomorrowTime by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var pickCustomTimeFor by remember { mutableStateOf<LocalDate?>(null) }
    var confirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis(); delay(1000) }
    }

    fun endFor(p: Preset): Long? = when (p) {
        Preset.OneHour -> now + 3_600_000L
        Preset.FourHours -> now + 4 * 3_600_000L
        Preset.RestOfToday -> LocalDate.now(zone).plusDays(1).atStartOfDay().toEpoch()
        Preset.Tomorrow -> LocalDate.now(zone).plusDays(1).atTime(tomorrowAt).toEpoch()
        Preset.Custom -> custom?.toEpoch()
    }

    val endAt = endFor(preset)
    val valid = endAt != null && endAt > now + 60_000L

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Palette.Surface,
    ) {
        Column(
            Modifier
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
        ) {
            Text("Lock until when?", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                apps.joinToString { it.label },
                color = Palette.TextDim,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
            )
            Spacer(Modifier.height(16.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Preset.entries.forEach { p ->
                    val end = endFor(p)
                    val subtitle = when {
                        p == Preset.Custom && end == null -> "Choose any day and time"
                        p == Preset.RestOfToday -> "Until midnight tonight"
                        p == Preset.Tomorrow -> "Opens again tomorrow · tap the time to change it"
                        end != null -> "Until ${formatEndTime(end)}"
                        else -> ""
                    }
                    OptionRow(
                        title = p.title,
                        subtitle = subtitle,
                        selected = preset == p,
                        trailing = if (p == Preset.Tomorrow) tomorrowAt.format(timeFmt) else null,
                        onTrailingClick = { preset = Preset.Tomorrow; pickTomorrowTime = true },
                        onClick = {
                            preset = p
                            if (p == Preset.Custom) pickDate = true
                        },
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.SurfaceHigh).padding(16.dp)
            ) {
                Column {
                    Text("Locked until", style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
                    Text(
                        if (endAt != null) formatEndTime(endAt) else "—",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (endAt != null) {
                        Text(
                            if (valid) "${formatRemaining(endAt - now)} from now" else "Pick a time in the future",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (valid) Palette.Accent else Palette.Danger,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { confirm = true },
                enabled = valid,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent, contentColor = Palette.Bg),
            ) {
                Text(
                    if (apps.size == 1) "Lock ${apps.first().label}" else "Lock ${apps.size} apps",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (pickTomorrowTime) {
        TimeDialog(
            initial = tomorrowAt,
            onDismiss = { pickTomorrowTime = false },
            onPick = { tomorrowAt = it; pickTomorrowTime = false },
        )
    }

    if (pickDate) {
        val todayUtc = LocalDate.now(zone).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (custom?.toLocalDate() ?: LocalDate.now(zone).plusDays(1))
                .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= todayUtc
            },
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    val ms = state.selectedDateMillis
                    pickDate = false
                    if (ms != null) {
                        pickCustomTimeFor = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                }) { Text("Next") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
            colors = DatePickerDefaults.colors(containerColor = Palette.Surface),
        ) {
            DatePicker(state = state, colors = DatePickerDefaults.colors(containerColor = Palette.Surface))
        }
    }

    pickCustomTimeFor?.let { date ->
        TimeDialog(
            initial = custom?.toLocalTime() ?: LocalTime.of(9, 0),
            onDismiss = { pickCustomTimeFor = null },
            onPick = { custom = date.atTime(it); pickCustomTimeFor = null },
        )
    }

    if (confirm && endAt != null) {
        val names = apps.joinToString { it.label }
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = Palette.Surface,
            title = { Text("Lock in?") },
            text = {
                Text(
                    "$names will be locked until ${formatEndTime(endAt)}.\n\n" +
                        "There is no unlock button. They open again automatically when the timer ends."
                )
            },
            confirmButton = {
                Button(
                    onClick = { confirm = false; onConfirm(endFor(preset) ?: endAt) },
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.Danger, contentColor = Palette.Bg),
                    shape = RoundedCornerShape(12.dp),
                ) { Text("Lock in") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel", color = Palette.TextDim) } },
        )
    }
}

@Composable
private fun OptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    trailing: String?,
    onTrailingClick: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Palette.AccentDim else Palette.SurfaceHigh)
            .border(1.dp, if (selected) Palette.Accent else Palette.Outline, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(20.dp).clip(CircleShape)
                .border(2.dp, if (selected) Palette.Accent else Palette.TextDim, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(10.dp).background(Palette.Accent, CircleShape))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
        }
        if (trailing != null) {
            Text(
                trailing,
                fontWeight = FontWeight.SemiBold,
                color = Palette.Accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Palette.Bg)
                    .clickable(onClick = onTrailingClick)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Surface,
        title = { Text("Unlock time") },
        text = {
            TimePicker(
                state = state,
                colors = TimePickerDefaults.colors(
                    clockDialColor = Palette.SurfaceHigh,
                    selectorColor = Palette.Accent,
                    timeSelectorSelectedContainerColor = Palette.AccentDim,
                    timeSelectorUnselectedContainerColor = Palette.SurfaceHigh,
                    periodSelectorSelectedContainerColor = Palette.AccentDim,
                ),
            )
        },
        confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)) }) { Text("Set") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Palette.TextDim) } },
    )
}
