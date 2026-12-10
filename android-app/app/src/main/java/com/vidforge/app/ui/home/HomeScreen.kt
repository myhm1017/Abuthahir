package com.vidforge.app.ui.home

import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Gif
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.vidforge.app.QuickAction
import com.vidforge.app.media.LibraryItem
import com.vidforge.app.media.formatBytes
import com.vidforge.app.media.formatTime
import com.vidforge.app.ui.components.AppCard
import com.vidforge.app.ui.components.CircleIconButton
import com.vidforge.app.ui.components.GradientButton
import com.vidforge.app.ui.components.GradientIcon
import com.vidforge.app.ui.components.SectionLabel
import com.vidforge.app.ui.components.TintIcon
import com.vidforge.app.ui.components.bouncyClick
import com.vidforge.app.ui.theme.Amber
import com.vidforge.app.ui.theme.Cyan
import com.vidforge.app.ui.theme.LocalExtra
import com.vidforge.app.ui.theme.Mint
import com.vidforge.app.ui.theme.Rose
import com.vidforge.app.ui.theme.Violet
import java.text.DateFormat
import java.util.Date

data class ToolSpec(val action: QuickAction, val label: String, val icon: ImageVector, val tint: Color)

val QuickTools = listOf(
    ToolSpec(QuickAction.COMPRESS, "Compress", Icons.Rounded.Compress, Violet),
    ToolSpec(QuickAction.CONVERT, "Convert", Icons.Rounded.SwapHoriz, Cyan),
    ToolSpec(QuickAction.TRIM, "Trim", Icons.Rounded.ContentCut, Amber),
    ToolSpec(QuickAction.CROP, "Crop", Icons.Rounded.Crop, Mint),
    ToolSpec(QuickAction.RESIZE, "Resize", Icons.Rounded.AspectRatio, Color(0xFFF472B6)),
    ToolSpec(QuickAction.ROTATE, "Rotate", Icons.Rounded.Rotate90DegreesCw, Color(0xFF60A5FA)),
    ToolSpec(QuickAction.SPEED, "Speed", Icons.Rounded.Speed, Color(0xFFFB923C)),
    ToolSpec(QuickAction.EXTRACT_AUDIO, "Extract audio", Icons.Rounded.GraphicEq, Rose),
    ToolSpec(QuickAction.GIF, "Make GIF", Icons.Rounded.Gif, Color(0xFFA3E635)),
)

@Composable
fun HomeScreen(
    recent: List<LibraryItem>,
    onPickVideo: (QuickAction?) -> Unit,
    onBrowseFiles: () -> Unit,
    onOpen: (LibraryItem) -> Unit,
    onShare: (LibraryItem) -> Unit,
    onDelete: (LibraryItem) -> Unit,
    loadThumb: suspend (Uri) -> Bitmap?,
    onBatch: () -> Unit = {},
) {
    val bars = WindowInsets.systemBars.asPaddingValues()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = bars.calculateTopPadding() + 12.dp, bottom = bars.calculateBottomPadding() + 28.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        item { Header() }
        item { Spacer(Modifier.height(26.dp)); Hero(onPickVideo = { onPickVideo(null) }, onBrowseFiles = onBrowseFiles) }
        item { Spacer(Modifier.height(12.dp)); BatchCard(onBatch) }
        item {
            Spacer(Modifier.height(30.dp))
            SectionLabel("Quick tools")
            ToolGrid { onPickVideo(it) }
        }
        item {
            Spacer(Modifier.height(30.dp))
            SectionLabel("Recent exports") {
                if (recent.isNotEmpty()) Text("${recent.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (recent.isEmpty()) {
            item { EmptyRecent() }
        } else {
            items(recent, key = { it.uri.toString() }) { item ->
                RecentRow(item, loadThumb, onOpen = { onOpen(item) }, onShare = { onShare(item) }, onDelete = { onDelete(item) })
                Spacer(Modifier.height(10.dp))
            }
        }
        item { Spacer(Modifier.height(22.dp)); PrivacyFooter() }
    }
}

@Composable
private fun Header() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        GradientIcon(Icons.Rounded.PlayArrow, size = 38.dp, radius = 12.dp)
        Spacer(Modifier.width(10.dp))
        Text("VidForge", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
        Spacer(Modifier.weight(1f))
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(Mint.copy(alpha = 0.12f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Lock, null, tint = Mint, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(5.dp))
            Text("Offline", style = MaterialTheme.typography.labelMedium, color = Mint)
        }
    }
}

