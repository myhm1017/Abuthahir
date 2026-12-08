package com.vidforge.app.ui.editor

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.RotateLeft
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.vidforge.app.Tool
import com.vidforge.app.media.AspectPreset
import com.vidforge.app.media.CropHandle
import com.vidforge.app.media.CropMath
import com.vidforge.app.media.CropRect
import com.vidforge.app.media.EditState
import com.vidforge.app.media.MediaInfo
import com.vidforge.app.media.formatBytes
import com.vidforge.app.media.formatTime
import com.vidforge.app.ui.components.ChipRow
import com.vidforge.app.ui.components.CircleIconButton
import com.vidforge.app.ui.components.GradientButton
import com.vidforge.app.ui.components.SoftButton
import com.vidforge.app.ui.components.bouncyClick
import com.vidforge.app.ui.theme.Amber
import com.vidforge.app.ui.theme.Cyan
import com.vidforge.app.ui.theme.LocalExtra
import com.vidforge.app.ui.theme.Violet
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f)

@Composable
fun EditorScreen(
    info: MediaInfo,
    edit: EditState,
    tool: Tool,
    strip: List<ImageBitmap?>,
    player: Player?,
    isPlaying: Boolean,
    position: () -> Long,
    onBack: () -> Unit,
    onExport: () -> Unit,
    onSnapshot: () -> Unit,
    onTool: (Tool) -> Unit,
    onEdit: (EditState) -> Unit,
    onPlayPause: () -> Unit,
    onSeek: (Long, Boolean) -> Unit,
) {
    val tools = if (info.isAudioOnly) listOf(Tool.TRIM, Tool.SPEED, Tool.AUDIO) else Tool.entries.toList()
    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars)
    ) {
        TopBar(info, onBack, onSnapshot, onExport)
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(if (LocalExtra.current.isDark) Color(0xFF050508) else Color(0xFF101118))
        ) {
            if (info.isAudioOnly) AudioArt()
            else VideoPreview(player, info, edit, tool, strip.firstOrNull(), onEdit)
            if (tool == Tool.CROP && !info.isAudioOnly) {
                val w = (info.width * edit.crop.w).roundToInt() / 2 * 2
                val h = (info.height * edit.crop.h).roundToInt() / 2 * 2
                Text(
                    "$w × $h",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x99000000))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        PlaybackRow(info, edit, isPlaying, position, onPlayPause)
        TrimTimeline(info.durationMs, edit, strip, info.isAudioOnly, position, onEdit, onSeek)
        ToolTabs(tools, tool, edit, info.durationMs, onTool)
        Box(Modifier.fillMaxWidth().heightIn(min = 128.dp).padding(horizontal = 16.dp, vertical = 6.dp)) {
            AnimatedContent(
                targetState = tool,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                label = "tool",
            ) { t ->
                when (t) {
                    Tool.TRIM -> TrimPanel(info, edit, position, onEdit)
                    Tool.CROP -> CropPanel(info, edit, onEdit)
                    Tool.ROTATE -> RotatePanel(edit, onEdit)
                    Tool.SPEED -> SpeedPanel(edit, onEdit)
                    Tool.AUDIO -> AudioPanel(info, edit, onEdit)
                }
            }
        }
    }
}

@Composable
private fun TopBar(info: MediaInfo, onBack: () -> Unit, onSnapshot: () -> Unit, onExport: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircleIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", size = 42.dp, onClick = onBack)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(info.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = buildList {
                if (info.hasVideo) add("${info.width}×${info.height}")
                add(formatTime(info.durationMs, false))
                if (info.sizeBytes > 0) add(formatBytes(info.sizeBytes))
            }.joinToString(" · ")
            Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        if (info.hasVideo) {
            CircleIconButton(Icons.Rounded.PhotoCamera, "Save frame", size = 42.dp, onClick = onSnapshot)
            Spacer(Modifier.width(8.dp))
        }
        GradientButton("Export", height = 42.dp, icon = Icons.Rounded.FileUpload, onClick = onExport)
    }
}

/* ------------------------------------------------------------------ preview */

