package com.vidforge.app.ui.export

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.net.Uri
import com.vidforge.app.media.CompressionMode
import com.vidforge.app.media.Destination
import com.vidforge.app.media.FileResult
import com.vidforge.app.media.SaveTarget
import com.vidforge.app.media.EditState
import com.vidforge.app.media.ExportPlan
import com.vidforge.app.media.ExportSettings
import com.vidforge.app.media.ExportState
import com.vidforge.app.media.MediaInfo
import com.vidforge.app.media.OutputFormat
import com.vidforge.app.media.Quality
import com.vidforge.app.media.VideoCodec
import com.vidforge.app.media.formatBytes
import com.vidforge.app.media.formatTime
import com.vidforge.app.media.savingsPercent
import com.vidforge.app.ui.components.AppCard
import com.vidforge.app.ui.components.ChipRow
import com.vidforge.app.ui.components.GradientButton
import com.vidforge.app.ui.components.KeyValue
import com.vidforge.app.ui.components.PillChip
import com.vidforge.app.ui.components.SavingsBadge
import com.vidforge.app.ui.components.SectionLabel
import com.vidforge.app.ui.components.Segmented
import com.vidforge.app.ui.components.SoftButton
import com.vidforge.app.ui.components.bouncyClick
import com.vidforge.app.ui.theme.Cyan
import com.vidforge.app.ui.theme.LocalExtra
import com.vidforge.app.ui.theme.Amber
import com.vidforge.app.ui.theme.Mint
import com.vidforge.app.ui.theme.Rose
import com.vidforge.app.ui.theme.Violet
import kotlin.math.min
import kotlin.math.roundToInt

private val RESOLUTIONS = listOf(0 to "Original", 2160 to "4K", 1440 to "1440p", 1080 to "1080p", 720 to "720p", 480 to "480p", 360 to "360p")
private val FRAME_RATES = listOf(0 to "Original", 60 to "60", 30 to "30", 24 to "24")

