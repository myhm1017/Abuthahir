package com.vidforge.app.media

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Everything we know about the picked file. Width/height are in display orientation. */
data class MediaInfo(
    val uri: String,
    val name: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotation: Int,
    val fps: Float,
    val bitrate: Int,
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    val videoMime: String?,
    val audioMime: String?,
    /** Folder of the original relative to its storage volume, e.g. "DCIM/Camera", when Android tells us. */
    val folder: String? = null,
    /** MediaStore volume of the original ("external_primary" or an SD card id), when known. */
    val volume: String? = null,
) {
    val isAudioOnly get() = !hasVideo
    val aspect get() = if (height > 0) width.toFloat() / height else 16f / 9f
}

/** Crop rectangle as fractions (0..1) of the displayed frame, origin top-left. */
data class CropRect(val x: Float, val y: Float, val w: Float, val h: Float) {
    val isFull get() = x <= 0.001f && y <= 0.001f && w >= 0.999f && h >= 0.999f

    fun clamped(): CropRect {
        val nw = w.coerceIn(0.05f, 1f)
        val nh = h.coerceIn(0.05f, 1f)
        return CropRect(x.coerceIn(0f, 1f - nw), y.coerceIn(0f, 1f - nh), nw, nh)
    }

    /** Media3 `Crop` uses normalized device coordinates: x,y in -1..1 with y pointing up. */
    fun toNdc(): FloatArray {
        val left = x * 2f - 1f
        val right = (x + w) * 2f - 1f
        val top = 1f - y * 2f
        val bottom = 1f - (y + h) * 2f
        return floatArrayOf(left, right, bottom, top)
    }

    companion object {
        val FULL = CropRect(0f, 0f, 1f, 1f)

        /** Largest centered rect with the given pixel aspect ratio inside a W x H frame. */
        fun centered(aspect: Float, frameW: Int, frameH: Int): CropRect {
            var w = 1f
            var h = (frameW / aspect) / frameH
            if (h > 1f) {
                h = 1f
                w = (frameH * aspect) / frameW
            }
            return CropRect((1f - w) / 2f, (1f - h) / 2f, w, h)
        }
    }
}

enum class AspectPreset(val label: String, val ratio: Float?) {
    FREE("Free", null), ORIGINAL("Original", null), R16_9("16:9", 16f / 9f), R9_16("9:16", 9f / 16f),
    R1_1("1:1", 1f), R4_3("4:3", 4f / 3f), R4_5("4:5", 4f / 5f), R21_9("21:9", 21f / 9f);

    fun ratioFor(info: MediaInfo): Float? = when (this) {
        FREE -> null
        ORIGINAL -> info.aspect
        else -> ratio
    }
}

data class EditState(
    val startMs: Long = 0,
    val endMs: Long = 0,
    val crop: CropRect = CropRect.FULL,
    val aspect: AspectPreset = AspectPreset.FREE,
    val rotation: Int = 0,          // clockwise: 0, 90, 180, 270
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val speed: Float = 1f,
    val volume: Float = 1f,
    val removeAudio: Boolean = false,
) {
    val durationMs get() = max(0, endMs - startMs)
    val outputDurationMs get() = (durationMs / speed).toLong()

    fun isTrimmed(totalMs: Long) = startMs > 50 || (totalMs > 0 && endMs < totalMs - 50)
    val hasVisualEdits get() = !crop.isFull || rotation != 0 || flipH || flipV
    val hasTimeEdits get() = speed != 1f
    val hasAudioEdits get() = volume != 1f || removeAudio
}

enum class OutputFormat(val label: String, val ext: String, val mime: String, val desc: String) {
    MP4("MP4", "mp4", "video/mp4", "Video"),
    M4A("M4A", "m4a", "audio/mp4", "Audio only"),
    GIF("GIF", "gif", "image/gif", "Animation"),
}

enum class VideoCodec(val label: String, val mime: String, val note: String, val efficiency: Float) {
    HEVC("H.265 · HEVC", "video/hevc", "Small files, plays almost everywhere", 0.62f),
    H264("H.264 · AVC", "video/avc", "Maximum compatibility", 1.0f),
    AV1("AV1", "video/av01", "Smallest files (newer phones)", 0.50f),
}

enum class Quality(val label: String, val desc: String, val bpp: Float, val sourceCap: Float) {
    LOSSLESS("Visually lossless", "Indistinguishable from the original", 0.15f, 0.92f),
    HIGH("High", "Great for big screens & archiving", 0.105f, 0.75f),
    BALANCED("Balanced", "Best size / quality trade-off", 0.075f, 0.6f),
    SMALL("Small", "Perfect for phones & sharing", 0.052f, 0.45f),
    TINY("Tiny", "Maximum savings", 0.034f, 0.3f),
}

enum class CompressionMode { QUALITY, TARGET_SIZE }

data class ExportSettings(
    val format: OutputFormat = OutputFormat.MP4,
    val codec: VideoCodec = VideoCodec.HEVC,
    val mode: CompressionMode = CompressionMode.QUALITY,
    val quality: Quality = Quality.BALANCED,
    val targetMb: Float = 25f,
    val shortSide: Int = 0,          // 0 = original
    val fps: Int = 0,                // 0 = original
    val audioKbps: Int = 128,
    val keepOriginalQuality: Boolean = false, // lossless fast trim (no re-encode)
    val gifWidth: Int = 480,
    val gifFps: Int = 12,
)

data class ExportPlan(
    val width: Int,
    val height: Int,
    val needsScale: Boolean,
    val fps: Float,
    val videoBitrate: Int,
    val audioBitrate: Int,
    val durationMs: Long,
    val estimatedBytes: Long,
)

