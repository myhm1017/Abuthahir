package com.vidforge.app

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.TrackGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.trackselection.FixedTrackSelection
import androidx.media3.exoplayer.upstream.Allocation
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regression test for the out-of-memory crash on a Galaxy S23 (256 MB heap): the editor preview and
 * the exporter each buffered up to ~137 MB of a high-bitrate video in the app's heap.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PreviewMemoryTest {

    /** Simulates a fast local file: keeps loading 64 KB chunks while the load control says yes. */
    private fun bytesBuffered(lc: DefaultLoadControl): Long {
        val id = PlayerId.UNSET
        lc.onPrepared(id)
        val video = TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).setWidth(3840).setHeight(2160).build())
        val audio = TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build())
        val selections = arrayOf<ExoTrackSelection>(FixedTrackSelection(video, 0), FixedTrackSelection(audio, 0))
        fun params(bufferedUs: Long) = LoadControl.Parameters(
            id, Timeline.EMPTY, MediaSource.MediaPeriodId(Any()), 0, bufferedUs, 1f, false, false, C.TIME_UNSET, C.TIME_UNSET,
        )
        lc.onTracksSelected(params(0), TrackGroupArray(video, audio), selections)
        val held = ArrayList<Allocation>()
        // 1 s of buffered media is always below the time cap, so only the byte cap can stop loading.
        while (lc.shouldContinueLoading(params(1_000_000)) && held.size < 10_000) held += lc.allocator.allocate()
        return held.size.toLong() * C.DEFAULT_BUFFER_SEGMENT_SIZE
    }

    @Test fun preview_buffer_is_small() {
        val preview = bytesBuffered(previewLoadControl())
        println("preview buffers ${preview / 1_048_576} MB")
        assertTrue("preview buffered ${preview / 1_048_576} MB", preview <= PREVIEW_BUFFER_BYTES + C.DEFAULT_BUFFER_SEGMENT_SIZE)
    }

    @Test fun default_buffer_is_what_overflowed_the_heap() {
        val default = bytesBuffered(DefaultLoadControl())
        println("ExoPlayer default buffers ${default / 1_048_576} MB")
        // Preview default + exporter default together exceed a 256 MB heap.
        assertTrue(2 * default > 256L * 1_048_576)
        assertTrue(bytesBuffered(previewLoadControl()) + default < 256L * 1_048_576 * 3 / 4)
    }
}
