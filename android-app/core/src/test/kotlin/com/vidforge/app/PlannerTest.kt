package com.vidforge.app

import com.vidforge.app.media.*
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannerTest {
    private fun info(w: Int = 1920, h: Int = 1080, bitrate: Int = 17_000_000, dur: Long = 60_000) = MediaInfo(
        uri = "content://x", name = "clip.mp4", sizeBytes = bitrate.toLong() * dur / 8000, durationMs = dur,
        width = w, height = h, rotation = 0, fps = 30f, bitrate = bitrate, hasVideo = true, hasAudio = true,
        videoMime = "video/avc", audioMime = "audio/mp4a-latm",
    )
    private val edit = EditState(0, 60_000)

    @Test fun outputSizeHandlesScaleRotateCropAndNoUpscale() {
        assertEquals(Triple(1280, 720, true), Planner.outputSize(info(), edit, 720))
        assertEquals(Triple(720, 1280, true), Planner.outputSize(info(), edit.copy(rotation = 90), 720))
        assertEquals(Triple(1920, 1080, false), Planner.outputSize(info(), edit, 2160))
        assertEquals(Triple(1920, 1080, false), Planner.outputSize(info(), edit, 0))
        val half = edit.copy(crop = CropRect(0f, 0f, 0.5f, 1f))
        assertEquals(Triple(720, 810, true), Planner.outputSize(info(), half, 720))
        // portrait source: short side is the width
        assertEquals(Triple(720, 1280, true), Planner.outputSize(info(1080, 1920), edit, 720))
        // odd sizes are made even
        val (w, h, _) = Planner.outputSize(info(1001, 777), edit, 0)
        assertEquals(0, w % 2); assertEquals(0, h % 2)
    }

    @Test fun qualityLevelsAndCodecsOrderedAndAlwaysSmallerThanSource() {
        val src = info()
        val rates = Quality.entries.map { q -> Planner.plan(src, edit, ExportSettings(quality = q)).videoBitrate }
        for (i in 1 until rates.size) assertTrue("$rates", rates[i] < rates[i - 1])
        val hevc = Planner.plan(src, edit, ExportSettings(codec = VideoCodec.HEVC)).videoBitrate
        val avc = Planner.plan(src, edit, ExportSettings(codec = VideoCodec.H264)).videoBitrate
        val av1 = Planner.plan(src, edit, ExportSettings(codec = VideoCodec.AV1)).videoBitrate
        assertTrue(av1 < hevc && hevc < avc)
        // already tiny source: never ask for more than a fraction of it
        val lowSrc = info(bitrate = 1_200_000)
        val p = Planner.plan(lowSrc, edit, ExportSettings(quality = Quality.LOSSLESS))
        assertTrue(p.estimatedBytes < lowSrc.sizeBytes)
    }

    @Test fun balancedHevc1080pIsSensible() {
        val bps = Planner.plan(info(), edit, ExportSettings()).videoBitrate
        assertTrue("got $bps", bps in 2_000_000..4_000_000)
    }

    @Test fun targetSizeMath() {
        val s = ExportSettings(mode = CompressionMode.TARGET_SIZE, targetMb = 25f)
        val p = Planner.plan(info(), edit, s)
        val expectedTotal = 25L * 1024 * 1024 * 8 / 60
        assertEquals(((expectedTotal - 128_000) * 0.94).toInt().toDouble(), p.videoBitrate.toDouble(), 2.0)
        assertTrue(p.estimatedBytes <= 25L * 1024 * 1024)
    }

    @Test fun speedChangesDuration() {
        val p = Planner.plan(info(), edit.copy(speed = 2f), ExportSettings())
        assertEquals(30_000, p.durationMs)
    }

    @Test fun audioOnlyAndMuted() {
        val m4a = Planner.plan(info(), edit, ExportSettings(format = OutputFormat.M4A, audioKbps = 128))
        assertEquals(128_000, m4a.audioBitrate)
        assertEquals(0, m4a.videoBitrate)
        val muted = Planner.plan(info(), edit.copy(removeAudio = true), ExportSettings())
        assertEquals(0, muted.audioBitrate)
    }

    @Test fun cropToNdc() {
        assertArrayEquals(floatArrayOf(-1f, 1f, -1f, 1f), CropRect.FULL.toNdc(), 1e-6f)
        // left half, top half
        assertArrayEquals(floatArrayOf(-1f, 0f, 0f, 1f), CropRect(0f, 0f, 0.5f, 0.5f).toNdc(), 1e-6f)
        val sq = CropRect.centered(1f, 1920, 1080)
        assertEquals(1080f / 1920f, sq.w, 1e-4f); assertEquals(1f, sq.h, 1e-6f)
        assertEquals((1f - sq.w) / 2, sq.x, 1e-6f)
    }

    @Test fun formatting() {
        assertEquals("1.5 MB", formatBytes(1_572_864))
        assertEquals("512 B", formatBytes(512))
        assertEquals("01:05.5", formatTime(65_500))
        assertEquals("1:00:00", formatTime(3_600_000, withFraction = false))
        assertEquals(75, savingsPercent(100, 25))
    }
}
