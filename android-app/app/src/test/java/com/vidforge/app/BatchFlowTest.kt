package com.vidforge.app

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import com.vidforge.app.media.ExportManager
import com.vidforge.app.media.ExportService
import com.vidforge.app.media.ExportState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import org.robolectric.shadows.util.DataSource
import java.io.File

/** Adds several files (two share a name), taps "Compress 3 files", and runs the batch through the export service. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h880dp-xhdpi")
class BatchFlowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before fun reset() { ExportManager.set(ExportState.Idle); ExportManager.pending = null }

    private fun video(dir: String, name: String): Uri {
        val f = File(rule.activity.cacheDir, "$dir/$name").apply { parentFile!!.mkdirs() }
        val src = System.getProperty("vf.sample")?.let(::File)
        if (src != null && src.exists()) src.copyTo(f, overwrite = true) else f.writeBytes(ByteArray(1024))
        val uri = Uri.fromFile(f)
        val ds = DataSource.toDataSource(rule.activity, uri)
        mapOf(
            MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO to "yes",
            MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO to "yes",
            MediaMetadataRetriever.METADATA_KEY_DURATION to "3000",
            MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH to "640",
            MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT to "360",
            MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION to "0",
            MediaMetadataRetriever.METADATA_KEY_BITRATE to "140000",
        ).forEach { (k, v) -> ShadowMediaMetadataRetriever.addMetadata(ds, k, v) }
        return uri
    }

    private fun idle(ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
            Thread.sleep(20)
        }
    }

    @Test fun batch_of_three() {
        val vm = ViewModelProvider(rule.activity)[AppViewModel::class.java]
        val uris = listOf(video("a", "holiday.mp4"), video("b", "holiday.mp4"), video("c", "talk.mp4"))
        rule.runOnUiThread { vm.openBatch(); vm.addToBatch(uris + uris[0]) } // picking a file twice adds it once
        val end = System.currentTimeMillis() + 10_000
        while (vm.batch.size < 3 || vm.batchAdding > 0) { check(System.currentTimeMillis() < end) { "added ${vm.batch.size}" }; idle(100) }
        assertEquals(3, vm.batch.size)

        val names = vm.batchNames()
        println("planned names: $names")
        assertEquals(listOf("holiday.mp4", "holiday (1).mp4", "talk.mp4"), names)

        rule.waitForIdle()
        rule.onNodeWithText("Compress 3 files").performScrollTo().performClick()
        rule.waitForIdle()
        val started: Intent? = shadowOf(rule.activity.application).nextStartedService
        assertNotNull("export service was not started", started)
        assertTrue(ExportManager.batch)
        assertEquals(3, ExportManager.pending?.size)
        assertEquals(names, ExportManager.pending!!.map { it.outputName })

        Robolectric.buildService(ExportService::class.java, started).create().startCommand(0, 1)
        val stop = System.currentTimeMillis() + 30_000
        while (ExportManager.state.value !is ExportState.BatchDone && System.currentTimeMillis() < stop) idle(200)
        val done = ExportManager.state.value
        println("FINAL STATE: $done")
        assertTrue("batch should end with a per-file summary, was $done", done is ExportState.BatchDone)
        assertEquals(3, (done as ExportState.BatchDone).results.size)
        rule.waitForIdle()
        rule.runOnUiThread { vm.dismissExport() }
        // Saved files leave the list; failed ones stay so they can be retried.
        assertEquals(done.results.count { !it.ok }, vm.batch.size)
    }
}
