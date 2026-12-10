package com.vidforge.app

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.vidforge.app.media.CompressionMode
import com.vidforge.app.media.Codecs
import com.vidforge.app.media.EditState
import com.vidforge.app.media.ExportManager
import com.vidforge.app.media.ExportRequest
import com.vidforge.app.media.ExportSettings
import com.vidforge.app.media.ExportState
import com.vidforge.app.media.Frames
import com.vidforge.app.media.Library
import com.vidforge.app.media.LibraryItem
import com.vidforge.app.media.MediaInfo
import com.vidforge.app.media.MediaProbe
import com.vidforge.app.media.OutputFormat
import com.vidforge.app.media.Planner
import com.vidforge.app.media.OutputNaming
import com.vidforge.app.media.Quality
import com.vidforge.app.media.SaveTarget
import com.vidforge.app.media.Saver
import com.vidforge.app.media.VideoCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Tool { TRIM, CROP, ROTATE, SPEED, AUDIO }

enum class QuickAction { COMPRESS, CONVERT, TRIM, CROP, RESIZE, ROTATE, SPEED, EXTRACT_AUDIO, GIF }

enum class Screen { HOME, EDITOR, BATCH }

/**
 * The preview only needs a few seconds ahead of the playhead. ExoPlayer's default keeps up to 50 s
 * (about 137 MB of a 4K phone video) in the app's memory, even while paused.
 */
@OptIn(markerClass = [UnstableApi::class])
internal fun previewLoadControl(): DefaultLoadControl = DefaultLoadControl.Builder()
    .setBufferDurationsMs(2_000, 10_000, 500, 1_000)
    .setTargetBufferBytes(PREVIEW_BUFFER_BYTES)
    .setPrioritizeTimeOverSizeThresholds(false)
    .build()

internal const val PREVIEW_BUFFER_BYTES = 24 * 1024 * 1024

