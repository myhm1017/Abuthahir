package com.vidforge.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.vidforge.app.media.AspectPreset
import com.vidforge.app.media.CropRect
import com.vidforge.app.media.EditState
import com.vidforge.app.media.ExportSettings
import com.vidforge.app.media.ExportState
import com.vidforge.app.media.LibraryItem
import com.vidforge.app.media.MediaInfo
import com.vidforge.app.media.Planner
import com.vidforge.app.media.VideoCodec
import com.vidforge.app.media.Destination
import com.vidforge.app.media.ExportSettings as Settings
import com.vidforge.app.media.FileResult
import com.vidforge.app.media.OutputFormat
import com.vidforge.app.media.SaveTarget
import com.vidforge.app.ui.batch.BatchScreen
import com.vidforge.app.ui.batch.BatchUi
import com.vidforge.app.ui.editor.EditorScreen
import com.vidforge.app.ui.export.ExportOverlay
import com.vidforge.app.ui.export.ExportSheetContent
import com.vidforge.app.ui.home.HomeScreen
import com.vidforge.app.ui.theme.VidForgeTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h880dp-xhdpi")
class ScreenshotTest {
    private val out = "build/screenshots"

    private val info = MediaInfo(
        uri = "content://demo/1", name = "Beach_trip_4K.mp4", sizeBytes = 248_000_000, durationMs = 83_000,
        width = 1920, height = 1080, rotation = 0, fps = 30f, bitrate = 23_900_000, hasVideo = true, hasAudio = true,
        videoMime = "video/avc", audioMime = "audio/mp4a-latm",
    )

