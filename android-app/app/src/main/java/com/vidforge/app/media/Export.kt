package com.vidforge.app.media

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.EncoderUtil
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.vidforge.app.CrashLog
import com.vidforge.app.MainActivity
import com.vidforge.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ExportRequest(
    val info: MediaInfo,
    val edit: EditState,
    val settings: ExportSettings,
    val plan: ExportPlan,
    val outputName: String,
)

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val name: String, val progress: Float, val etaSec: Long?, val stage: String) : ExportState
    data class Done(
        val uri: Uri, val name: String, val mime: String, val inBytes: Long, val outBytes: Long,
        val elapsedMs: Long, val width: Int, val height: Int, val durationMs: Long,
    ) : ExportState
    data class Failed(val message: String) : ExportState
    data object Cancelled : ExportState
}

/** App-wide export state, shared by the UI and the foreground service. */
object ExportManager {
    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state.asStateFlow()

    @Volatile internal var pending: ExportRequest? = null
    @Volatile internal var cancelHook: (() -> Unit)? = null

    fun start(context: Context, request: ExportRequest) {
        if (_state.value is ExportState.Running) return
        pending = request
        _state.value = ExportState.Running(request.outputName, 0f, null, "Preparing")
        // A plain start is allowed because the user just tapped a button in the visible app. The
        // service then promotes itself to the foreground. Unlike startForegroundService(), a
        // refused promotion can't make Android kill the app; the export just carries on.
        try {
            context.startService(Intent(context, ExportService::class.java))
        } catch (t: Throwable) {
            pending = null
            CrashLog.record(context, "Starting export service", t)
            _state.value = ExportState.Failed("Couldn't start the export (${t.javaClass.simpleName}). Please try again.")
        }
    }

    fun cancel() { cancelHook?.invoke() }

    fun dismiss() { if (_state.value !is ExportState.Running) _state.value = ExportState.Idle }

    internal fun set(s: ExportState) { _state.value = s }
}

@OptIn(markerClass = [UnstableApi::class])
object Codecs {
    @Volatile private var cached: Set<VideoCodec>? = null

    /** Encoders this phone actually has (H.264 always, HEVC on nearly all, AV1 on newer chips). */
    fun available(): Set<VideoCodec> = cached ?: runCatching {
        VideoCodec.entries.filter { EncoderUtil.getSupportedEncoders(it.mime).isNotEmpty() }.toSet()
    }.getOrDefault(setOf(VideoCodec.H264)).ifEmpty { setOf(VideoCodec.H264) }.also { cached = it }
}

class ExportFailure(message: String, cause: Throwable? = null) : Exception(message, cause)

@OptIn(markerClass = [UnstableApi::class])
object Media3Exporter {

    private fun friendly(e: ExportException): String = when (e.errorCode) {
        ExportException.ERROR_CODE_DECODER_INIT_FAILED, ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
            "This phone can't decode this video's format."
        ExportException.ERROR_CODE_ENCODER_INIT_FAILED, ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED ->
            "This phone's encoder doesn't support these settings. Try H.264 or a lower resolution."
        ExportException.ERROR_CODE_IO_FILE_NOT_FOUND, ExportException.ERROR_CODE_IO_NO_PERMISSION ->
            "The source file is no longer available. Please pick it again."
        ExportException.ERROR_CODE_MUXING_FAILED -> "Couldn't write the output file."
        else -> e.message ?: "Export failed (${e.errorCodeName})"
    }

    private fun buildEffects(req: ExportRequest): Effects {
        val e = req.edit
        val video = ArrayList<Effect>()
        val audio = ArrayList<AudioProcessor>()
        if (!e.crop.isFull) {
            val n = e.crop.clamped().toNdc()
            video += Crop(n[0], n[1], n[2], n[3])
        }
        if (e.rotation != 0 || e.flipH || e.flipV) {
            // Media3 rotates counter-clockwise; our UI rotates clockwise.
            video += ScaleAndRotateTransformation.Builder()
                .setScale(if (e.flipH) -1f else 1f, if (e.flipV) -1f else 1f)
                .setRotationDegrees(-e.rotation.toFloat())
                .build()
        }
        if (req.plan.needsScale && req.plan.width > 0) {
            video += Presentation.createForWidthAndHeight(req.plan.width, req.plan.height, Presentation.LAYOUT_SCALE_TO_FIT)
        }
        val srcFps = req.info.fps
        if (req.settings.fps > 0 && srcFps > 0 && req.settings.fps < srcFps - 0.5f) {
            video += FrameDropEffect.createDefaultFrameDropEffect(req.settings.fps.toFloat())
        }
        if (e.speed != 1f) {
            val speed = e.speed
            val provider = object : SpeedProvider {
                override fun getSpeed(timeUs: Long) = speed
                override fun getNextSpeedChangeTimeUs(timeUs: Long) = C.TIME_UNSET
            }
            val pair = Effects.createExperimentalSpeedChangingEffect(provider)
            audio += pair.first
            video += pair.second
        }
        if (e.volume != 1f && !e.removeAudio) {
            audio += ChannelMixingAudioProcessor().apply {
                for (n in 1..8) {
                    val m = FloatArray(n * n) { i -> if (i / n == i % n) e.volume else 0f }
                    putChannelMixingMatrix(ChannelMixingMatrix(n, n, m))
                }
            }
        }
        return Effects(audio, video)
    }

