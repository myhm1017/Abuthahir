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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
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
import java.util.Collections

/** Drives the real UI: open a video via a quick action, tap "Start export", run the export service. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h880dp-xhdpi")
class ExportFlowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val background = Collections.synchronizedList(ArrayList<Throwable>())

    @org.junit.Before fun reset() { ExportManager.set(ExportState.Idle); ExportManager.pending = null }

    private fun fakeVideo(): Uri {
        val f = File(rule.activity.cacheDir, "sample.mp4")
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

    private fun run(action: QuickAction?, configure: (AppViewModel) -> Unit = {}) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e -> background += e; System.err.println("UNCAUGHT on ${t.name}"); e.printStackTrace() }
        try {
            val vm = ViewModelProvider(rule.activity)[AppViewModel::class.java]
            val uri = fakeVideo()
            rule.runOnUiThread { vm.open(uri, action) }
            runCatching {
                val end = System.currentTimeMillis() + 8_000
                while (vm.screen != Screen.EDITOR) { check(System.currentTimeMillis() < end); idle(100) }
            }
                .onFailure {
                    Thread.getAllStackTraces().filter { it.key.name.contains("Dispatcher") || it.key.name.contains("main") }.forEach { (t, st) ->
                        System.err.println("THREAD ${t.name} ${t.state}\n  " + st.take(25).joinToString("\n  "))
                    }
                    error("editor not opened: loading=${vm.loading} message=${vm.message} media=${vm.media}")
                }
            rule.runOnUiThread { configure(vm); vm.showExportSheet = true }
            rule.waitForIdle()
            rule.onNodeWithText("Start export").performScrollTo().performClick()
            rule.waitForIdle()

            val started: Intent? = shadowOf(rule.activity.application).nextStartedService
            assertNotNull("export service was not started", started)
            assertTrue(ExportManager.state.value is ExportState.Running)
            assertTrue("preview buffer must be released during export", vm.player.playbackState == androidx.media3.common.Player.STATE_IDLE)
            val service = Robolectric.buildService(ExportService::class.java, started).create()
            service.startCommand(0, 1)
            idle(4_000)
            println("FINAL STATE: ${ExportManager.state.value}")
            rule.waitForIdle()
            assertTrue("background thread crashed: $background", background.isEmpty())
            rule.runOnUiThread { vm.dismissExport() }
            assertTrue("preview reloads after export", vm.player.playbackState != androidx.media3.common.Player.STATE_IDLE)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(prev)
        }
    }

    @Test fun convert_mp4() = run(QuickAction.CONVERT)

    /** Taps every control in the export sheet, the way a user exploring it would. */
    @Test fun tap_every_sheet_control() {
        val vm = ViewModelProvider(rule.activity)[AppViewModel::class.java]
        val uri = fakeVideo()
        rule.runOnUiThread { vm.open(uri, QuickAction.CONVERT) }
        val end = System.currentTimeMillis() + 8_000
        while (vm.screen != Screen.EDITOR || !vm.showExportSheet) { check(System.currentTimeMillis() < end); idle(100) }
        rule.waitForIdle()
        fun tap(t: String) {
            println("tap $t")
            rule.onNodeWithText(t, substring = true).performScrollTo().performClick()
            rule.waitForIdle(); idle(200)
        }
        tap("M4A"); tap("96 kbps"); tap("GIF"); tap("640 px"); tap("15 fps"); tap("MP4")
        tap("Maximum compatibility"); tap("Target size"); tap("By quality"); tap("360p"); tap("192 kbps")
        tap("Keep original quality")
        tap("Start export")
        println("STATE ${ExportManager.state.value}")
    }

    @Test fun compress_target_size() = run(QuickAction.COMPRESS) { it.updateSettings(it.settings.copy(mode = com.vidforge.app.media.CompressionMode.TARGET_SIZE, targetMb = 1f)) }

    @Test fun extract_audio() = run(QuickAction.EXTRACT_AUDIO)

    @Test fun gif() = run(QuickAction.GIF)

    @Test fun fast_trim() = run(QuickAction.TRIM) { it.updateSettings(it.settings.copy(keepOriginalQuality = true)) }

    @Test fun edits() = run(QuickAction.CONVERT) {
        it.updateEdit(it.edit.copy(rotation = 90, speed = 2f, volume = 1.5f, crop = com.vidforge.app.media.CropRect(0.1f, 0.1f, 0.5f, 0.5f)))
    }
}