    /** Colourful stand-in for decoded video frames. */
    private fun frame(i: Int, w: Int = 320, h: Int = 180): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val hues = listOf(0xFF0EA5E9.toInt(), 0xFF22D3EE.toInt(), 0xFFF59E0B.toInt(), 0xFFFB7185.toInt(), 0xFF7C5CFF.toInt())
        val p = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h.toFloat(), hues[i % hues.size], 0xFF0B1020.toInt(), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        val sun = Paint().apply { color = 0xFFFFE08A.toInt(); isAntiAlias = true }
        c.drawCircle(w * (0.25f + 0.05f * i), h * 0.35f, h * 0.13f, sun)
        val sea = Paint().apply { color = 0xCC0B3B5C.toInt() }
        c.drawRect(0f, h * 0.62f, w.toFloat(), h.toFloat(), sea)
        val sand = Paint().apply { color = 0xFFE8C792.toInt() }
        c.drawRect(0f, h * 0.84f, w.toFloat(), h.toFloat(), sand)
        return b
    }

    private val strip by lazy { List(10) { frame(it).asImageBitmap() } }

    private fun shot(name: String, dark: Boolean = true, content: @Composable () -> Unit) =
        captureRoboImage("$out/$name.png") {
            VidForgeTheme(dark = dark) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
            }
        }

    private val recent = listOf(
        LibraryItem(Uri.parse("content://m/1"), "Beach_trip_4K_vf101532.mp4", 31_400_000, 1_765_000_000, 83_000, "video/mp4"),
        LibraryItem(Uri.parse("content://m/2"), "Concert_vf094410.m4a", 4_100_000, 1_764_900_000, 241_000, "audio/mp4"),
        LibraryItem(Uri.parse("content://m/3"), "Skate_loop_vf081203.gif", 2_600_000, 1_764_800_000, 0, "image/gif"),
    )

    @Composable
    private fun Home() = HomeScreen(recent, {}, {}, {}, {}, {}, loadThumb = { u -> if (u.toString().endsWith("1")) frame(2, 240, 180) else null })

    @Test fun home_dark() = shot("1_home_dark") { Home() }

    @Test @Config(qualifiers = "w400dp-h1300dp-xhdpi")
    fun home_light() = shot("2_home_light", dark = false) { Home() }

    @Composable
    private fun Editor(edit: EditState, tool: Tool) = EditorScreen(
        info, edit, tool, strip, player = null, isPlaying = false, position = { 21_500 },
        onBack = {}, onExport = {}, onSnapshot = {}, onTool = {}, onEdit = {}, onPlayPause = {}, onSeek = { _, _ -> },
    )

    @Test fun editor_trim() = shot("3_editor_trim") { Editor(EditState(startMs = 12_000, endMs = 58_000), Tool.TRIM) }

    @Test fun editor_crop() = shot("4_editor_crop") {
        Editor(EditState(endMs = 83_000, aspect = AspectPreset.R1_1, crop = CropRect.centered(1f, 1920, 1080)), Tool.CROP)
    }

    @Test fun editor_rotate() = shot("5_editor_rotate", dark = false) {
        Editor(EditState(endMs = 83_000, rotation = 90), Tool.ROTATE)
    }

    @Test @Config(qualifiers = "w400dp-h1900dp-xhdpi")
    fun export_sheet() = shot("6_export_sheet") {
        val edit = EditState(startMs = 12_000, endMs = 58_000)
        val s = ExportSettings(shortSide = 1080)
        Box(Modifier.padding(top = 24.dp).clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(MaterialTheme.colorScheme.surface).padding(top = 22.dp)) {
            ExportSheetContent(
                info, edit, s, Planner.plan(info, edit, s), setOf(VideoCodec.HEVC, VideoCodec.H264, VideoCodec.AV1), {}, {},
                saveTarget = SaveTarget.Original,
                destination = Destination("DCIM/Camera", "media:x", besideOriginal = true),
                plannedName = "Beach_trip_4K (1).mp4",
            )
        }
    }

    @Test fun exporting() = shot("7_exporting") {
        ExportOverlay(ExportState.Running("Beach_trip_4K (1).mp4", 0.63f, 41, "File 2 of 3", 1, 3), {}, { _, _ -> }, { _, _ -> }, {}, {})
    }

    @Test fun done() = shot("8_done") {
        ExportOverlay(
            ExportState.Done(Uri.parse("content://m/1"), "Beach_trip_4K (1).mp4", "video/mp4", 248_000_000, 31_400_000, 64_000, 1920, 1080, 46_000, "DCIM/Camera"),
            {}, { _, _ -> }, { _, _ -> }, {}, {},
        )
    }

    private fun clip(n: Int, name: String, folder: String?, mb: Long, w: Int, h: Int, secs: Long) = info.copy(
        uri = "content://demo/$n", name = name, sizeBytes = mb * 1_048_576, width = w, height = h, durationMs = secs * 1000,
        bitrate = (mb * 8_388_608 / secs).toInt(), folder = folder,
    )

    private val batchItems by lazy {
        listOf(
            BatchItem(1, clip(1, "VID_20261208_101532.mp4", "DCIM/Camera", 412, 3840, 2160, 95), frame(0).asImageBitmap()),
            BatchItem(2, clip(2, "VID_20261208_101532.mp4", "DCIM/Camera", 96, 1920, 1080, 40), frame(1).asImageBitmap()),
            BatchItem(3, clip(3, "Screen_Recording.mp4", "Movies/Screen recordings", 180, 1080, 2340, 120), frame(3).asImageBitmap()),
            BatchItem(4, clip(4, "WhatsApp Video 2026-12-01.mp4", null, 24, 848, 480, 61), frame(4).asImageBitmap()),
        )
    }

    @Test @Config(qualifiers = "w400dp-h2300dp-xhdpi")
    fun batch() = shot("10_batch") {
        val s = Settings(format = OutputFormat.MP4, codec = VideoCodec.HEVC)
        val dests = batchItems.map {
            if (it.info.folder == null) Destination("Movies/VidForge", "app", note = "Android didn't say which folder this video is in (the gallery picker never does). To save next to the original, open it with Select video or Add from Files, or choose a folder.")
            else Destination(it.info.folder!!, "m:" + it.info.folder, besideOriginal = true)
        }
        BatchScreen(
            BatchUi(
                items = batchItems,
                names = listOf("VID_20261208_101532 (1).mp4", "VID_20261208_101532 (2).mp4", "Screen_Recording (1).mp4", "WhatsApp Video 2026-12-01.mp4"),
                destinations = dests,
                plans = batchItems.map { Planner.plan(it.info, EditState(0, it.info.durationMs), s) },
                adding = 0, settings = s, codecs = setOf(VideoCodec.HEVC, VideoCodec.H264), target = SaveTarget.Original,
            ),
            {}, {}, {}, {}, {}, {}, {}, {}, {},
        )
    }

    @Test fun batch_empty() = shot("11_batch_empty", dark = false) {
        BatchScreen(BatchUi(emptyList(), emptyList(), emptyList(), emptyList(), 0, Settings(), setOf(VideoCodec.HEVC), SaveTarget.Original),
            {}, {}, {}, {}, {}, {}, {}, {}, {})
    }

    @Test @Config(qualifiers = "w400dp-h1100dp-xhdpi")
    fun batch_done() = shot("12_batch_done") {
        ExportOverlay(
            ExportState.BatchDone(
                listOf(
                    FileResult("VID_20261208_101532.mp4", "VID_20261208_101532 (1).mp4", "DCIM/Camera", Uri.parse("content://m/1"), "video/mp4", 432_000_000, 61_000_000),
                    FileResult("VID_20261208_101532.mp4", "VID_20261208_101532 (2).mp4", "DCIM/Camera", Uri.parse("content://m/2"), "video/mp4", 100_000_000, 17_500_000),
                    FileResult("Screen_Recording.mp4", "Screen_Recording (1).mp4", "Movies/Screen recordings", Uri.parse("content://m/3"), "video/mp4", 188_000_000, 22_000_000),
                    FileResult("WhatsApp Video 2026-12-01.mp4", "WhatsApp Video 2026-12-01.mp4", "Movies/VidForge", Uri.parse("content://m/4"), "video/mp4", 25_000_000, 9_100_000,
                        note = "Android didn't say which folder this video is in, so it went here."),
                    FileResult("broken.avi", null, null, null, "video/mp4", 3_000_000, 0, error = "This phone can't decode this video's format."),
                ),
                elapsedMs = 412_000,
            ),
            {}, { _, _ -> }, { _, _ -> }, {}, {},
        )
    }
}