@Composable
fun ExportSheetContent(
    info: MediaInfo,
    edit: EditState,
    settings: ExportSettings,
    plan: ExportPlan,
    codecs: Set<VideoCodec>,
    onSettings: (ExportSettings) -> Unit,
    onStart: () -> Unit,
    saveTarget: SaveTarget = SaveTarget.Original,
    destination: Destination? = null,
    plannedName: String = "",
    onSaveTarget: (SaveTarget) -> Unit = {},
    onChooseFolder: () -> Unit = {},
) {
    val formats = if (info.isAudioOnly) listOf(OutputFormat.M4A) else OutputFormat.entries.toList()
    val fmt = if (info.isAudioOnly) OutputFormat.M4A else settings.format
    val canFastCopy = fmt == OutputFormat.MP4 && !edit.hasVisualEdits && !edit.hasTimeEdits && edit.volume == 1f
    val fast = settings.keepOriginalQuality && canFastCopy
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Column {
            Text("Export", style = MaterialTheme.typography.headlineSmall)
            Text("Choose a format and how small you want it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (formats.size > 1) {
            Column {
                SectionLabel("Format")
                Segmented(formats.map { "${it.label} · ${it.desc}" }, formats.indexOf(fmt)) { onSettings(settings.copy(format = formats[it])) }
            }
        }

        when (fmt) {
            OutputFormat.MP4 -> {
                ToggleRow(
                    "Keep original quality",
                    if (canFastCopy) "Lossless fast trim: no re-encoding, same size per second" else "Not available with crop, rotate, speed or volume edits",
                    fast, canFastCopy,
                ) { onSettings(settings.copy(keepOriginalQuality = it)) }
                if (!fast) {
                    Column {
                        SectionLabel("Video codec")
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            VideoCodec.entries.filter { it in codecs }.forEach { c ->
                                CodecCard(c, c == settings.codec, best = c == VideoCodec.HEVC) { onSettings(settings.copy(codec = c)) }
                            }
                        }
                    }
                    Column {
                        SectionLabel("Compression")
                        Segmented(listOf("By quality", "Target size"), if (settings.mode == CompressionMode.QUALITY) 0 else 1) {
                            onSettings(settings.copy(mode = if (it == 0) CompressionMode.QUALITY else CompressionMode.TARGET_SIZE))
                        }
                        Spacer(Modifier.height(14.dp))
                        if (settings.mode == CompressionMode.QUALITY) QualityPicker(settings, onSettings)
                        else TargetPicker(info.sizeBytes, settings, onSettings)
                    }
                    Column {
                        SectionLabel("Resolution") {
                            Text("${plan.width} × ${plan.height}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        val short = min(info.width, info.height)
                        ChipRow(RESOLUTIONS, RESOLUTIONS.firstOrNull { it.first == settings.shortSide } ?: RESOLUTIONS[0], { it.second },
                            enabled = { it.first == 0 || it.first < short }) { onSettings(settings.copy(shortSide = it.first)) }
                    }
                    Column {
                        SectionLabel("Frame rate") {
                            if (info.fps > 0) Text("source ${info.fps.roundToInt()} fps", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        ChipRow(FRAME_RATES, FRAME_RATES.firstOrNull { it.first == settings.fps } ?: FRAME_RATES[0], { it.second },
                            enabled = { it.first == 0 || info.fps <= 0 || it.first < info.fps - 0.5f }) { onSettings(settings.copy(fps = it.first)) }
                    }
                    if (info.hasAudio && !edit.removeAudio) AudioPicker(settings, onSettings)
                }
            }
            OutputFormat.M4A -> AudioPicker(settings, onSettings)
            OutputFormat.GIF -> {
                Column {
                    SectionLabel("GIF width")
                    ChipRow(listOf(320, 480, 640, 800), settings.gifWidth, { "$it px" }) { onSettings(settings.copy(gifWidth = it)) }
                }
                Column {
                    SectionLabel("Frames per second")
                    ChipRow(listOf(8, 10, 12, 15, 20), settings.gifFps, { "$it fps" }) { onSettings(settings.copy(gifFps = it)) }
                }
                if (edit.outputDurationMs > 15_000) {
                    Text("Tip: GIFs get big fast. Trim to under 10 seconds for best results.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        SaveToPicker(saveTarget, onSaveTarget, onChooseFolder) {
            if (destination != null && plannedName.isNotEmpty()) DestinationLine("${destination.label}/$plannedName", destination.note)
        }
        EstimateCard(info, settings.copy(format = fmt), plan, fast)
        GradientButton("Start export", Modifier.fillMaxWidth(), icon = Icons.Rounded.Bolt, onClick = onStart)
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    AppCard(Modifier.fillMaxWidth(), radius = 18.dp, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = if (enabled) cs.onSurface else cs.onSurfaceVariant)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked, onChange, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = cs.primary, checkedThumbColor = Color.White))
        }
    }
}

@Composable
internal fun CodecPicker(settings: ExportSettings, codecs: Set<VideoCodec>, onSettings: (ExportSettings) -> Unit) {
    Column {
        SectionLabel("Video codec")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            VideoCodec.entries.filter { it in codecs }.forEach { c ->
                CodecCard(c, c == settings.codec, best = c == VideoCodec.HEVC) { onSettings(settings.copy(codec = c)) }
            }
        }
    }
}

/** "Save to": next to the original (default), the VidForge folder, or a folder the user picks. */
@Composable
fun SaveToPicker(target: SaveTarget, onTarget: (SaveTarget) -> Unit, onChooseFolder: () -> Unit, footer: @Composable () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Column {
        SectionLabel("Save to")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OptionCard("Original folder", "Same place as the original file", target is SaveTarget.Original, icon = Icons.Rounded.Folder) {
                onTarget(SaveTarget.Original)
            }
            OptionCard("VidForge folder", "Movies, Music or Pictures › VidForge", target is SaveTarget.AppFolder, icon = Icons.Rounded.FolderSpecial) {
                onTarget(SaveTarget.AppFolder)
            }
            val chosen = target as? SaveTarget.Folder
            OptionCard(
                if (chosen != null) chosen.label else "Choose a folder…",
                if (chosen != null) "Tap to pick a different folder" else "Any folder on your phone or SD card",
                chosen != null, icon = Icons.Rounded.CreateNewFolder, onClick = onChooseFolder,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Keeps the original file name. If that name is taken, it becomes name (1), name (2)… Nothing is ever overwritten.",
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
        )
        footer()
    }
}

/** Where a file will be saved, plus the reason if it can't go where the user asked. */
@Composable
internal fun DestinationLine(path: String, note: String?) {
    val cs = MaterialTheme.colorScheme
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.Top) {
        Icon(Icons.Rounded.Folder, null, tint = cs.primary, modifier = Modifier.size(16.dp).padding(top = 1.dp))
        Spacer(Modifier.width(6.dp))
        Text(path, style = MaterialTheme.typography.labelMedium, color = cs.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    if (note != null) {
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Info, null, tint = Amber, modifier = Modifier.size(16.dp).padding(top = 1.dp))
            Spacer(Modifier.width(6.dp))
            Text(note, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
internal fun OptionCard(
    title: String, subtitle: String, selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null, badge: String? = null, onClick: () -> Unit,
) {
    val x = LocalExtra.current
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) cs.primary.copy(alpha = 0.10f) else x.subtle)
            .border(1.5.dp, if (selected) cs.primary.copy(alpha = 0.7f) else Color.Transparent, RoundedCornerShape(18.dp))
            .bouncyClick(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(20.dp).clip(CircleShape)
                .background(if (selected) x.gradient else SolidColor(Color.Transparent))
                .border(2.dp, if (selected) Color.Transparent else cs.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(13.dp)) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        if (icon != null) Icon(icon, null, tint = if (selected) cs.primary else cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
        if (badge != null) {
            Text(badge, style = MaterialTheme.typography.labelSmall, color = Mint,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Mint.copy(alpha = 0.14f)).padding(horizontal = 7.dp, vertical = 3.dp))
        }
    }
}

@Composable
private fun CodecCard(c: VideoCodec, selected: Boolean, best: Boolean, onClick: () -> Unit) {
    val x = LocalExtra.current
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) cs.primary.copy(alpha = 0.10f) else x.subtle)
            .border(1.5.dp, if (selected) cs.primary.copy(alpha = 0.7f) else Color.Transparent, RoundedCornerShape(18.dp))
            .bouncyClick(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(20.dp).clip(CircleShape)
                .background(if (selected) x.gradient else SolidColor(Color.Transparent))
                .border(2.dp, if (selected) Color.Transparent else cs.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (selected) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(13.dp)) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(c.label, style = MaterialTheme.typography.titleSmall)
            Text(c.note, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        if (best) {
            Text("BEST", style = MaterialTheme.typography.labelSmall, color = Mint,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Mint.copy(alpha = 0.14f)).padding(horizontal = 7.dp, vertical = 3.dp))
        }
    }
}

@Composable
internal fun QualityPicker(settings: ExportSettings, onSettings: (ExportSettings) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val levels = Quality.entries
    var drag by remember(settings.quality) { mutableStateOf(levels.indexOf(settings.quality).toFloat()) }
    val q = levels[drag.roundToInt().coerceIn(0, levels.lastIndex)]
    Column {
        Slider(
            value = drag,
            onValueChange = { drag = it },
            onValueChangeFinished = { onSettings(settings.copy(quality = levels[drag.roundToInt()])) },
            valueRange = 0f..levels.lastIndex.toFloat(),
            steps = levels.size - 2,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = cs.primary, inactiveTrackColor = cs.surfaceVariant,
                activeTickColor = Color.White.copy(alpha = 0.6f), inactiveTickColor = cs.onSurfaceVariant.copy(alpha = 0.4f)),
        )
        Row {
            Text("Best quality", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("Smallest file", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        }
        Spacer(Modifier.height(10.dp))
        AppCard(Modifier.fillMaxWidth(), radius = 16.dp, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
            Column {
                Text(q.label, style = MaterialTheme.typography.titleSmall)
                Text(q.desc, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun TargetPicker(sourceBytes: Long, settings: ExportSettings, onSettings: (ExportSettings) -> Unit, perFile: Boolean = false) {
    val x = LocalExtra.current
    val cs = MaterialTheme.colorScheme
    var text by remember(settings.targetMb) { mutableStateOf(settings.targetMb.let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(16.dp)).background(x.subtle).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = text,
                onValueChange = { v ->
                    text = v.filter { it.isDigit() || it == '.' }.take(7)
                    text.toFloatOrNull()?.takeIf { it > 0.1f }?.let { onSettings(settings.copy(targetMb = it)) }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = MaterialTheme.typography.headlineSmall.copy(color = cs.onSurface),
                cursorBrush = SolidColor(cs.primary),
                modifier = Modifier.weight(1f),
            )
            Text("MB", style = MaterialTheme.typography.titleMedium, color = cs.onSurfaceVariant)
        }
        val mb = if (perFile) 0f else sourceBytes / 1048576f
        val options = buildList {
            if (mb > 4) { add((mb * 0.5f).roundToInt().coerceAtLeast(1)); add((mb * 0.25f).roundToInt().coerceAtLeast(1)) }
            addAll(listOf(10, 25, 50, 100))
        }.distinct().filter { mb <= 0 || it < mb }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            options.take(5).forEach { o -> PillChip("$o MB", settings.targetMb.roundToInt() == o) { onSettings(settings.copy(targetMb = o.toFloat())) } }
        }
        Text(if (perFile) "Each file aims for this size. Files already smaller are just compressed by quality." else "The bitrate is calculated to land close to this size.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
    }
}

@Composable
internal fun AudioPicker(settings: ExportSettings, onSettings: (ExportSettings) -> Unit) {
    Column {
        SectionLabel("Audio quality")
        ChipRow(listOf(64, 96, 128, 192, 256), settings.audioKbps, { "$it kbps" }) { onSettings(settings.copy(audioKbps = it)) }
    }
}

@Composable
private fun EstimateCard(info: MediaInfo, settings: ExportSettings, plan: ExportPlan, fast: Boolean) {
    val x = LocalExtra.current
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Violet.copy(alpha = 0.14f), Cyan.copy(alpha = 0.08f))))
            .border(1.dp, cs.primary.copy(alpha = 0.25f), RoundedCornerShape(22.dp))
            .padding(18.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KeyValue("Original", formatBytes(info.sizeBytes), Modifier.weight(1f))
                Icon(Icons.Rounded.PlayArrow, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(14.dp))
                KeyValue("Estimated", "≈ " + formatBytes(plan.estimatedBytes), Modifier.weight(1f))
                if (info.sizeBytes > 0 && plan.estimatedBytes > 0) SavingsBadge(savingsPercent(info.sizeBytes, plan.estimatedBytes))
            }
            Spacer(Modifier.height(10.dp))
            val details = buildList {
                when (settings.format) {
                    OutputFormat.MP4 -> {
                        add("${plan.width}×${plan.height}")
                        if (fast) add("original streams") else {
                            add(settings.codec.label.substringBefore(" ·"))
                            add(String.format(java.util.Locale.US, "%.1f Mbps", plan.videoBitrate / 1e6))
                        }
                        add("${plan.fps.roundToInt()} fps")
                    }
                    OutputFormat.M4A -> { add("AAC"); add("${plan.audioBitrate / 1000} kbps") }
                    OutputFormat.GIF -> { add("${plan.width}×${plan.height}"); add("${settings.gifFps} fps") }
                }
                add(formatTime(plan.durationMs, false))
            }
            Text(details.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
    }
}

/* ------------------------------------------------------------------ progress / result */

@Composable
fun ExportOverlay(
    state: ExportState,
    onCancel: () -> Unit,
    onOpen: (Uri, String) -> Unit,
    onShare: (Uri, String) -> Unit,
    onBackToEditor: () -> Unit,
    onHome: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxSize()
            .background(cs.background)
            .windowInsetsPadding(WindowInsets.systemBars)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            is ExportState.Running -> Running(state, onCancel)
            is ExportState.Done -> Done(state, { onOpen(it.uri, it.mime) }, { onShare(it.uri, it.mime) }, onBackToEditor, onHome)
            is ExportState.BatchDone -> BatchDone(state, onOpen, onBackToEditor, onHome)
            is ExportState.Failed -> Failed(state.message, onBackToEditor)
            else -> Unit
        }
    }
}

@Composable
private fun Running(s: ExportState.Running, onCancel: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val p by animateFloatAsState(s.progress, tween(400), label = "p")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(230.dp), contentAlignment = Alignment.Center) {
            val track = cs.surfaceVariant
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 16.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                drawArc(
                    Brush.sweepGradient(listOf(Violet, Cyan, Violet)),
                    -90f, 360f * p, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${(p * 100).roundToInt()}%", style = MaterialTheme.typography.displaySmall.copy(fontSize = 44.sp))
                Text(s.stage, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(32.dp))
        Text(s.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            s.etaSec?.let { "About ${formatTime(it * 1000, false)} left" } ?: "Estimating time…",
            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text("You can switch apps; the export keeps running.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant.copy(alpha = 0.75f))
        Spacer(Modifier.height(36.dp))
        SoftButton("Cancel", icon = Icons.Rounded.Close, onClick = onCancel)
    }
}

@Composable
private fun Done(s: ExportState.Done, onOpen: (ExportState.Done) -> Unit, onShare: (ExportState.Done) -> Unit, onBack: () -> Unit, onHome: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val x = LocalExtra.current
    val pop = remember { Animatable(0.4f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow)) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.size(104.dp).scale(pop.value).clip(CircleShape).background(x.gradient), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(54.dp))
        }
        Spacer(Modifier.height(22.dp))
        Text("Saved!", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(4.dp))
        Text("${s.location}/${s.name}", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (s.note != null) {
            Spacer(Modifier.height(6.dp))
            Text(s.note, style = MaterialTheme.typography.bodySmall, color = Amber, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(24.dp))
        AppCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KeyValue("Before", formatBytes(s.inBytes), Modifier.weight(1f))
                    KeyValue("After", formatBytes(s.outBytes), Modifier.weight(1f))
                    if (s.inBytes > 0) SavingsBadge(savingsPercent(s.inBytes, s.outBytes))
                }
                Row {
                    if (s.width > 0) KeyValue("Resolution", "${s.width}×${s.height}", Modifier.weight(1f))
                    KeyValue("Length", formatTime(s.durationMs, false), Modifier.weight(1f))
                    KeyValue("Took", formatTime(s.elapsedMs, false), Modifier.weight(1f))
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GradientButton("Play", Modifier.weight(1f), icon = Icons.Rounded.PlayArrow) { onOpen(s) }
            SoftButton("Share", Modifier.weight(1f).height(56.dp), icon = Icons.Rounded.Share) { onShare(s) }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton("Keep editing", Modifier.weight(1f), onClick = onBack)
            SoftButton("New video", Modifier.weight(1f), icon = Icons.Rounded.Home, onClick = onHome)
        }
    }
}

@Composable
private fun Failed(message: String, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(Rose.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.ErrorOutline, null, tint = Rose, modifier = Modifier.size(48.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text("Export failed", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        GradientButton("Back to editor", onClick = onBack)
    }
}

@Composable
private fun BatchDone(s: ExportState.BatchDone, onOpen: (Uri, String) -> Unit, onDone: () -> Unit, onHome: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val x = LocalExtra.current
    val saved = s.saved
    val inBytes = saved.sumOf { it.inBytes }
    val outBytes = saved.sumOf { it.outBytes }
    val failed = s.results.size - saved.size
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(88.dp).clip(CircleShape).background(if (saved.isNotEmpty()) x.gradient else SolidColor(Rose.copy(alpha = 0.14f))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (saved.isNotEmpty()) Icons.Rounded.Check else Icons.Rounded.ErrorOutline, null,
                tint = if (saved.isNotEmpty()) Color.White else Rose, modifier = Modifier.size(46.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(
            when {
                failed == 0 -> if (saved.size == 1) "1 file saved" else "All ${saved.size} files saved"
                saved.isEmpty() -> "Nothing was saved"
                else -> "${saved.size} of ${s.results.size} files saved"
            },
            style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text("Took ${formatTime(s.elapsedMs, false)}", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        if (saved.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            AppCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KeyValue("Before", formatBytes(inBytes), Modifier.weight(1f))
                    KeyValue("After", formatBytes(outBytes), Modifier.weight(1f))
                    if (inBytes > 0) SavingsBadge(savingsPercent(inBytes, outBytes))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            s.results.forEach { r -> ResultRow(r) { r.uri?.let { onOpen(it, r.mime) } } }
        }
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GradientButton(if (failed > 0 && saved.isNotEmpty()) "Back to list" else "Done", Modifier.weight(1f), onClick = onDone)
            SoftButton("Home", Modifier.weight(1f).height(56.dp), icon = Icons.Rounded.Home, onClick = onHome)
        }
        if (failed > 0) {
            Spacer(Modifier.height(10.dp))
            Text("Files that weren't saved stay in the list so you can try again.", style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ResultRow(r: FileResult, onOpen: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    AppCard(Modifier.fillMaxWidth().then(if (r.ok) Modifier.bouncyClick(onClick = onOpen) else Modifier), radius = 16.dp,
        padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 11.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (r.ok) Icons.Rounded.Check else Icons.Rounded.ErrorOutline, null, tint = if (r.ok) Mint else Rose, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(r.name ?: r.source, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (r.ok) "${r.location} · ${formatBytes(r.inBytes)} → ${formatBytes(r.outBytes)}" else r.error.orEmpty(),
                    style = MaterialTheme.typography.bodySmall, color = if (r.ok) cs.onSurfaceVariant else Rose, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (r.note != null) Text(r.note, style = MaterialTheme.typography.bodySmall, color = Amber, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (r.ok && r.inBytes > 0) { Spacer(Modifier.width(8.dp)); SavingsBadge(savingsPercent(r.inBytes, r.outBytes)) }
        }
    }
}