object Planner {
    private const val REF_PIXELS = 1920f * 1080f
    const val MIN_VIDEO_BPS = 150_000

    private fun even(v: Int) = max(2, v / 2 * 2)

    /** Output frame size after crop, rotation and resize. */
    fun outputSize(info: MediaInfo, edit: EditState, shortSide: Int): Triple<Int, Int, Boolean> {
        val c = edit.crop
        var w = even((info.width * c.w).roundToInt())
        var h = even((info.height * c.h).roundToInt())
        if (edit.rotation % 180 != 0) { val t = w; w = h; h = t }
        val short = min(w, h)
        if (shortSide in 1 until short) {
            val scale = shortSide.toFloat() / short
            w = even((w * scale).roundToInt())
            h = even((h * scale).roundToInt())
            return Triple(w, h, true)
        }
        return Triple(w, h, false)
    }

    fun audioBitrate(info: MediaInfo, edit: EditState, s: ExportSettings): Int =
        if (!info.hasAudio || edit.removeAudio) 0 else s.audioKbps * 1000

    fun qualityBitrate(w: Int, h: Int, fps: Float, codec: VideoCodec, q: Quality, sourceVideoBps: Int, sourcePixels: Int): Int {
        val pixels = (w * h).toFloat()
        // Larger frames need fewer bits per pixel for the same perceived quality.
        val sizeFactor = (REF_PIXELS / pixels).pow(0.15f)
        val f = fps.coerceIn(10f, 60f)
        var bps = pixels * f * q.bpp * codec.efficiency * sizeFactor
        if (sourceVideoBps > 0 && sourcePixels > 0) {
            // Never exceed a fraction of what the source spends on the same pixels, so we always save space.
            val scaledSource = sourceVideoBps * (pixels / sourcePixels).coerceAtMost(1f)
            bps = min(bps, scaledSource * q.sourceCap)
        }
        return max(MIN_VIDEO_BPS, bps.roundToInt())
    }

    fun targetBitrate(targetBytes: Long, durationMs: Long, audioBps: Int): Int {
        val secs = max(0.5f, durationMs / 1000f)
        val total = targetBytes * 8f / secs
        return max(MIN_VIDEO_BPS / 2, ((total - audioBps) * 0.94f).roundToInt())
    }

    fun plan(info: MediaInfo, edit: EditState, s: ExportSettings): ExportPlan {
        val dur = edit.outputDurationMs
        val audioBps = audioBitrate(info, edit, s)
        if (s.format == OutputFormat.M4A || info.isAudioOnly) {
            val bytes = (audioBps.toLong() * dur / 8000L * 1.02).toLong()
            return ExportPlan(0, 0, false, 0f, 0, audioBps, dur, bytes)
        }
        if (s.format == OutputFormat.GIF) {
            val c = edit.crop
            var w = info.width * c.w; var hh = info.height * c.h
            if (edit.rotation % 180 != 0) { val t = w; w = hh; hh = t }
            val gw = min(s.gifWidth.toFloat(), w)
            val gh = hh * gw / w
            // rough: ~0.35 bytes per pixel per frame after LZW for typical footage
            val frames = dur / 1000f * s.gifFps
            val bytes = (gw * gh * frames * 0.35f).toLong()
            return ExportPlan(even(gw.roundToInt()), even(gh.roundToInt()), true, s.gifFps.toFloat(), 0, 0, dur, bytes)
        }
        val (w, h, scaled) = outputSize(info, edit, s.shortSide)
        val srcFps = if (info.fps > 1f) info.fps else 30f
        val fps = if (s.fps in 1 until srcFps.roundToInt()) s.fps.toFloat() else srcFps
        if (s.keepOriginalQuality) {
            val srcBytesPerMs = if (info.durationMs > 0) info.sizeBytes.toDouble() / info.durationMs else 0.0
            return ExportPlan(info.width, info.height, false, srcFps, info.bitrate, 0, edit.durationMs,
                (srcBytesPerMs * edit.durationMs).toLong())
        }
        val srcAudio = if (info.hasAudio) 128_000 else 0
        val srcVideo = if (info.bitrate > 0) max(0, info.bitrate - srcAudio) else 0
        val vbps = when (s.mode) {
            CompressionMode.QUALITY -> qualityBitrate(w, h, fps, s.codec, s.quality, srcVideo, info.width * info.height)
            CompressionMode.TARGET_SIZE -> targetBitrate((s.targetMb * 1024 * 1024).toLong(), dur, audioBps)
        }
        val bytes = ((vbps.toLong() + audioBps) * dur / 8000L * 1.02).toLong()
        return ExportPlan(w, h, scaled, fps, vbps, audioBps, dur, bytes)
    }
}

fun formatBytes(b: Long): String {
    if (b < 1024) return "$b B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var v = b / 1024.0
    var i = 0
    while (v >= 1024 && i < units.size - 1) { v /= 1024; i++ }
    return if (v >= 100 || i == 0) "${v.roundToInt()} ${units[i]}" else String.format(java.util.Locale.US, "%.1f %s", v, units[i])
}

fun formatTime(ms: Long, withFraction: Boolean = true): String {
    val total = max(0, ms)
    val h = total / 3_600_000
    val m = (total / 60_000) % 60
    val s = (total / 1000) % 60
    val cs = (total % 1000) / 100
    val base = if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s) else String.format(java.util.Locale.US, "%02d:%02d", m, s)
    return if (withFraction) "$base.$cs" else base
}

fun savingsPercent(before: Long, after: Long): Int =
    if (before <= 0) 0 else ((1.0 - after.toDouble() / before) * 100).roundToInt()
