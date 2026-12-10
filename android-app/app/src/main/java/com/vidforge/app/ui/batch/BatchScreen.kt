package com.vidforge.app.ui.batch

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vidforge.app.BatchItem
import com.vidforge.app.media.CompressionMode
import com.vidforge.app.media.Destination
import com.vidforge.app.media.ExportPlan
import com.vidforge.app.media.ExportSettings
import com.vidforge.app.media.OutputFormat
import com.vidforge.app.media.SaveTarget
import com.vidforge.app.media.VideoCodec
import com.vidforge.app.media.formatBytes
import com.vidforge.app.media.formatTime
import com.vidforge.app.media.savingsPercent
import com.vidforge.app.ui.components.AppCard
import com.vidforge.app.ui.components.ChipRow
import com.vidforge.app.ui.components.CircleIconButton
import com.vidforge.app.ui.components.GradientButton
import com.vidforge.app.ui.components.GradientIcon
import com.vidforge.app.ui.components.KeyValue
import com.vidforge.app.ui.components.SavingsBadge
import com.vidforge.app.ui.components.SectionLabel
import com.vidforge.app.ui.components.Segmented
import com.vidforge.app.ui.components.SoftButton
import com.vidforge.app.ui.components.bouncyClick
import com.vidforge.app.ui.export.AudioPicker
import com.vidforge.app.ui.export.CodecPicker
import com.vidforge.app.ui.export.DestinationLine
import com.vidforge.app.ui.export.QualityPicker
import com.vidforge.app.ui.export.SaveToPicker
import com.vidforge.app.ui.export.TargetPicker
import com.vidforge.app.ui.theme.Cyan
import com.vidforge.app.ui.theme.LocalExtra
import com.vidforge.app.ui.theme.Violet

private val RESOLUTIONS = listOf(0 to "Original", 2160 to "4K", 1440 to "1440p", 1080 to "1080p", 720 to "720p", 480 to "480p")

/** Everything the batch screen shows, computed by the view model. */
data class BatchUi(
    val items: List<BatchItem>,
    val names: List<String>,
    val destinations: List<Destination>,
    val plans: List<ExportPlan>,
    val adding: Int,
    val settings: ExportSettings,
    val codecs: Set<VideoCodec>,
    val target: SaveTarget,
)

@Composable
fun BatchScreen(
    ui: BatchUi,
    onBack: () -> Unit,
    onAddFiles: () -> Unit,
    onAddFromGallery: () -> Unit,
    onRemove: (Long) -> Unit,
    onClear: () -> Unit,
    onSettings: (ExportSettings) -> Unit,
    onTarget: (SaveTarget) -> Unit,
    onChooseFolder: () -> Unit,
    onStart: () -> Unit,
) {
    val bars = WindowInsets.statusBars.asPaddingValues()
    val empty = ui.items.isEmpty()
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = bars.calculateTopPadding() + 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            item { TopBar(ui.items.size, onBack) }
            if (empty && ui.adding == 0) {
                item { Spacer(Modifier.height(24.dp)); EmptyState(onAddFiles, onAddFromGallery) }
            } else {
                item {
                    Spacer(Modifier.height(18.dp))
                    SectionLabel("Files") {
                        if (ui.items.isNotEmpty()) {
                            Text("Clear", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).bouncyClick(onClick = onClear).padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                    }
                }
                itemsIndexed(ui.items, key = { _, it -> it.id }) { i, item ->
                    FileRow(item, ui.names.getOrNull(i), ui.destinations.getOrNull(i), ui.plans.getOrNull(i)) { onRemove(item.id) }
                    Spacer(Modifier.height(8.dp))
                }
                if (ui.adding > 0) item { AddingRow(ui.adding); Spacer(Modifier.height(8.dp)) }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SoftButton("Add from Files", Modifier.weight(1f), icon = Icons.Rounded.Add, onClick = onAddFiles)
                        SoftButton("Gallery", Modifier.weight(1f), icon = Icons.Rounded.PhotoLibrary, onClick = onAddFromGallery)
                    }
                }
                item { Spacer(Modifier.height(26.dp)); Settings(ui, onSettings) }
                item {
                    Spacer(Modifier.height(24.dp))
                    SaveToPicker(ui.target, onTarget, onChooseFolder)
                }
            }
        }
        if (!empty) BottomBar(ui, onStart)
    }
}

