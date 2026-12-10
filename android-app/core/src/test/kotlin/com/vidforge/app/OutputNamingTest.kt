package com.vidforge.app

import com.vidforge.app.media.OutputNaming
import com.vidforge.app.media.SaveTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class OutputNamingTest {
    @Test fun keeps_the_original_name_with_the_new_extension() {
        assertEquals("VID_20261208.mp4", OutputNaming.unique(OutputNaming.stem("VID_20261208.mov"), "mp4") { false })
    }

    @Test fun adds_numbers_when_taken_case_insensitively() {
        val taken = setOf("clip.mp4", "clip (1).mp4")
        assertEquals("clip (2).mp4", OutputNaming.unique("clip", "mp4") { it.lowercase() in taken })
        assertEquals("Clip (2).mp4", OutputNaming.unique("Clip", "mp4") { it.lowercase() in taken })
    }

    @Test fun original_folder_never_reuses_the_originals_name() {
        // Saving next to the original: the source itself occupies its own name.
        val names = OutputNaming.planBatch(
            listOf("a.mp4", "b.mov"), { "mp4" }, { "DCIM/Camera" }, { setOf("a.mp4", "b.mov") },
        )
        assertEquals(listOf("a (1).mp4", "b.mp4"), names)
    }

    @Test fun duplicates_within_a_batch_get_numbered() {
        // Same name from two different folders, both going to one chosen folder.
        val names = OutputNaming.planBatch(
            listOf("trip.mp4", "trip.mp4", "trip.mkv", "other.mp4"), { "mp4" }, { "Movies/Out" }, { setOf("other.mp4") },
        )
        assertEquals(listOf("trip.mp4", "trip (1).mp4", "trip (2).mp4", "other (1).mp4"), names)
    }

    @Test fun different_folders_do_not_clash() {
        val folders = listOf("DCIM/Camera", "Download")
        val names = OutputNaming.planBatch(listOf("x.mp4", "x.mp4"), { "m4a" }, { folders[it] }, { emptySet() })
        assertEquals(listOf("x.m4a", "x.m4a"), names)
    }

    @Test fun unsafe_characters_and_missing_names_are_handled() {
        assertEquals("a_b_c", OutputNaming.stem("a/b:c.mp4"))
        assertEquals("video", OutputNaming.stem(".mp4"))
        assertEquals("no extension", OutputNaming.stem("no extension"))
    }

    @Test fun save_target_round_trips() {
        for (t in listOf(SaveTarget.Original, SaveTarget.AppFolder, SaveTarget.Folder("content://x/tree/primary%3AMovies", "Movies"))) {
            assertEquals(t, SaveTarget.decode(t.encode()))
        }
        assertEquals(SaveTarget.Original, SaveTarget.decode(null))
    }
}
