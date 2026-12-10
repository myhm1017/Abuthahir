package com.vidforge.app.media

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.vidforge.app.CrashLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Where one output will be written, worked out before the export starts so the UI can show it. */
data class Destination(
    /** Shown to the user, e.g. "DCIM/Camera" or "Movies/VidForge". */
    val label: String,
    /** Key that groups files landing in the same folder, for duplicate-name planning. */
    val folderKey: String,
    internal val mediaCollection: Uri? = null,
    internal val relativePath: String? = null,
    internal val tree: Uri? = null,
    /** Why the file isn't going where the user asked, if it isn't. */
    val note: String? = null,
    /** True when this folder is the original's own folder, so the original's name is taken there. */
    val besideOriginal: Boolean = false,
)

data class SavedFile(val uri: Uri, val name: String, val location: String, val note: String?)

/**
 * Saves finished exports. Never overwrites anything: names are made unique and Android's own
 * storage also refuses to reuse an existing name.
 *
 * - Original folder: written through MediaStore into the same folder (DCIM/…, Movies/…, Pictures/…,
 *   Download/…, Music/…). No storage permission is needed to add new files there.
 * - Chosen folder: written through the folder permission the user granted with the folder picker.
 * - Otherwise: Movies, Music or Pictures / VidForge.
 */
object Saver {
    private const val APP = Library.FOLDER
    private const val HISTORY = "tree_history"

    // ---------------------------------------------------------------- original folder discovery

    /** Folder and storage volume of a picked file, when Android reveals them. */
    fun originalFolder(context: Context, uri: Uri): Pair<String, String>? = runCatching {
        when {
            uri.authority == "com.android.externalstorage.documents" && "document" in uri.pathSegments -> {
                // Document ids look like "primary:DCIM/Camera/clip.mp4" or "1A2B-3C4D:Movies/clip.mp4".
                val id = DocumentsContract.getDocumentId(uri)
                val root = id.substringBefore(':')
                val dir = id.substringAfter(':', "").substringBeforeLast('/', "")
                if (dir.isEmpty()) null
                else dir to (if (root.equals("primary", true)) MediaStore.VOLUME_EXTERNAL_PRIMARY else root.lowercase())
            }
            uri.authority == MediaStore.AUTHORITY -> queryFolder(context, uri)
            DocumentsContract.isDocumentUri(context, uri) ->
                runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull()?.let { queryFolder(context, it) }
            else -> null
        }
    }.getOrNull()

