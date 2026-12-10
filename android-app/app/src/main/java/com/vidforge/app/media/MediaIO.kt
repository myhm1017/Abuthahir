package com.vidforge.app.media

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Reads basic facts about a picked file. Runs on IO. */
object MediaProbe {
    suspend fun probe(context: Context, uri: Uri): MediaInfo = withContext(Dispatchers.IO) {
        val cr = context.contentResolver
        // file:// links (some file managers share these) have no name column: use the file name in the link.
        var name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')?.takeIf { '.' in it } ?: "video"
        var size = 0L
        runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { name = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        }
        if (size <= 0) size = runCatching { cr.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L }.getOrDefault(0L)

        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            fun key(k: Int) = mmr.extractMetadata(k)
            val hasVideo = key(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            val hasAudio = key(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            val dur = key(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val rot = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            var w = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            if (rot % 180 != 0) { val t = w; w = h; h = t }
            var bitrate = key(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
            if (bitrate <= 0 && dur > 0) bitrate = (size * 8000 / dur).toInt()

            var fps = 0f
            var vMime: String? = null
            var aMime: String? = null
            runCatching {
                val ex = MediaExtractor()
                ex.setDataSource(context, uri, null)
                for (i in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(i)
                    val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/") && vMime == null) {
                        vMime = mime
                        if (f.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            fps = runCatching { f.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                                .getOrElse { f.getFloat(MediaFormat.KEY_FRAME_RATE) }
                        }
                    } else if (mime.startsWith("audio/") && aMime == null) aMime = mime
                }
                ex.release()
            }
            if (fps <= 0f) {
                val frames = key(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toFloatOrNull() ?: 0f
                if (frames > 0 && dur > 0) fps = frames * 1000f / dur
            }
            val where = Saver.originalFolder(context, uri)
            MediaInfo(
                uri = uri.toString(), name = name, sizeBytes = size, durationMs = dur,
                width = w, height = h, rotation = rot, fps = fps, bitrate = bitrate,
                hasVideo = hasVideo && w > 0, hasAudio = hasAudio, videoMime = vMime, audioMime = aMime,
                folder = where?.first, volume = where?.second,
            )
        } finally {
            runCatching { mmr.release() }
        }
    }
}

/** Frame grabbing for the timeline strip and snapshots. */
object Frames {
    suspend fun strip(context: Context, uri: Uri, durationMs: Long, count: Int, height: Int): List<Bitmap?> =
        withContext(Dispatchers.IO) {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, uri)
                List(count) { i ->
                    val t = (durationMs * (i + 0.5) / count * 1000).toLong()
                    runCatching {
                        val w = (height * 16 / 9)
                        mmr.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w, height)
                    }.getOrNull()
                }
            } catch (e: Exception) {
                emptyList()
            } finally {
                runCatching { mmr.release() }
            }
        }

    fun frameAt(context: Context, uri: Uri, timeMs: Long, maxSide: Int = 0): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            if (maxSide > 0) mmr.getScaledFrameAtTime(timeMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST, maxSide, maxSide)
            else mmr.getFrameAtTime(timeMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }
}

data class LibraryItem(
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val dateAdded: Long,
    val durationMs: Long,
    val mime: String,
)

/**
 * Exports go to the shared gallery folders (Movies / Music / Pictures → VidForge).
 * On Android 10+ an app can write there and see its own files with no storage permission.
 */
object Library {
    const val FOLDER = "VidForge"

    private fun collectionFor(mime: String): Pair<Uri, String> = when {
        mime.startsWith("audio/") -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Music/$FOLDER"
        mime.startsWith("image/") -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Pictures/$FOLDER"
        else -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Movies/$FOLDER"
    }

    suspend fun save(context: Context, file: File, displayName: String, mime: String): Uri = withContext(Dispatchers.IO) {
        val (collection, path) = collectionFor(mime)
        val cr = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, path)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = cr.insert(collection, values) ?: error("Couldn't create the output file")
        try {
            cr.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out, 1 shl 16) } }
                ?: error("Couldn't write the output file")
            cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            runCatching { cr.delete(uri, null, null) }
            throw e
        }
    }

    suspend fun saveBitmap(context: Context, bmp: Bitmap, displayName: String): Uri = withContext(Dispatchers.IO) {
        val tmp = File(context.cacheDir, "snap_${System.nanoTime()}.jpg")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        try { save(context, tmp, displayName, "image/jpeg") } finally { tmp.delete() }
    }

    suspend fun recent(context: Context, limit: Int = 30): List<LibraryItem> = withContext(Dispatchers.IO) {
        val items = ArrayList<LibraryItem>()
        val collections = listOf(
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
        )
        for (col in collections) {
            val isImage = col.toString().contains("images")
            val proj = buildList {
                add(MediaStore.MediaColumns._ID); add(MediaStore.MediaColumns.DISPLAY_NAME)
                add(MediaStore.MediaColumns.SIZE); add(MediaStore.MediaColumns.DATE_ADDED)
                add(MediaStore.MediaColumns.MIME_TYPE)
                if (!isImage) add(MediaStore.MediaColumns.DURATION)
            }.toTypedArray()
            runCatching {
                // Without a storage permission MediaStore only returns files this app created,
                // wherever they were saved (VidForge folders or next to the originals).
                context.contentResolver.query(
                    col, proj, null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC",
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        items += LibraryItem(
                            uri = ContentUris.withAppendedId(col, id),
                            name = c.getString(1) ?: "file",
                            sizeBytes = c.getLong(2),
                            dateAdded = c.getLong(3),
                            mime = c.getString(4) ?: "",
                            durationMs = if (!isImage && !c.isNull(5)) c.getLong(5) else 0L,
                        )
                    }
                }
            }
        }
        for ((uri, mime) in Saver.rememberedFiles(context)) {
            val row = runCatching {
                context.contentResolver.query(
                    uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                    null, null, null,
                )?.use { c -> if (c.moveToFirst()) LibraryItem(uri, c.getString(0) ?: "file", c.getLong(1), c.getLong(2) / 1000, 0, mime) else null }
            }.getOrNull()
            if (row != null) items += row else Saver.forget(context, uri)
        }
        items.distinctBy { it.uri }.sortedByDescending { it.dateAdded }.take(limit)
    }

    suspend fun thumbnail(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.loadThumbnail(uri, Size(240, 240), null) }.getOrNull()
            ?: runCatching { Frames.frameAt(context, uri, 1_000, maxSide = 240) }.getOrNull()
    }

    suspend fun delete(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (DocumentsContract.isDocumentUri(context, uri)) {
                DocumentsContract.deleteDocument(context.contentResolver, uri).also { if (it) Saver.forget(context, uri) }
            } else context.contentResolver.delete(uri, null, null) > 0
        }.getOrDefault(false)
    }

    fun share(context: Context, uri: Uri, mime: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun open(context: Context, uri: Uri, mime: String) {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(view) }
    }
}
