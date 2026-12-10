package com.vidforge.app

import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import com.vidforge.app.media.MediaInfo
import com.vidforge.app.media.SaveTarget
import com.vidforge.app.media.Saver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Where outputs go: next to the original when Android allows it, otherwise the VidForge folder, with a reason. */
@RunWith(RobolectricTestRunner::class)
class SaverTest {
    private val app get() = ApplicationProvider.getApplicationContext<VidForgeApp>()

    private fun info(folder: String?, volume: String? = null, name: String = "VID_1.mp4") =
        MediaInfo("content://x/1", name, 1_000_000, 3_000, 640, 360, 0, 30f, 2_000_000, true, true, "video/avc", "audio/mp4a-latm", folder = folder, volume = volume)

    @Test fun reads_folder_from_files_app_document() {
        val uri = Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADCIM%2FCamera%2FVID_1.mp4")
        assertEquals("DCIM/Camera" to MediaStore.VOLUME_EXTERNAL_PRIMARY, Saver.originalFolder(app, uri))
    }

    @Test fun reads_sd_card_folder() {
        val uri = Uri.parse("content://com.android.externalstorage.documents/document/1A2B-3C4D%3AMovies%2FTrip%2Fa.mp4")
        assertEquals("Movies/Trip" to "1a2b-3c4d", Saver.originalFolder(app, uri))
    }

    @Test fun photo_picker_reveals_no_folder() =
        assertNull(Saver.originalFolder(app, Uri.parse("content://media/picker/0/com.android.providers.media.photopicker/media/42")))

    @Test fun original_folder_is_used_for_camera_videos() {
        val d = Saver.destination(app, info("DCIM/Camera"), "video/mp4", SaveTarget.Original)
        assertEquals("DCIM/Camera", d.label)
        assertTrue(d.besideOriginal)
        assertNull(d.note)
    }

    @Test fun download_folder_takes_any_type() {
        val d = Saver.destination(app, info("Download/Telegram"), "audio/mp4", SaveTarget.Original)
        assertEquals("Download/Telegram", d.label)
        assertTrue(d.besideOriginal)
    }

    @Test fun sd_card_is_labelled() =
        assertEquals("SD card/Movies", Saver.destination(app, info("Movies", "1a2b-3c4d"), "video/mp4", SaveTarget.Original).label)

    @Test fun audio_cannot_go_into_dcim_so_it_falls_back_with_a_reason() {
        val d = Saver.destination(app, info("DCIM/Camera"), "audio/mp4", SaveTarget.Original)
        assertEquals("Music/VidForge", d.label)
        assertFalse(d.besideOriginal)
        assertNotNull(d.note)
    }

    @Test fun unknown_folder_falls_back_with_a_reason() {
        val d = Saver.destination(app, info(null), "video/mp4", SaveTarget.Original)
        assertEquals("Movies/VidForge", d.label)
        assertNotNull(d.note)
    }

    @Test fun lost_folder_permission_falls_back() {
        val t = SaveTarget.Folder("content://com.android.externalstorage.documents/tree/primary%3AExports", "Exports")
        val d = Saver.destination(app, info("DCIM/Camera"), "video/mp4", t)
        assertEquals("Movies/VidForge", d.label)
        assertNotNull(d.note)
    }

    @Test fun save_target_survives_restart() {
        val t = SaveTarget.Folder("content://com.android.externalstorage.documents/tree/primary%3AExports", "Exports")
        for (x in listOf(SaveTarget.Original, SaveTarget.AppFolder, t)) assertEquals(x, SaveTarget.decode(x.encode()))
    }

    @Test fun folder_label_from_tree() {
        assertEquals("Movies/Compressed", Saver.folderLabel(app, Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AMovies%2FCompressed")))
        assertEquals("Internal storage", Saver.folderLabel(app, Uri.parse("content://com.android.externalstorage.documents/tree/primary%3A")))
    }
}