    private fun queryFolder(context: Context, uri: Uri): Pair<String, String>? =
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.VOLUME_NAME), null, null, null)
            ?.use { c ->
                if (!c.moveToFirst()) return null
                val rel = c.getString(0)?.trim('/')?.takeIf { it.isNotEmpty() } ?: return null
                rel to (c.getString(1) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }

    // ---------------------------------------------------------------- destination

    private fun appFolder(mime: String): Pair<Uri, String> = when {
        mime.startsWith("audio/") -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "${Environment.DIRECTORY_MUSIC}/$APP"
        mime.startsWith("image/") -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "${Environment.DIRECTORY_PICTURES}/$APP"
        else -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "${Environment.DIRECTORY_MOVIES}/$APP"
    }

    private fun appDestination(mime: String, note: String?): Destination {
        val (col, path) = appFolder(mime)
        return Destination(path, "app:$path", col, "$path/", note = note)
    }

    /** The MediaStore collection Android accepts for this file type in that top-level folder. */
    private fun mediaCollectionFor(mime: String, folder: String, volume: String): Uri? {
        val top = folder.substringBefore('/')
        fun inAny(vararg dirs: String) = dirs.any { it.equals(top, ignoreCase = true) }
        return when {
            inAny(Environment.DIRECTORY_DOWNLOADS) -> MediaStore.Downloads.getContentUri(volume)
            mime.startsWith("video/") && inAny(Environment.DIRECTORY_DCIM, Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_PICTURES) ->
                MediaStore.Video.Media.getContentUri(volume)
            mime.startsWith("image/") && inAny(Environment.DIRECTORY_DCIM, Environment.DIRECTORY_PICTURES) ->
                MediaStore.Images.Media.getContentUri(volume)
            mime.startsWith("audio/") && inAny(
                Environment.DIRECTORY_MUSIC, Environment.DIRECTORY_PODCASTS, Environment.DIRECTORY_RINGTONES,
                Environment.DIRECTORY_ALARMS, Environment.DIRECTORY_NOTIFICATIONS, "Audiobooks", "Recordings",
            ) -> MediaStore.Audio.Media.getContentUri(volume)
            else -> null
        }
    }

    private fun typeWord(mime: String) = when {
        mime.startsWith("audio/") -> "Audio"
        mime.startsWith("image/") -> "GIF"
        else -> "Video"
    }

    fun destination(context: Context, info: MediaInfo, mime: String, target: SaveTarget): Destination = when (target) {
        SaveTarget.AppFolder -> appDestination(mime, null)
        is SaveTarget.Folder -> {
            val tree = Uri.parse(target.treeUri)
            val granted = context.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isWritePermission }
            if (granted) Destination(target.label, "tree:${target.treeUri}", tree = tree)
            else appDestination(mime, "The chosen folder can't be reached any more, so it went here. Pick the folder again in Save to.")
        }
        SaveTarget.Original -> {
            val folder = info.folder
            val volume = info.volume ?: MediaStore.VOLUME_EXTERNAL_PRIMARY
            val col = folder?.let { mediaCollectionFor(mime, it, volume) }
            when {
                folder == null -> appDestination(mime, "Android didn't say which folder this video is in (the gallery picker never does). To save next to the original, open it with Select video or Add from Files, or choose a folder.")
                col == null -> appDestination(mime, "Android doesn't allow ${typeWord(mime).lowercase()} files in ${folder.substringBefore('/')}, so it went here.")
                else -> {
                    val label = if (volume == MediaStore.VOLUME_EXTERNAL_PRIMARY) folder else "SD card/$folder"
                    Destination(label, "media:$volume:$folder", col, "$folder/", besideOriginal = true)
                }
            }
        }
    }

    // ---------------------------------------------------------------- saving

    suspend fun save(context: Context, file: File, info: MediaInfo, ext: String, mime: String, target: SaveTarget): SavedFile =
        withContext(Dispatchers.IO) {
            val dest = destination(context, info, mime, target)
            val stem = OutputNaming.stem(info.name)
            try {
                when {
                    dest.tree != null -> saveToTree(context, file, dest, stem, ext, mime)
                    else -> saveToMediaStore(context, file, dest, stem, ext, mime, info)
                }
            } catch (t: Throwable) {
                if (dest.folderKey.startsWith("app:")) throw t
                // The folder refused the file (removed SD card, revoked access…): fall back, don't lose the export.
                CrashLog.record(context, "Saving to ${dest.label} failed, used the VidForge folder", t)
                val fallback = appDestination(mime, "Couldn't write to ${dest.label}, so it went here.")
                saveToMediaStore(context, file, fallback, stem, ext, mime, info)
            }
        }

    private fun saveToMediaStore(context: Context, file: File, dest: Destination, stem: String, ext: String, mime: String, info: MediaInfo): SavedFile {
        val cr = context.contentResolver
        val col = dest.mediaCollection!!
        val originalName = info.name.lowercase()
        var lastError: Throwable? = null
        for (n in 0..99) {
            val wanted = OutputNaming.candidate(stem, ext, n)
            // Next to the original its own name is always taken; don't even ask for it.
            if (dest.besideOriginal && wanted.lowercase() == originalName) continue
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, wanted)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, dest.relativePath)
                // No IS_PENDING: Android then checks the real final name for clashes and adds
                // " (1)", " (2)"… itself if a file we can't see already uses it.
            }
            val uri = try { cr.insert(col, values) } catch (t: Throwable) { lastError = t; null } ?: continue
            try {
                cr.openOutputStream(uri, "w")?.use { out -> file.inputStream().use { it.copyTo(out, 1 shl 16) } }
                    ?: error("Couldn't write the output file")
            } catch (t: Throwable) {
                runCatching { cr.delete(uri, null, null) }
                throw t
            }
            val actual = displayName(context, uri) ?: wanted
            return SavedFile(uri, actual, dest.label, dest.note)
        }
        throw IllegalStateException("Couldn't create a file in ${dest.label}", lastError)
    }

    private fun saveToTree(context: Context, file: File, dest: Destination, stem: String, ext: String, mime: String): SavedFile {
        val cr = context.contentResolver
        val tree = dest.tree!!
        val parentId = DocumentsContract.getTreeDocumentId(tree)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, parentId)
        val taken = HashSet<String>()
        cr.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId), arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { c -> while (c.moveToNext()) c.getString(0)?.let { taken += it.lowercase() } }
        val name = OutputNaming.unique(stem, ext) { it.lowercase() in taken }
        val doc = DocumentsContract.createDocument(cr, parent, mime, name) ?: error("Couldn't create a file in ${dest.label}")
        try {
            cr.openOutputStream(doc, "w")?.use { out -> file.inputStream().use { it.copyTo(out, 1 shl 16) } }
                ?: error("Couldn't write the output file")
        } catch (t: Throwable) {
            runCatching { DocumentsContract.deleteDocument(cr, doc) }
            throw t
        }
        remember(context, doc, mime)
        return SavedFile(doc, displayName(context, doc) ?: name, dest.label, dest.note)
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    // ---------------------------------------------------------------- chosen folders

    /** Keeps access to a folder picked with the system folder picker, across restarts. */
    fun adoptFolder(context: Context, tree: Uri): SaveTarget.Folder {
        context.contentResolver.takePersistableUriPermission(
            tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        return SaveTarget.Folder(tree.toString(), folderLabel(context, tree))
    }

    fun folderLabel(context: Context, tree: Uri): String {
        val id = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull().orEmpty()
        if (tree.authority == "com.android.externalstorage.documents" && ':' in id) {
            val root = id.substringBefore(':')
            val path = id.substringAfter(':').trim('/')
            val volume = if (root.equals("primary", true)) "Internal storage" else "SD card"
            return if (path.isEmpty()) volume else path
        }
        return runCatching {
            context.contentResolver.query(
                DocumentsContract.buildDocumentUriUsingTree(tree, id), arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null,
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: "Chosen folder"
    }

    /** Files saved into chosen folders, so "Recent exports" can list them too. */
    private fun remember(context: Context, uri: Uri, mime: String) {
        val prefs = context.getSharedPreferences("library", 0)
        val list = prefs.getString(HISTORY, "").orEmpty().lines().filter { it.isNotBlank() }
        val updated = (listOf("$mime $uri") + list).distinct().take(60)
        prefs.edit().putString(HISTORY, updated.joinToString("\n")).apply()
    }

    internal fun rememberedFiles(context: Context): List<Pair<Uri, String>> =
        context.getSharedPreferences("library", 0).getString(HISTORY, "").orEmpty().lines()
            .mapNotNull { line -> line.split(' ', limit = 2).takeIf { it.size == 2 }?.let { Uri.parse(it[1]) to it[0] } }

    internal fun forget(context: Context, uri: Uri) {
        val prefs = context.getSharedPreferences("library", 0)
        val kept = prefs.getString(HISTORY, "").orEmpty().lines().filter { it.isNotBlank() && !it.endsWith(" $uri") }
        prefs.edit().putString(HISTORY, kept.joinToString("\n")).apply()
    }
}