@OptIn(markerClass = [UnstableApi::class])
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", 0)

    var screen by mutableStateOf(Screen.HOME); private set
    var media by mutableStateOf<MediaInfo?>(null); private set
    var edit by mutableStateOf(EditState()); private set
    var settings by mutableStateOf(loadSettings()); private set
    var tool by mutableStateOf(Tool.TRIM)
    var loading by mutableStateOf(false); private set
    var showExportSheet by mutableStateOf(false)
    var strip by mutableStateOf<List<ImageBitmap?>>(emptyList()); private set
    var recent by mutableStateOf<List<LibraryItem>>(emptyList()); private set
    var codecs by mutableStateOf(setOf(VideoCodec.H264, VideoCodec.HEVC)); private set
    var message by mutableStateOf<String?>(null)
    var isPlaying by mutableStateOf(false); private set

    /** Where exports are saved. Default: next to the original. */
    var saveTarget by mutableStateOf(SaveTarget.decode(prefs.getString("saveTarget", null))); private set

    // Batch
    var batch by mutableStateOf<List<BatchItem>>(emptyList()); private set
    var batchSettings by mutableStateOf(settings.copy(format = OutputFormat.MP4, shortSide = 0, fps = 0, keepOriginalQuality = false)); private set
    var batchAdding by mutableStateOf(0); private set

    /** Remembered by the picker launchers so the editor opens with the right tool. */
    var pendingAction: QuickAction? = null

    val exportState = ExportManager.state

    val player: ExoPlayer by lazy {
        ExoPlayer.Builder(app).setLoadControl(previewLoadControl()).build().apply {
            setSeekParameters(SeekParameters.CLOSEST_SYNC)
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) { this@AppViewModel.isPlaying = playing }
            })
        }
    }

    private var stripJob: Job? = null

    init {
        refreshRecent()
        viewModelScope.launch { codecs = withContext(Dispatchers.Default) { Codecs.available() } }
    }

    fun open(uri: Uri, action: QuickAction? = pendingAction) {
        pendingAction = null
        if (loading) return
        loading = true
        viewModelScope.launch {
            val info = runCatching { MediaProbe.probe(getApplication(), uri) }.getOrNull()
            loading = false
            if (info == null || (!info.hasVideo && !info.hasAudio) || info.durationMs <= 0) {
                message = "Couldn't read that file. Try another video."
                return@launch
            }
            media = info
            edit = EditState(startMs = 0, endMs = info.durationMs)
            tool = if (info.isAudioOnly) Tool.TRIM else Tool.TRIM
            var s = settings.copy(keepOriginalQuality = false, shortSide = 0, fps = 0)
            if (s.codec !in codecs) s = s.copy(codec = if (VideoCodec.HEVC in codecs) VideoCodec.HEVC else VideoCodec.H264)
            s = s.copy(format = if (info.isAudioOnly) OutputFormat.M4A else if (s.format == OutputFormat.M4A) OutputFormat.MP4 else s.format)
            if (s.format == OutputFormat.GIF) s = s.copy(format = OutputFormat.MP4)
            var openSheet = false
            when (action) {
                QuickAction.COMPRESS -> { s = s.copy(format = if (info.isAudioOnly) OutputFormat.M4A else OutputFormat.MP4, mode = CompressionMode.QUALITY); openSheet = true }
                QuickAction.CONVERT -> openSheet = true
                QuickAction.RESIZE -> { s = s.copy(shortSide = 720); openSheet = true }
                QuickAction.EXTRACT_AUDIO -> { s = s.copy(format = OutputFormat.M4A); openSheet = true }
                QuickAction.GIF -> if (info.hasVideo) {
                    s = s.copy(format = OutputFormat.GIF)
                    edit = edit.copy(endMs = minOf(info.durationMs, 5_000))
                }
                QuickAction.TRIM -> tool = Tool.TRIM
                QuickAction.CROP -> tool = if (info.hasVideo) Tool.CROP else Tool.TRIM
                QuickAction.ROTATE -> tool = if (info.hasVideo) Tool.ROTATE else Tool.TRIM
                QuickAction.SPEED -> tool = Tool.SPEED
                null -> Unit
            }
            settings = s
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
            player.seekTo(0)
            applyPreviewParams()
            screen = Screen.EDITOR
            showExportSheet = openSheet
            loadStrip(uri, info)
        }
    }

    private fun loadStrip(uri: Uri, info: MediaInfo) {
        strip = emptyList()
        stripJob?.cancel()
        if (!info.hasVideo) return
        stripJob = viewModelScope.launch {
            val frames = Frames.strip(getApplication(), uri, info.durationMs, 10, 120)
            strip = frames.map { it?.asImageBitmap() }
        }
    }

    fun close() {
        player.pause()
        player.clearMediaItems()
        stripJob?.cancel()
        showExportSheet = false
        screen = Screen.HOME
        media = null
        strip = emptyList()
        refreshRecent()
    }

    fun updateEdit(e: EditState) {
        val info = media ?: return
        val start = e.startMs.coerceIn(0, info.durationMs)
        val end = e.endMs.coerceIn(start + 100, info.durationMs.coerceAtLeast(start + 100))
        edit = e.copy(startMs = start, endMs = end, crop = e.crop.clamped())
        applyPreviewParams()
    }

    private fun applyPreviewParams() {
        player.setPlaybackSpeed(edit.speed)
        player.volume = if (edit.removeAudio) 0f else edit.volume.coerceAtMost(1f)
    }

    fun updateSettings(s: ExportSettings) {
        settings = s
        prefs.edit {
            putString("codec", s.codec.name); putString("quality", s.quality.name)
            putString("mode", s.mode.name); putFloat("targetMb", s.targetMb); putInt("audioKbps", s.audioKbps)
            putInt("gifWidth", s.gifWidth); putInt("gifFps", s.gifFps)
        }
    }

    private fun loadSettings(): ExportSettings = runCatching {
        ExportSettings(
            codec = VideoCodec.valueOf(prefs.getString("codec", VideoCodec.HEVC.name)!!),
            quality = Quality.valueOf(prefs.getString("quality", Quality.BALANCED.name)!!),
            mode = CompressionMode.valueOf(prefs.getString("mode", CompressionMode.QUALITY.name)!!),
            targetMb = prefs.getFloat("targetMb", 25f),
            audioKbps = prefs.getInt("audioKbps", 128),
            gifWidth = prefs.getInt("gifWidth", 480),
            gifFps = prefs.getInt("gifFps", 12),
        )
    }.getOrDefault(ExportSettings())

    fun togglePlay() {
        val p = player
        if (p.isPlaying) { p.pause(); return }
        val pos = p.currentPosition
        if (pos < edit.startMs || pos >= edit.endMs - 80) p.seekTo(edit.startMs)
        p.play()
    }

    fun seek(ms: Long, precise: Boolean) {
        player.setSeekParameters(if (precise) SeekParameters.EXACT else SeekParameters.CLOSEST_SYNC)
        player.seekTo(ms.coerceAtLeast(0))
    }

    /** Called every frame while playing to keep playback inside the trimmed range. */
    fun onTick(pos: Long) {
        if (player.isPlaying && pos >= edit.endMs) {
            player.pause()
            player.seekTo(edit.startMs)
        }
    }

    fun startExport() {
        val info = media ?: return
        val s = settings.let { if (info.isAudioOnly) it.copy(format = OutputFormat.M4A) else it }
        val plan = Planner.plan(info, edit, s)
        // Free the preview's buffered media: the export reads the file with its own player, and two
        // full buffers of a high-bitrate phone video don't fit in the app's memory together.
        player.stop()
        showExportSheet = false
        ExportManager.start(getApplication(), ExportRequest(info, edit, s, plan, plannedName(info, s.format), saveTarget))
    }

    /** The name the file will most likely get: the original name, numbered if it would clash. */
    fun plannedName(info: MediaInfo, format: OutputFormat): String {
        val fmt = if (info.isAudioOnly) OutputFormat.M4A else format
        val dest = Saver.destination(getApplication(), info, fmt.mime, saveTarget)
        return OutputNaming.unique(OutputNaming.stem(info.name), fmt.ext) { dest.besideOriginal && it.equals(info.name, ignoreCase = true) }
    }

    fun destinationFor(info: MediaInfo, format: OutputFormat) =
        Saver.destination(getApplication(), info, (if (info.isAudioOnly) OutputFormat.M4A else format).mime, saveTarget)

    fun chooseSaveTarget(t: SaveTarget) {
        saveTarget = t
        prefs.edit { putString("saveTarget", t.encode()) }
    }

    /** Result of the system folder picker. */
    fun onFolderPicked(tree: Uri?) {
        if (tree == null) return
        runCatching { Saver.adoptFolder(getApplication(), tree) }
            .onSuccess { chooseSaveTarget(it) }
            .onFailure { message = "Couldn't use that folder. Try another one." }
    }

    // ------------------------------------------------------------------ batch

    fun openBatch() { screen = Screen.BATCH }

    fun closeBatch() {
        screen = Screen.HOME
        refreshRecent()
    }

    /** Reads each picked file (one at a time, to stay light) and adds the usable ones. */
    fun addToBatch(uris: List<Uri>) {
        val fresh = uris.distinct().filter { u -> batch.none { it.info.uri == u.toString() } }
        if (fresh.isEmpty()) return
        screen = Screen.BATCH
        batchAdding += fresh.size
        viewModelScope.launch {
            var failed = 0
            for (u in fresh) {
                val info = runCatching { MediaProbe.probe(getApplication(), u) }.getOrNull()
                batchAdding--
                if (info == null || (!info.hasVideo && !info.hasAudio) || info.durationMs <= 0) { failed++; continue }
                val item = BatchItem(nextId++, info)
                batch = batch + item
                if (info.hasVideo) loadBatchThumb(item)
            }
            if (failed > 0) message = if (failed == 1) "Couldn't read 1 file, so it was skipped" else "Couldn't read $failed files, so they were skipped"
        }
    }

    private var nextId = 1L

    private fun loadBatchThumb(item: BatchItem) {
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                Frames.frameAt(getApplication(), Uri.parse(item.info.uri), minOf(1_000, item.info.durationMs / 2), maxSide = 160)
            } ?: return@launch
            batch = batch.map { if (it.id == item.id) it.copy(thumb = bmp.asImageBitmap()) else it }
        }
    }

    fun removeFromBatch(id: Long) { batch = batch.filterNot { it.id == id } }

    fun clearBatch() { batch = emptyList() }

    fun updateBatchSettings(s: ExportSettings) {
        batchSettings = s
        prefs.edit { putString("codec", s.codec.name); putString("quality", s.quality.name); putInt("audioKbps", s.audioKbps) }
    }

    /** Per-file settings: audio-only files become M4A, and a size target never makes a file bigger. */
    fun batchSettingsFor(info: MediaInfo): ExportSettings {
        var s = batchSettings.copy(keepOriginalQuality = false)
        if (info.isAudioOnly) s = s.copy(format = OutputFormat.M4A)
        if (s.codec !in codecs) s = s.copy(codec = VideoCodec.H264)
        if (s.mode == CompressionMode.TARGET_SIZE && s.targetMb * 1_048_576 >= info.sizeBytes) s = s.copy(mode = CompressionMode.QUALITY)
        return s
    }

    fun batchPlan(info: MediaInfo) = Planner.plan(info, EditState(0, info.durationMs), batchSettingsFor(info))

    /** Predicted output names, numbered against the originals and each other. */
    fun batchNames(): List<String> {
        val items = batch
        val dests = items.map { Saver.destination(getApplication(), it.info, batchSettingsFor(it.info).format.mime, saveTarget) }
        return OutputNaming.planBatch(
            items.map { it.info.name },
            { batchSettingsFor(items[it].info).format.ext },
            { dests[it].folderKey },
            { key -> items.indices.filter { dests[it].folderKey == key && dests[it].besideOriginal }.mapTo(HashSet()) { items[it].info.name } },
        )
    }

    fun batchDestinations() = batch.map { Saver.destination(getApplication(), it.info, batchSettingsFor(it.info).format.mime, saveTarget) }

    fun startBatch() {
        val items = batch
        if (items.isEmpty()) return
        val names = batchNames()
        val requests = items.mapIndexed { i, it ->
            val s = batchSettingsFor(it.info)
            val edit = EditState(0, it.info.durationMs)
            ExportRequest(it.info, edit, s, Planner.plan(it.info, edit, s), names[i], saveTarget)
        }
        player.stop()
        ExportManager.start(getApplication(), requests, batch = true)
    }

    fun snapshot() {
        val info = media ?: return
        if (!info.hasVideo) return
        val pos = player.currentPosition
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                val bmp = Frames.frameAt(getApplication(), Uri.parse(info.uri), pos) ?: return@withContext false
                val stem = info.name.substringBeforeLast('.').take(60)
                runCatching { Library.saveBitmap(getApplication(), bmp, "${stem}_frame_${pos}.jpg") }.isSuccess
            }
            message = if (ok) "Frame saved to Pictures/VidForge" else "Couldn't grab this frame"
            refreshRecent()
        }
    }

    fun refreshRecent() {
        viewModelScope.launch { recent = Library.recent(getApplication()) }
    }

    fun delete(item: LibraryItem) {
        viewModelScope.launch {
            if (Library.delete(getApplication(), item.uri)) recent = recent - item
            else message = "Couldn't delete this file"
        }
    }

    fun dismissExport() {
        val st = ExportManager.state.value
        if (st is ExportState.BatchDone) {
            val ok = st.saved.mapTo(HashSet()) { it.sourceUri }
            batch = batch.filterNot { it.info.uri in ok }
        }
        ExportManager.dismiss()
        if (media != null && player.playbackState == Player.STATE_IDLE) {
            player.prepare()
            player.seekTo(edit.startMs)
        }
        refreshRecent()
    }

    override fun onCleared() {
        player.release()
        super.onCleared()
    }
}

data class BatchItem(val id: Long, val info: MediaInfo, val thumb: ImageBitmap? = null)
