package com.vidforge.app

import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import com.vidforge.app.media.EditState
import com.vidforge.app.media.ExportManager
import com.vidforge.app.media.ExportRequest
import com.vidforge.app.media.ExportService
import com.vidforge.app.media.ExportSettings
import com.vidforge.app.media.ExportState
import com.vidforge.app.media.MediaInfo
import com.vidforge.app.media.Planner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The foreground type the system receives. androidx's ServiceCompat turned mediaProcessing into "none". */
@RunWith(RobolectricTestRunner::class)
class ExportServiceTest {
    private val app get() = ApplicationProvider.getApplicationContext<VidForgeApp>()

    @Before fun queue() {
        val info = MediaInfo("content://missing/1", "clip.mp4", 1_000_000, 3_000, 640, 360, 0, 30f, 2_000_000, true, true, "video/avc", "audio/mp4a-latm")
        val edit = EditState(endMs = 3_000)
        val s = ExportSettings()
        ExportManager.set(ExportState.Idle)
        ExportManager.pending = listOf(ExportRequest(info, edit, s, Planner.plan(info, edit, s), "clip.mp4"))
        ExportManager.batch = false
    }

    private fun startService() = Robolectric.buildService(ExportService::class.java, Intent(app, ExportService::class.java)).create()
        .also { it.startCommand(0, 1) }.get()

    @Test @Config(sdk = [36]) fun android16_uses_media_processing() =
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING, startService().foregroundServiceType)

    @Test @Config(sdk = [35]) fun android15_uses_media_processing() =
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING, startService().foregroundServiceType)

    @Test @Config(sdk = [34]) fun android14_uses_data_sync() =
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, startService().foregroundServiceType)

    @Test @Config(sdk = [35]) fun refused_foreground_still_exports_without_crashing() {
        val controller = Robolectric.buildService(ExportService::class.java, Intent(app, ExportService::class.java)).create()
        shadowOf(controller.get()).setThrowInStartForeground(SecurityException("refused"))
        controller.startCommand(0, 1)
        // The export ran and ended on its own (this source doesn't exist), instead of the app dying.
        val end = System.currentTimeMillis() + 8_000
        while (ExportManager.state.value is ExportState.Idle && System.currentTimeMillis() < end) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50)); Thread.sleep(20)
        }
        println("state after refused foreground: ${ExportManager.state.value}")
        assertTrue(ExportManager.state.value !is ExportState.Idle)
        assertTrue(java.io.File(app.filesDir, "diagnostics.txt").readText().contains("export continued"))
    }
}