    /** Must be called on the main thread. */
    suspend fun run(context: Context, req: ExportRequest, out: File, onProgress: (Float) -> Unit): ExportResult {
        val s = req.settings
        val e = req.edit
        val audioOnly = s.format == OutputFormat.M4A || req.info.isAudioOnly
        val clip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(e.startMs)
            .apply { if (e.endMs in 1 until req.info.durationMs) setEndPositionMs(e.endMs) }
            .build()
        val item = MediaItem.Builder().setUri(Uri.parse(req.info.uri)).setClippingConfiguration(clip).build()

        val fast = s.keepOriginalQuality && !audioOnly
        val edited = EditedMediaItem.Builder(item)
            .setRemoveAudio(e.removeAudio && !audioOnly)
            .setRemoveVideo(audioOnly)
            .apply { if (!fast) setEffects(buildEffects(req)) }
            .build()

        val done = CompletableDeferred<ExportResult>()
        val builder = Transformer.Builder(context)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    done.complete(exportResult)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    done.completeExceptionally(ExportFailure(friendly(exportException), exportException))
                }
            })
        if (fast) {
            // Copies the original streams; only the frames around the cut points are re-encoded.
            builder.experimentalSetTrimOptimizationEnabled(true)
        } else {
            val enc = DefaultEncoderFactory.Builder(context)
                .setEnableFallback(true)
                .setRequestedAudioEncoderSettings(
                    AudioEncoderSettings.Builder().setBitrate(max(32_000, req.plan.audioBitrate)).build()
                )
            if (!audioOnly) {
                enc.setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(req.plan.videoBitrate).build())
                builder.setVideoMimeType(s.codec.mime)
            }
            builder.setAudioMimeType(MimeTypes.AUDIO_AAC).setEncoderFactory(enc.build())
        }
        val transformer = builder.build()
        transformer.start(edited, out.absolutePath)

        return try {
            coroutineScope {
                val holder = ProgressHolder()
                val poller = launch {
                    while (isActive) {
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress(holder.progress / 100f)
                        }
                        delay(250)
                    }
                }
                try { done.await() } finally { poller.cancel() }
            }
        } catch (c: CancellationException) {
            transformer.cancel()
            throw c
        }
    }
}

object GifExporter {
    suspend fun run(context: Context, req: ExportRequest, out: File, onProgress: (Float) -> Unit) =
        withContext(Dispatchers.Default) {
            val e = req.edit
            val s = req.settings
            val info = req.info
            val outW = req.plan.width
            val outH = req.plan.height
            val frames = max(1, (e.outputDurationMs / 1000f * s.gifFps).roundToInt()).coerceAtMost(900)
            val delayCs = max(2, (100f / s.gifFps).roundToInt())
            // Size the decoded frame so the cropped area is at least as big as the GIF.
            val preW = if (e.rotation % 180 == 0) outW else outH
            val preH = if (e.rotation % 180 == 0) outH else outW
            val c = e.crop.clamped()
            val scale = min(1f, max(preW / (info.width * c.w), preH / (info.height * c.h)) * 1.05f)
            val reqW = max(2, (info.width * scale).roundToInt())
            val reqH = max(2, (info.height * scale).roundToInt())
            val mmr = MediaMetadataRetriever()
            val px = IntArray(outW * outH)
            var last: Bitmap? = null
            try {
                mmr.setDataSource(context, Uri.parse(info.uri))
                out.outputStream().buffered(1 shl 16).use { os ->
                    val enc = GifEncoder(os, outW, outH, delayCs)
                    for (i in 0 until frames) {
                        ensureActive()
                        val t = e.startMs + (i * 1000f / s.gifFps * e.speed).toLong()
                        val src = mmr.getScaledFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST, reqW, reqH)
                        val frame = if (src != null) transform(src, c, e, outW, outH).also { src.recycle() } else last
                        if (frame != null) {
                            if (last !== frame) last?.recycle()
                            frame.getPixels(px, 0, outW, 0, 0, outW, outH)
                            enc.addFrame(px)
                            last = frame
                        }
                        onProgress((i + 1f) / frames)
                    }
                    enc.finish()
                }
            } finally {
                last?.recycle()
                runCatching { mmr.release() }
            }
        }

    private fun transform(src: Bitmap, c: CropRect, e: EditState, outW: Int, outH: Int): Bitmap {
        val x = (c.x * src.width).roundToInt().coerceIn(0, src.width - 1)
        val y = (c.y * src.height).roundToInt().coerceIn(0, src.height - 1)
        val w = (c.w * src.width).roundToInt().coerceIn(1, src.width - x)
        val h = (c.h * src.height).roundToInt().coerceIn(1, src.height - y)
        val m = Matrix().apply {
            postScale(if (e.flipH) -1f else 1f, if (e.flipV) -1f else 1f)
            postRotate(e.rotation.toFloat())
        }
        val t = Bitmap.createBitmap(src, x, y, w, h, m, true)
        val scaled = Bitmap.createScaledBitmap(t, outW, outH, true)
        if (scaled !== t) t.recycle()
        return scaled
    }
}