@OptIn(markerClass = [UnstableApi::class])
@Composable
private fun VideoPreview(
    player: Player?,
    info: MediaInfo,
    edit: EditState,
    tool: Tool,
    placeholder: ImageBitmap?,
    onEdit: (EditState) -> Unit,
) {
    val cropping = tool == Tool.CROP
    BoxWithConstraints(Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.Center) {
        val availW = constraints.maxWidth.toFloat()
        val availH = constraints.maxHeight.toFloat()
        val a = info.aspect
        val cw = if (availW / availH > a) availH * a else availW
        val ch = cw / a
        val rotation = if (cropping) 0 else edit.rotation
        // keep turning the same way instead of spinning back (270° → 0°)
        val tracker = remember { IntArray(2) } // [accumulated degrees, last rotation]; not state on purpose
        if (rotation != tracker[1]) {
            tracker[0] += ((rotation - tracker[1]) % 360 + 540) % 360 - 180
            tracker[1] = rotation
        }
        val animRot by animateFloatAsState(tracker[0].toFloat(), spring(Spring.DampingRatioLowBouncy, Spring.StiffnessLow), label = "rot")
        val fit = if (rotation % 180 != 0) min(availW / ch, availH / cw) else 1f
        val animFit by animateFloatAsState(fit, spring(stiffness = Spring.StiffnessLow), label = "fit")
        val fx by animateFloatAsState(if (!cropping && edit.flipH) -1f else 1f, label = "fx")
        val fy by animateFloatAsState(if (!cropping && edit.flipV) -1f else 1f, label = "fy")
        val density = LocalDensity.current
        Box(
            Modifier
                .size(with(density) { cw.toDp() }, with(density) { ch.toDp() })
                .graphicsLayer {
                    rotationZ = animRot
                    scaleX = animFit * fx
                    scaleY = animFit * fy
                }
                .clip(RoundedCornerShape(6.dp))
        ) {
            if (player != null) {
                PlayerSurface(player = player, modifier = Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW)
            } else if (placeholder != null) {
                Image(placeholder, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Violet.copy(alpha = 0.5f), Cyan.copy(alpha = 0.4f)))))
            }
            if (cropping) CropEditor(info, edit, onEdit)
            else if (!edit.crop.isFull) CropShade(edit.crop)
        }
    }
}

@Composable
private fun AudioArt() {
    val x = LocalExtra.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(132.dp).clip(CircleShape).background(x.gradient), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(56.dp))
        }
    }
}

private fun DrawScope.shadeOutside(c: CropRect, alpha: Float) {
    val l = c.x * size.width; val t = c.y * size.height
    val r = (c.x + c.w) * size.width; val b = (c.y + c.h) * size.height
    val shade = Color.Black.copy(alpha = alpha)
    drawRect(shade, Offset.Zero, Size(size.width, t))
    drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
    drawRect(shade, Offset(0f, t), Size(l, b - t))
    drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
}

@Composable
private fun CropShade(c: CropRect) {
    Canvas(Modifier.fillMaxSize()) {
        shadeOutside(c, 0.72f)
        drawRect(Color.White.copy(alpha = 0.6f), Offset(c.x * size.width, c.y * size.height), Size(c.w * size.width, c.h * size.height), style = Stroke(1.dp.toPx()))
    }
}

