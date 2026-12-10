package com.vidforge.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidforge.app.media.ExportManager
import com.vidforge.app.media.ExportState
import com.vidforge.app.media.Library
import com.vidforge.app.media.Planner
import com.vidforge.app.ui.batch.BatchScreen
import com.vidforge.app.ui.batch.BatchUi
import com.vidforge.app.ui.editor.EditorScreen
import com.vidforge.app.ui.export.ExportOverlay
import com.vidforge.app.ui.export.ExportSheetContent
import com.vidforge.app.ui.home.HomeScreen
import com.vidforge.app.ui.theme.VidForgeTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)
        setContent { VidForgeTheme { App(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND_MULTIPLE) {
            val uris = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            if (!uris.isNullOrEmpty() && ExportManager.state.value !is ExportState.Running) vm.addToBatch(uris)
            return
        }
        val uri: Uri? = when (intent?.action) {
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }
        if (uri != null && ExportManager.state.value !is ExportState.Running) vm.open(uri, null)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(vm: AppViewModel) {
    val context = LocalContext.current
    val exportState by vm.exportState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.open(uri) else vm.pendingAction = null
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.open(uri) else vm.pendingAction = null
    }
    val pickManyFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> vm.addToBatch(uris) }
    val pickManyMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris -> vm.addToBatch(uris) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree -> vm.onFolderPicked(tree) }
    // Android 13+ hides the export progress notification (with its Cancel button) unless the user
    // allows notifications. Ask once, when the first export starts; the export runs either way.
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val askNotifications = {
        val prefs = context.getSharedPreferences("settings", 0)
        if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("askedNotifications", false) &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            prefs.edit().putBoolean("askedNotifications", true).apply()
            runCatching { notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }
    val chooseFolder = { runCatching { pickFolder.launch(null) }.onFailure { vm.message = "No folder picker on this phone" }; Unit }

    LaunchedEffect(vm.message) {
        vm.message?.let { snackbar.showSnackbar(it); vm.message = null }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { if (vm.screen == Screen.EDITOR) vm.player.pause() }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(
            targetState = vm.screen,
            transitionSpec = {
                if (targetState == Screen.EDITOR) {
                    (slideInHorizontally(tween(320)) { it / 5 } + fadeIn(tween(260))) togetherWith fadeOut(tween(180))
                } else {
                    fadeIn(tween(260)) togetherWith (slideOutHorizontally(tween(300)) { it / 5 } + fadeOut(tween(200)))
                }
            },
            label = "screen",
        ) { screen ->
            when (screen) {
                Screen.HOME -> HomeScreen(
                    recent = vm.recent,
                    // The Files picker tells us the video's folder, so the output can be saved next to it.
                    // The gallery picker doesn't, so it's the secondary option.
                    onPickVideo = { action ->
                        vm.pendingAction = action
                        runCatching { pickFile.launch(arrayOf("video/*", "audio/*")) }
                            .onFailure { pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
                    },
                    onBrowseFiles = { vm.pendingAction = null; pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                    onOpen = { Library.open(context, it.uri, it.mime) },
                    onShare = { Library.share(context, it.uri, it.mime) },
                    onDelete = { vm.delete(it) },
                    loadThumb = { Library.thumbnail(context, it) },
                    onBatch = { vm.openBatch() },
                )
                Screen.EDITOR -> EditorRoute(vm, chooseFolder, askNotifications)
                Screen.BATCH -> BatchRoute(
                    vm,
                    onAddFiles = { pickManyFiles.launch(arrayOf("video/*", "audio/*")) },
                    onAddFromGallery = { pickManyMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                    onChooseFolder = chooseFolder,
                    beforeStart = askNotifications,
                )
            }
        }

        if (vm.loading) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }

        AnimatedVisibility(
            visible = exportState !is ExportState.Idle && exportState !is ExportState.Cancelled,
            enter = fadeIn(tween(220)) + scaleIn(tween(260), initialScale = 0.96f),
            exit = fadeOut(tween(200)),
        ) {
            KeepScreenOn(exportState is ExportState.Running)
            ExportOverlay(
                state = exportState,
                onCancel = { ExportManager.cancel() },
                onOpen = { uri, mime -> Library.open(context, uri, mime) },
                onShare = { uri, mime -> Library.share(context, uri, mime) },
                onBackToEditor = { vm.dismissExport() },
                onHome = { vm.dismissExport(); vm.close() },
            )
        }
        LaunchedEffect(exportState) {
            if (exportState is ExportState.Cancelled) {
                vm.message = "Export cancelled"
                vm.dismissExport()
            }
        }
        CrashReportDialog()
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorRoute(vm: AppViewModel, onChooseFolder: () -> Unit, beforeStart: () -> Unit = {}) {
    val info = vm.media ?: return
    val player = vm.player
    val position = remember { mutableLongStateOf(0L) }
    // Poll the playhead: every frame while playing, gently while paused.
    LaunchedEffect(player) {
        while (true) {
            if (vm.isPlaying) withFrameMillis { } else delay(90)
            val p = player.currentPosition
            position.longValue = p
            vm.onTick(p)
        }
    }
    BackHandler { if (vm.showExportSheet) vm.showExportSheet = false else vm.close() }

    EditorScreen(
        info = info,
        edit = vm.edit,
        tool = vm.tool,
        strip = vm.strip,
        player = player,
        isPlaying = vm.isPlaying,
        position = { position.longValue },
        onBack = { vm.close() },
        onExport = { vm.showExportSheet = true },
        onSnapshot = { vm.snapshot() },
        onTool = { vm.tool = it },
        onEdit = { vm.updateEdit(it) },
        onPlayPause = { vm.togglePlay() },
        onSeek = { ms, precise -> vm.seek(ms, precise); position.longValue = ms },
    )

    if (vm.showExportSheet) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { vm.showExportSheet = false },
            sheetState = sheet,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            val plan = Planner.plan(info, vm.edit, vm.settings.let { if (info.isAudioOnly) it.copy(format = com.vidforge.app.media.OutputFormat.M4A) else it })
            ExportSheetContent(
                info = info,
                edit = vm.edit,
                settings = vm.settings,
                plan = plan,
                codecs = vm.codecs,
                onSettings = { vm.updateSettings(it) },
                onStart = { beforeStart(); vm.startExport() },
                saveTarget = vm.saveTarget,
                destination = vm.destinationFor(info, vm.settings.format),
                plannedName = vm.plannedName(info, vm.settings.format),
                onSaveTarget = { vm.chooseSaveTarget(it) },
                onChooseFolder = onChooseFolder,
            )
        }
    }
}

@Composable
private fun BatchRoute(vm: AppViewModel, onAddFiles: () -> Unit, onAddFromGallery: () -> Unit, onChooseFolder: () -> Unit, beforeStart: () -> Unit = {}) {
    BackHandler { vm.closeBatch() }
    val items = vm.batch
    // Recomputed only when the list, settings or destination change.
    val ui = remember(items, vm.batchSettings, vm.saveTarget, vm.batchAdding, vm.codecs) {
        BatchUi(
            items = items,
            names = vm.batchNames(),
            destinations = vm.batchDestinations(),
            plans = items.map { vm.batchPlan(it.info) },
            adding = vm.batchAdding,
            settings = vm.batchSettings,
            codecs = vm.codecs,
            target = vm.saveTarget,
        )
    }
    BatchScreen(
        ui = ui,
        onBack = { vm.closeBatch() },
        onAddFiles = onAddFiles,
        onAddFromGallery = onAddFromGallery,
        onRemove = { vm.removeFromBatch(it) },
        onClear = { vm.clearBatch() },
        onSettings = { vm.updateBatchSettings(it) },
        onTarget = { vm.chooseSaveTarget(it) },
        onChooseFolder = onChooseFolder,
        onStart = { beforeStart(); vm.startBatch() },
    )
}

@Composable
private fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}

/** Shown once after a crash: the details stay on the phone unless the user copies them. */
@Composable
private fun CrashReportDialog() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var report by remember { mutableStateOf(CrashLog.pending(context)) }
    val text = report ?: return
    val close = { CrashLog.clear(context); report = null }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("VidForge closed unexpectedly") },
        text = {
            androidx.compose.foundation.layout.Column {
                Text("Sorry about that. If you report it, copy these details. They're saved only on this phone.")
                androidx.compose.foundation.layout.Spacer(Modifier.padding(6.dp))
                SelectionContainer {
                    Text(
                        text,
                        fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp,
                        modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { clipboard.setText(AnnotatedString(text)); close() }) { Text("Copy details") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Dismiss") } },
    )
}