/** Foreground service that owns the running export so it keeps going in the background. */
class ExportService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var lastNotify = 0L
    @Volatile private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            job?.cancel()
            return START_NOT_STICKY
        }
        if (job?.isActive == true) return START_NOT_STICKY
        val req = ExportManager.pending
        if (req == null) { stopSelf(startId); return START_NOT_STICKY }
        goForeground(req.outputName)
        runCatching { acquireWakeLock() }
        job = scope.launch { runExport(req) }
        ExportManager.cancelHook = { job?.cancel() }
        return START_NOT_STICKY
    }

    /** Shows the progress notification. If the system refuses (OEM limits, quotas), export anyway. */
    private fun goForeground(name: String) {
        try {
            createChannel()
            val type = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            // Called directly: ServiceCompat (androidx.core 1.17) masks the type to the Android 14 set,
            // which turns mediaProcessing into "none" and Android 15+ rejects that.
            startForeground(NOTIF_ID, notification(name, 0, true), type)
            foreground = true
        } catch (t: Throwable) {
            foreground = false
            CrashLog.record(this, "Promoting export to foreground (export continued)", t)
        }
    }

    /** Android 15+: media processing may run 6 h per day. Stop cleanly instead of being killed. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        ExportManager.set(ExportState.Failed("Android paused long exports for today. Try again later or export a shorter clip."))
        job?.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun runExport(req: ExportRequest) {
        val fmt = req.settings.format.takeUnless { req.info.isAudioOnly } ?: OutputFormat.M4A
        val tmp = File(cacheDir, "export_${System.currentTimeMillis()}.${fmt.ext}")
        val t0 = SystemClock.elapsedRealtime()
        val progress: (Float) -> Unit = { p ->
            val el = (SystemClock.elapsedRealtime() - t0) / 1000f
            val eta = if (p > 0.03f) ((el / p) - el).toLong().coerceAtLeast(0) else null
            ExportManager.set(ExportState.Running(req.outputName, p.coerceIn(0f, 1f), eta, "Exporting"))
            val now = SystemClock.elapsedRealtime()
            if (foreground && now - lastNotify > 1000) {
                lastNotify = now
                runCatching {
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIF_ID, notification(req.outputName, (p * 100).toInt(), false))
                }
            }
        }
        try {
            var width = req.plan.width
            var height = req.plan.height
            when (fmt) {
                OutputFormat.GIF -> GifExporter.run(this, req, tmp, progress)
                else -> {
                    val r = Media3Exporter.run(this, req.copy(settings = req.settings.copy(format = fmt)), tmp, progress)
                    if (r.width > 0) { width = r.width; height = r.height }
                }
            }
            ExportManager.set(ExportState.Running(req.outputName, 1f, 0, "Saving"))
            val uri = Library.save(this, tmp, req.outputName, fmt.mime)
            ExportManager.set(
                ExportState.Done(
                    uri = uri, name = req.outputName, mime = fmt.mime, inBytes = req.info.sizeBytes,
                    outBytes = tmp.length(), elapsedMs = SystemClock.elapsedRealtime() - t0,
                    width = width, height = height, durationMs = req.plan.durationMs,
                )
            )
        } catch (c: CancellationException) {
            ExportManager.set(ExportState.Cancelled)
        } catch (t: Throwable) {
            CrashLog.record(this, "Export failed", t)
            ExportManager.set(ExportState.Failed(t.message ?: "Export failed (${t.javaClass.simpleName})"))
        } finally {
            tmp.delete()
            ExportManager.cancelHook = null
            ExportManager.pending = null
            releaseWakeLock()
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
            foreground = false
            stopSelf()
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireWakeLock() {
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VidForge:export")
            .apply { setReferenceCounted(false); acquire(4 * 60 * 60 * 1000L) }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.export_channel), NotificationManager.IMPORTANCE_LOW)
                    .apply { setShowBadge(false) }
            )
        }
    }

    private fun notification(name: String, pct: Int, indeterminate: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, ExportService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (indeterminate) "Preparing export…" else "Exporting · $pct%")
            .setContentText(name)
            .setProgress(100, pct, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, "Cancel", cancel)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "exports"
        private const val NOTIF_ID = 42
        private const val ACTION_CANCEL = "com.vidforge.app.CANCEL"
    }
}