@Composable
private fun Hero(onPickVideo: () -> Unit, onBrowseFiles: () -> Unit) {
    val x = LocalExtra.current
    Column {
        Text(
            buildAnnotatedString {
                append("Make videos\n")
                withStyle(SpanStyle(brush = x.gradient)) { append("lighter & sharper.") }
            },
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Compress, convert, trim and crop, right on your phone.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(x.card)
                .border(1.dp, x.cardBorder, RoundedCornerShape(28.dp))
        ) {
            // soft glow
            Canvas(Modifier.matchParentSize()) {
                drawCircle(Brush.radialGradient(listOf(Violet.copy(alpha = 0.28f), Color.Transparent), center = Offset(size.width * 0.9f, 0f), radius = size.width * 0.7f))
                drawCircle(Brush.radialGradient(listOf(Cyan.copy(alpha = 0.18f), Color.Transparent), center = Offset(0f, size.height), radius = size.width * 0.6f))
            }
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TintIcon(Icons.Rounded.VideoLibrary, Violet, size = 48.dp, radius = 16.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Start with a video", style = MaterialTheme.typography.titleMedium)
                        Text("MP4, MOV, MKV, WebM, 3GP, TS, FLV, AVI and more", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(18.dp))
                GradientButton("Select video", Modifier.fillMaxWidth(), icon = Icons.Rounded.Movie, onClick = onPickVideo)
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(23.dp))
                        .bouncyClick(onClick = onBrowseFiles),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Pick from gallery", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun ToolGrid(onClick: (QuickAction) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        QuickTools.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { t -> ToolTile(t, Modifier.weight(1f)) { onClick(t.action) } }
            }
        }
    }
}

@Composable
private fun ToolTile(t: ToolSpec, modifier: Modifier, onClick: () -> Unit) {
    val x = LocalExtra.current
    Column(
        modifier
            .aspectRatio(1.05f)
            .clip(RoundedCornerShape(22.dp))
            .background(x.card)
            .border(1.dp, x.cardBorder, RoundedCornerShape(22.dp))
            .bouncyClick(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        TintIcon(t.icon, t.tint, size = 40.dp, radius = 13.dp)
        Text(t.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun EmptyRecent() {
    AppCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TintIcon(Icons.Rounded.Movie, MaterialTheme.colorScheme.onSurfaceVariant, size = 42.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text("No exports yet", style = MaterialTheme.typography.titleSmall)
                Text("Finished files are saved to Movies/VidForge.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RecentRow(item: LibraryItem, loadThumb: suspend (Uri) -> Bitmap?, onOpen: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    val x = LocalExtra.current
    val thumb by produceState<Bitmap?>(null, item.uri) { value = loadThumb(item.uri) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(x.card)
            .border(1.dp, x.cardBorder, RoundedCornerShape(20.dp))
            .bouncyClick(onClick = onOpen)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(width = 72.dp, height = 54.dp).clip(RoundedCornerShape(14.dp)).background(x.subtle),
            contentAlignment = Alignment.Center,
        ) {
            val t = thumb
            if (t != null) Image(t.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(
                when {
                    item.mime.startsWith("audio") -> Icons.Rounded.GraphicEq
                    item.mime.startsWith("image") -> Icons.Rounded.Image
                    else -> Icons.Rounded.Movie
                }, null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (item.mime.startsWith("video")) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            val parts = buildList {
                add(formatBytes(item.sizeBytes))
                if (item.durationMs > 0) add(formatTime(item.durationMs, false))
                add(DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(item.dateAdded * 1000)))
            }
            Text(parts.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        CircleIconButton(Icons.Rounded.Share, "Share", size = 38.dp, onClick = onShare)
        Spacer(Modifier.width(6.dp))
        CircleIconButton(Icons.Rounded.DeleteOutline, "Delete", size = 38.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant, onClick = onDelete)
    }
}

@Composable
private fun PrivacyFooter() {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text("100% on-device", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "No internet permission · No tracking · No backups",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
    }
}

@Composable
private fun BatchCard(onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    AppCard(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).bouncyClick(onClick = onClick), padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TintIcon(Icons.Rounded.VideoLibrary, cs.primary)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Batch compress", style = MaterialTheme.typography.titleMedium)
                Text("Shrink many videos at once, saved next to the originals", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = cs.onSurfaceVariant)
        }
    }
}