@Composable
private fun CropEditor(info: MediaInfo, edit: EditState, onEdit: (EditState) -> Unit) {
    val current by rememberUpdatedState(edit)
    val emit by rememberUpdatedState(onEdit)
    val tolPx = with(LocalDensity.current) { 30.dp.toPx() }
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(info.uri) {
                var handle: CropHandle? = null
                var start = CropRect.FULL
                var acc = Offset.Zero
                detectDragGestures(
                    onDragStart = { o ->
                        val c = current.crop
                        handle = CropMath.hit(c, o.x / size.width, o.y / size.height, tolPx / size.width, tolPx / size.height)
                        start = c
                        acc = Offset.Zero
                    },
                    onDragEnd = { handle = null },
                    onDragCancel = { handle = null },
                    onDrag = { change, d ->
                        val h = handle ?: return@detectDragGestures
                        change.consume()
                        acc += d
                        val ratio = current.aspect.ratioFor(info)?.let { CropMath.fracRatio(it, info.width, info.height) }
                        emit(current.copy(crop = CropMath.drag(start, h, acc.x / size.width, acc.y / size.height, ratio)))
                    },
                )
            }
    ) {
        val c = edit.crop
        shadeOutside(c, 0.6f)
        val l = c.x * size.width; val t = c.y * size.height
        val w = c.w * size.width; val h = c.h * size.height
        val thin = 1.dp.toPx()
        val grid = Color.White.copy(alpha = 0.35f)
        for (i in 1..2) {
            drawLine(grid, Offset(l + w * i / 3, t), Offset(l + w * i / 3, t + h), thin)
            drawLine(grid, Offset(l, t + h * i / 3), Offset(l + w, t + h * i / 3), thin)
        }
        drawRect(Color.White, Offset(l, t), Size(w, h), style = Stroke(1.5.dp.toPx()))
        val k = 4.dp.toPx(); val len = min(22.dp.toPx(), min(w, h) / 3)
        val corners = listOf(Offset(l, t) to Offset(1f, 1f), Offset(l + w, t) to Offset(-1f, 1f), Offset(l, t + h) to Offset(1f, -1f), Offset(l + w, t + h) to Offset(-1f, -1f))
        for ((p, dir) in corners) {
            drawLine(Color.White, p, Offset(p.x + dir.x * len, p.y), k, StrokeCap.Round)
            drawLine(Color.White, p, Offset(p.x, p.y + dir.y * len), k, StrokeCap.Round)
        }
        val mid = 14.dp.toPx()
        drawLine(Color.White, Offset(l + w / 2 - mid, t), Offset(l + w / 2 + mid, t), k, StrokeCap.Round)
        drawLine(Color.White, Offset(l + w / 2 - mid, t + h), Offset(l + w / 2 + mid, t + h), k, StrokeCap.Round)
        drawLine(Color.White, Offset(l, t + h / 2 - mid), Offset(l, t + h / 2 + mid), k, StrokeCap.Round)
        drawLine(Color.White, Offset(l + w, t + h / 2 - mid), Offset(l + w, t + h / 2 + mid), k, StrokeCap.Round)
    }
}

/* ------------------------------------------------------------------ playback + timeline */

