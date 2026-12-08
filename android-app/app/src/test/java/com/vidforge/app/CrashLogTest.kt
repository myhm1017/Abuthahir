package com.vidforge.app

import android.content.Intent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.vidforge.app.media.ExportManager
import com.vidforge.app.media.ExportService
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h880dp-xhdpi")
class CrashLogTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<VidForgeApp>()

    @Test fun fatal_crash_is_saved_then_shown_once_on_next_launch() {
        CrashLog.clear(app)
        CrashLog.record(app, "Promoting export to foreground (export continued)", SecurityException("test note"))
        // What the installed handler does when any thread dies.
        val boom = IllegalStateException("simulated crash")
        Thread.getDefaultUncaughtExceptionHandler()!!.let { h ->
            // Robolectric's own handler would rethrow; only exercise our wrapper's write.
            runCatching { h.uncaughtException(Thread.currentThread(), boom) }
        }
        val report = CrashLog.pending(app)
        assertNotNull(report)
        assertTrue(report!!.contains("simulated crash"))
        assertTrue(report.contains("test note"))

        ActivityScenario.launch(MainActivity::class.java).use {
            rule.onNodeWithText("VidForge closed unexpectedly").assertIsDisplayed()
            captureScreenRoboImage("build/screenshots/9_crash_report.png")
            rule.onNodeWithText("Copy details").performClick()
            rule.waitForIdle()
            assertNull(CrashLog.pending(app))
        }
    }

    @Test fun service_started_without_a_job_stops_quietly() {
        ExportManager.pending = null
        Robolectric.buildService(ExportService::class.java, Intent(app, ExportService::class.java)).create().startCommand(0, 1)
    }
}