@Composable
private fun TopBar(count: Int, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircleIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Batch compress", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
            Text(
                if (count == 0) "Add several files and shrink them in one go" else if (count == 1) "1 file" else "$count files",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyState(onAddFiles: () -> Unit, onAddFromGallery: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    AppCard(Modifier.fillMaxWidth(), radius = 28.dp, padding = PaddingValues(24.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            GradientIcon(Icons.Rounded.VideoLibrary, size = 64.dp, radius = 20.dp)
            Spacer(Modifier.height(16.dp))
            Text("Compress many files at once", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(
                "Pick as many videos as you like. They're compressed one after another with the same settings, and each keeps its original name.",
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            GradientButton("Add from Files", Modifier.fillMaxWidth(), icon = Icons.Rounded.Add, onClick = onAddFiles)
            Spacer(Modifier.height(10.dp))
            SoftButton("Pick from gallery", Modifier.fillMaxWidth(), icon = Icons.Rounded.PhotoLibrary, onClick = onAddFromGallery)
            Spacer(Modifier.height(14.dp))
            Text(
                "Tip: Files tells VidForge where each video lives, so results can be saved right next to the originals.",
                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun FileRow(item: BatchItem, name: String?, dest: Destination?, plan: ExportPlan?, onRemove: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val x = LocalExtra.current
    val info = item.info
    AppCard(Modifier.fillMaxWidth().animateContentSize(), radius = 18.dp, padding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(width = 72.dp, height = 54.dp).clip(RoundedCornerShape(12.dp)).background(x.subtle),
                contentAlignment = Alignment.Center,
            ) {
                val thumb = item.thumb
                if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(if (info.isAudioOnly) Icons.Rounded.GraphicEq else Icons.Rounded.VideoLibrary, null, tint = cs.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(info.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = buildList {
                    if (info.hasVideo) add("${info.width}×${info.height}")
                    add(formatTime(info.durationMs, false))
                    add(formatBytes(info.sizeBytes))
                }.joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1)
                if (plan != null && plan.estimatedBytes > 0) {
                    Text("≈ ${formatBytes(plan.estimatedBytes)} after", style = MaterialTheme.typography.bodySmall, color = cs.primary, maxLines = 1)
                }
                if (dest != null && name != null) DestinationLine("${dest.label}/$name", dest.note)
            }
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(50)).background(x.subtle).bouncyClick(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, "Remove ${info.name}", tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
        }
    }
}

@Composable
private fun AddingRow(count: Int) {
    AppCard(Modifier.fillMaxWidth(), radius = 18.dp, padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(if (count == 1) "Reading 1 file…" else "Reading $count files…", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Settings(ui: BatchUi, onSettings: (ExportSettings) -> Unit) {
    val s = ui.settings
    Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Column {
            SectionLabel("Output")
            Segmented(listOf("MP4 · Video", "M4A · Audio only"), if (s.format == OutputFormat.M4A) 1 else 0) {
                onSettings(s.copy(format = if (it == 1) OutputFormat.M4A else OutputFormat.MP4))
            }
        }
        if (s.format == OutputFormat.MP4) {
            CodecPicker(s, ui.codecs, onSettings)
            Column {
                SectionLabel("Compression")
                Segmented(listOf("By quality", "Max size per file"), if (s.mode == CompressionMode.QUALITY) 0 else 1) {
                    onSettings(s.copy(mode = if (it == 0) CompressionMode.QUALITY else CompressionMode.TARGET_SIZE))
                }
                Spacer(Modifier.height(14.dp))
                if (s.mode == CompressionMode.QUALITY) QualityPicker(s, onSettings) else TargetPicker(0, s, onSettings, perFile = true)
            }
            Column {
                SectionLabel("Resolution") {
                    Text("never upscales", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                ChipRow(RESOLUTIONS, RESOLUTIONS.firstOrNull { it.first == s.shortSide } ?: RESOLUTIONS[0], { it.second }) {
                    onSettings(s.copy(shortSide = it.first))
                }
            }
        }
        AudioPicker(s, onSettings)
    }
}

@Composable
private fun BottomBar(ui: BatchUi, onStart: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val before = ui.items.sumOf { it.info.sizeBytes }
    val after = ui.plans.sumOf { it.estimatedBytes }
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, cs.background, cs.background), startY = 0f, endY = 60f))
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 14.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(Violet.copy(alpha = 0.14f), Cyan.copy(alpha = 0.08f))))
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KeyValue("${ui.items.size} files", formatBytes(before), Modifier.weight(1f))
                KeyValue("Estimated", "≈ " + formatBytes(after), Modifier.weight(1f))
                if (before > 0 && after > 0) SavingsBadge(savingsPercent(before, after))
            }
        }
        Spacer(Modifier.height(10.dp))
        GradientButton(
            if (ui.items.size == 1) "Compress 1 file" else "Compress ${ui.items.size} files",
            Modifier.fillMaxWidth(), icon = Icons.Rounded.Compress, enabled = ui.adding == 0 && ui.items.isNotEmpty(), onClick = onStart,
        )
    }
}