@Composable
private fun PlaybackRow(info: MediaInfo, edit: EditState, isPlaying: Boolean, position: () -> Long, onPlayPause: () -> Unit) {
    val x = LocalExtra.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleIconButton(
            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            if (isPlaying) "Pause" else "Play",
            size = 46.dp, brush = x.gradient, tint = Color.White, onClick = onPlayPause,
        )
        Spacer(Modifier.width(12.dp))
        TimeText(position, info.durationMs)
        Spacer(Modifier.weight(1f))
        val trimmed = edit.isTrimmed(info.durationMs)
        Text(
            (if (trimmed) "Selected " else "Length ") + formatTime(edit.outputDurationMs),
            style = MaterialTheme.typography.labelMedium,
            color = if (trimmed) Amber else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Isolated so only this text recomposes while the playhead moves. */
@Composable
private fun TimeText(position: () -> Long, durationMs: Long) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(formatTime(position()), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        Text(" / ${formatTime(durationMs)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TrimTimeline(
    durationMs: Long,
    edit: EditState,
    strip: List<ImageBitmap?>,
    audioOnly: Boolean,
    position: () -> Long,
    onEdit: (EditState) -> Unit,
    onSeek: (Long, Boolean) -> Unit,
) {
    val current by rememberUpdatedState(edit)
    val emit by rememberUpdatedState(onEdit)
    val seek by rememberUpdatedState(onSeek)
    val handleColor = LocalExtra.current.handle
    val trackBg = LocalExtra.current.subtle
    val density = LocalDensity.current
    val pad = with(density) { 16.dp.toPx() }
    val grab = with(density) { 26.dp.toPx() }
    val dur = max(1L, durationMs)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(62.dp)
            .padding(horizontal = 4.dp)
            .pointerInput(durationMs) {
                detectTapGestures { o ->
                    val w = size.width - pad * 2
                    seek(((o.x - pad) / w).coerceIn(0f, 1f).times(dur).toLong(), true)
                }
            }
            .pointerInput(durationMs) {
                var mode = 0 // 0 scrub, 1 start, 2 end
                var lastT = 0L
                detectDragGestures(
                    onDragStart = { o ->
                        val w = size.width - pad * 2
                        val xs = pad + w * current.startMs / dur
                        val xe = pad + w * current.endMs / dur
                        mode = when {
                            abs(o.x - xs) < grab && abs(o.x - xs) <= abs(o.x - xe) -> 1
                            abs(o.x - xe) < grab -> 2
                            else -> 0
                        }
                    },
                    onDragEnd = {
                        val e = current
                        seek(when (mode) { 1 -> e.startMs; 2 -> e.endMs; else -> lastT }, true)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val w = size.width - pad * 2
                        val t = ((change.position.x - pad) / w).coerceIn(0f, 1f).times(dur).toLong()
                        lastT = t
                        val e = current
                        when (mode) {
                            1 -> { val s = min(t, e.endMs - 200); emit(e.copy(startMs = s)); seek(s, false) }
                            2 -> { val en = max(t, e.startMs + 200); emit(e.copy(endMs = en)); seek(en, false) }
                            else -> seek(t, false)
                        }
                    },
                )
            }
    ) {
        val w = size.width - pad * 2
        val h = size.height
        val trackTop = 6.dp.toPx(); val trackH = h - trackTop * 2
        val r = CornerRadius(12.dp.toPx())
        val track = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(pad, trackTop, pad + w, trackTop + trackH, r)) }
        clipPath(track) {
            drawRect(trackBg, Offset(pad, trackTop), Size(w, trackH))
            if (strip.isNotEmpty()) {
                val slot = w / strip.size
                strip.forEachIndexed { i, img ->
                    if (img != null) {
                        val srcAspect = img.width.toFloat() / img.height
                        val dstAspect = slot / trackH
                        val (sw, sh) = if (srcAspect > dstAspect) (img.height * dstAspect).toInt() to img.height else img.width to (img.width / dstAspect).toInt()
                        drawImage(
                            img,
                            srcOffset = IntOffset((img.width - sw) / 2, (img.height - sh) / 2),
                            srcSize = IntSize(max(1, sw), max(1, sh)),
                            dstOffset = IntOffset((pad + slot * i).roundToInt(), trackTop.roundToInt()),
                            dstSize = IntSize(slot.roundToInt() + 1, trackH.roundToInt()),
                        )
                    }
                }
            } else {
                // waveform-style placeholder
                val bars = (w / 6.dp.toPx()).toInt()
                val c = if (audioOnly) Violet.copy(alpha = 0.55f) else Color.Gray.copy(alpha = 0.25f)
                for (i in 0 until bars) {
                    val amp = 0.25f + 0.65f * abs(kotlin.math.sin(i * 0.55f) * kotlin.math.cos(i * 0.21f))
                    val bh = trackH * amp
                    val bx = pad + i * 6.dp.toPx() + 1.dp.toPx()
                    drawRoundRect(c, Offset(bx, trackTop + (trackH - bh) / 2), Size(3.dp.toPx(), bh), CornerRadius(2.dp.toPx()))
                }
            }
            val xs = pad + w * edit.startMs / dur
            val xe = pad + w * edit.endMs / dur
            val dim = Color.Black.copy(alpha = 0.62f)
            drawRect(dim, Offset(pad, trackTop), Size(xs - pad, trackH))
            drawRect(dim, Offset(xe, trackTop), Size(pad + w - xe, trackH))
        }
        val xs = pad + w * edit.startMs / dur
        val xe = pad + w * edit.endMs / dur
        val stroke = 3.dp.toPx()
        drawRoundRect(handleColor, Offset(xs, trackTop - stroke / 2), Size(xe - xs, trackH + stroke), CornerRadius(4.dp.toPx()), style = Stroke(stroke))
        val hw = 14.dp.toPx()
        for ((hx, left) in listOf(xs - hw to true, xe to false)) {
            drawRoundRect(handleColor, Offset(hx, trackTop - stroke / 2), Size(hw, trackH + stroke), CornerRadius(if (left) 10.dp.toPx() else 10.dp.toPx()))
            drawLine(Color.Black.copy(alpha = 0.45f), Offset(hx + hw / 2, h / 2 - 8.dp.toPx()), Offset(hx + hw / 2, h / 2 + 8.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
        }
        // playhead (reads position in the draw phase only -> no recomposition)
        val px = pad + w * (position().coerceIn(0, dur).toFloat() / dur)
        drawLine(Color.White, Offset(px, 0f), Offset(px, h), 2.5.dp.toPx(), StrokeCap.Round)
        drawCircle(Color.White, 4.dp.toPx(), Offset(px, 2.dp.toPx()))
    }
}

/* ------------------------------------------------------------------ tools */

private data class TabSpec(val tool: Tool, val label: String, val icon: ImageVector)

@Composable
private fun ToolTabs(tools: List<Tool>, selected: Tool, edit: EditState, durationMs: Long, onTool: (Tool) -> Unit) {
    val specs = mapOf(
        Tool.TRIM to TabSpec(Tool.TRIM, "Trim", Icons.Rounded.ContentCut),
        Tool.CROP to TabSpec(Tool.CROP, "Crop", Icons.Rounded.Crop),
        Tool.ROTATE to TabSpec(Tool.ROTATE, "Rotate", Icons.Rounded.Rotate90DegreesCw),
        Tool.SPEED to TabSpec(Tool.SPEED, "Speed", Icons.Rounded.Speed),
        Tool.AUDIO to TabSpec(Tool.AUDIO, "Audio", Icons.AutoMirrored.Rounded.VolumeUp),
    )
    val active = mapOf(
        Tool.TRIM to edit.isTrimmed(durationMs),
        Tool.CROP to !edit.crop.isFull,
        Tool.ROTATE to (edit.rotation != 0 || edit.flipH || edit.flipV),
        Tool.SPEED to (edit.speed != 1f),
        Tool.AUDIO to edit.hasAudioEdits,
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        tools.forEach { t ->
            val s = specs.getValue(t)
            val on = t == selected
            val cs = MaterialTheme.colorScheme
            val bg by animateColorAsState(if (on) cs.primary.copy(alpha = 0.15f) else Color.Transparent, label = "tab")
            val fg by animateColorAsState(if (on) cs.primary else cs.onSurfaceVariant, label = "tabfg")
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(bg)
                    .bouncyClick { onTool(t) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box {
                    Icon(s.icon, s.label, tint = fg, modifier = Modifier.size(22.dp))
                    if (active[t] == true) {
                        Box(Modifier.align(Alignment.TopEnd).padding(start = 18.dp).size(7.dp).clip(CircleShape).background(Amber))
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(s.label, style = MaterialTheme.typography.labelMedium, color = fg)
            }
        }
    }
}

@Composable
private fun TrimPanel(info: MediaInfo, edit: EditState, position: () -> Long, onEdit: (EditState) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TimeCard("Start", edit.startMs, Modifier.weight(1f),
                onMinus = { onEdit(edit.copy(startMs = max(0, edit.startMs - 100))) },
                onPlus = { onEdit(edit.copy(startMs = min(edit.endMs - 200, edit.startMs + 100))) },
                onPlayhead = { onEdit(edit.copy(startMs = min(position(), edit.endMs - 200))) })
            TimeCard("End", edit.endMs, Modifier.weight(1f),
                onMinus = { onEdit(edit.copy(endMs = max(edit.startMs + 200, edit.endMs - 100))) },
                onPlus = { onEdit(edit.copy(endMs = min(info.durationMs, edit.endMs + 100))) },
                onPlayhead = { onEdit(edit.copy(endMs = max(position(), edit.startMs + 200))) })
        }
        if (edit.isTrimmed(info.durationMs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Drag the yellow handles or use the playhead", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text("Reset", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).bouncyClick { onEdit(edit.copy(startMs = 0, endMs = info.durationMs)) }.padding(8.dp))
            }
        } else {
            Text("Drag the yellow handles on the timeline to cut the start or end", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TimeCard(label: String, ms: Long, modifier: Modifier, onMinus: () -> Unit, onPlus: () -> Unit, onPlayhead: () -> Unit) {
    val x = LocalExtra.current
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(x.subtle).padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(formatTime(ms), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            CircleIconButton(Icons.Rounded.Remove, "−0.1s", size = 34.dp, onClick = onMinus)
            CircleIconButton(Icons.Rounded.VerticalAlignBottom, "Set to playhead", size = 34.dp, tint = MaterialTheme.colorScheme.primary, onClick = onPlayhead)
            CircleIconButton(Icons.Rounded.Add, "+0.1s", size = 34.dp, onClick = onPlus)
        }
    }
}

@Composable
private fun CropPanel(info: MediaInfo, edit: EditState, onEdit: (EditState) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ChipRow(AspectPreset.entries.toList(), edit.aspect, { it.label }) { a ->
            val r = a.ratioFor(info)
            onEdit(edit.copy(aspect = a, crop = if (r != null) CropRect.centered(r, info.width, info.height) else edit.crop))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (edit.crop.isFull) "Drag the corners on the video to crop" else "Drag inside the box to move it",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
            )
            SoftButton("Reset", icon = Icons.Rounded.RestartAlt, enabled = !edit.crop.isFull || edit.aspect != AspectPreset.FREE) {
                onEdit(edit.copy(crop = CropRect.FULL, aspect = AspectPreset.FREE))
            }
        }
    }
}

@Composable
private fun RotatePanel(edit: EditState, onEdit: (EditState) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftButton("Left", Modifier.weight(1f), icon = Icons.Rounded.RotateLeft) { onEdit(edit.copy(rotation = (edit.rotation + 270) % 360)) }
            SoftButton("Right", Modifier.weight(1f), icon = Icons.Rounded.RotateRight) { onEdit(edit.copy(rotation = (edit.rotation + 90) % 360)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftButton("Mirror", Modifier.weight(1f), icon = Icons.Rounded.SwapHoriz, selected = edit.flipH) { onEdit(edit.copy(flipH = !edit.flipH)) }
            SoftButton("Flip", Modifier.weight(1f), icon = Icons.Rounded.SwapVert, selected = edit.flipV) { onEdit(edit.copy(flipV = !edit.flipV)) }
        }
        Text(
            if (edit.rotation == 0 && !edit.flipH && !edit.flipV) "Rotate or mirror the whole video" else "Rotation ${edit.rotation}°",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SpeedPanel(edit: EditState, onEdit: (EditState) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ChipRow(SPEEDS, edit.speed, { s -> (if (s % 1f == 0f) s.toInt().toString() else s.toString()) + "×" }) { onEdit(edit.copy(speed = it)) }
        Text(
            when {
                edit.speed < 1f -> "Slow motion · output ${formatTime(edit.outputDurationMs)}"
                edit.speed > 1f -> "Fast forward · output ${formatTime(edit.outputDurationMs)}"
                else -> "Normal speed. Audio pitch stays natural when changed."
            },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AudioPanel(info: MediaInfo, edit: EditState, onEdit: (EditState) -> Unit) {
    val cs = MaterialTheme.colorScheme
    if (!info.hasAudio) {
        Text("This video has no audio track.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Volume", style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(72.dp))
            Slider(
                value = edit.volume,
                onValueChange = { onEdit(edit.copy(volume = (it * 20).roundToInt() / 20f)) },
                valueRange = 0f..2f,
                enabled = !edit.removeAudio,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = cs.primary, inactiveTrackColor = cs.surfaceVariant),
                modifier = Modifier.weight(1f),
            )
            Text("${(edit.volume * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(52.dp).padding(start = 8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Remove audio", style = MaterialTheme.typography.titleSmall)
                Text("Export a silent video", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            Switch(
                checked = edit.removeAudio,
                onCheckedChange = { onEdit(edit.copy(removeAudio = it)) },
                enabled = info.hasVideo,
                colors = SwitchDefaults.colors(checkedTrackColor = cs.primary, checkedThumbColor = Color.White),
            )
        }
    }
}
