package com.baixatube.app

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baixatube.app.ui.MainViewModel
import com.baixatube.app.ui.screens.CutterScreen
import com.baixatube.app.ui.screens.DownloadScreen
import com.baixatube.app.ui.screens.LibraryScreen
import com.baixatube.app.ui.screens.StickerScreen
import com.baixatube.app.ui.theme.BaixaTubeTheme
import dagger.hilt.android.AndroidEntryPoint

private enum class AppTab(val label: String) {
    DOWNLOAD("Baixar"),
    CUTTER("Cortar MP3"),
    STICKER("Figurinhas"),
    LIBRARY("Biblioteca")
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestAppPermissions()
        handleIncomingIntent(intent)

        setContent {
            BaixaTubeTheme {
                var selectedTab by remember { mutableStateOf(AppTab.DOWNLOAD) }
                val downloadUi by viewModel.downloadUi.collectAsStateWithLifecycle()
                val cutterUi by viewModel.cutterUi.collectAsStateWithLifecycle()
                val stickerUi by viewModel.stickerUi.collectAsStateWithLifecycle()
                val downloads by viewModel.downloads.collectAsStateWithLifecycle()
                val playerState by viewModel.playerState.collectAsStateWithLifecycle()

                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = selectedTab == AppTab.DOWNLOAD,
                                onClick = { selectedTab = AppTab.DOWNLOAD },
                                icon = { Icon(Icons.Default.Download, contentDescription = null) },
                                label = { Text(AppTab.DOWNLOAD.label) }
                            )
                            NavigationBarItem(
                                selected = selectedTab == AppTab.CUTTER,
                                onClick = { selectedTab = AppTab.CUTTER },
                                icon = { Icon(Icons.Default.ContentCut, contentDescription = null) },
                                label = { Text(AppTab.CUTTER.label) }
                            )
                            NavigationBarItem(
                                selected = selectedTab == AppTab.STICKER,
                                onClick = { selectedTab = AppTab.STICKER },
                                icon = { Icon(Icons.Default.AutoAwesome, contentDescription = null) },
                                label = { Text(AppTab.STICKER.label) }
                            )
                            NavigationBarItem(
                                selected = selectedTab == AppTab.LIBRARY,
                                onClick = { selectedTab = AppTab.LIBRARY },
                                icon = { Icon(Icons.Default.LibraryMusic, contentDescription = null) },
                                label = { Text(AppTab.LIBRARY.label) }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (selectedTab) {
                            AppTab.DOWNLOAD -> DownloadScreen(
                                uiState = downloadUi,
                                downloads = downloads,
                                onUrlChange = viewModel::setUrlInput,
                                onAnalyze = { viewModel.analyzeUrl() },
                                onModeSelect = viewModel::setMode,
                                onQualitySelect = viewModel::setQuality,
                                onBitrateSelect = viewModel::setBitrate,
                                onStartDownload = viewModel::startDownload,
                                onCancelDownload = viewModel::cancelDownload,
                                onAcceptClipboard = viewModel::acceptClipboardSuggestion,
                                onDismissClipboard = viewModel::dismissClipboardSuggestion,
                                onOpenCutter = { path, title ->
                                    viewModel.loadAudioForCutter(path, title)
                                    selectedTab = AppTab.CUTTER
                                },
                                onOpenInAppBrowser = viewModel::openInAppBrowser,
                                onCloseInAppBrowser = viewModel::closeInAppBrowser,
                                onSyncBrowserCookies = viewModel::syncBrowserCookies,
                                onDownloadSniffedMedia = { media ->
                                    viewModel.startDirectCapturedDownload(
                                        pageUrl = media.pageUrl,
                                        mediaUrl = media.mediaUrl,
                                        title = media.title,
                                        thumbnailUrl = media.thumbnailUrl
                                    )
                                },
                                onExtractFromBrowserPage = viewModel::extractFromBrowserPage,
                                onClearBrowserSessions = viewModel::clearBrowserSessions
                            )

                            AppTab.CUTTER -> CutterScreen(
                                uiState = cutterUi,
                                playerState = playerState,
                                onPickFile = viewModel::loadUriForCutter,
                                onRangeChange = viewModel::updateCutRange,
                                onZoomIn = viewModel::zoomIn,
                                onZoomOut = viewModel::zoomOut,
                                onZoomScaleChange = viewModel::setZoomScale,
                                onPanWindow = viewModel::panViewWindow,
                                onPanByMs = viewModel::panWindowByMs,
                                onTogglePlay = viewModel.playerController::togglePlayPause,
                                onSeek = viewModel.playerController::seekTo,
                                onToggleLoop = viewModel::toggleLoopSelection,
                                onCutModeChange = viewModel::setCutMode,
                                onToggleFadeIn = viewModel::toggleFadeIn,
                                onToggleFadeOut = viewModel::toggleFadeOut,
                                onBitrateChange = viewModel::setCutterBitrate,
                                onOutputNameChange = viewModel::setOutputName,
                                onExecuteCut = viewModel::executeAudioCut,
                                onApproveCut = viewModel::approveAndSaveCut,
                                onDiscardCut = viewModel::discardPendingCut
                            )

                            AppTab.STICKER -> StickerScreen(
                                uiState = stickerUi,
                                onPickVideo = viewModel::loadVideoUriForSticker,
                                onStartChange = viewModel::updateStickerStart,
                                onClipDurationChange = viewModel::setStickerClipDuration,
                                onZoomScaleChange = viewModel::setStickerZoomScale,
                                onPanWindow = viewModel::panStickerViewWindow,
                                onToggleCropSquare = viewModel::toggleStickerCropSquare,
                                onImageTransformChange = viewModel::updateStickerImageTransform,
                                onResetImageTransform = viewModel::resetStickerImageTransform,
                                onGenerateSticker = viewModel::generateSticker
                            )

                            AppTab.LIBRARY -> LibraryScreen(
                                downloads = downloads,
                                playerState = playerState,
                                isUpdatingEngine = downloadUi.isUpdatingEngine,
                                engineMessage = downloadUi.engineMessage,
                                onPlayAudio = viewModel::playAudio,
                                onTogglePlayPause = viewModel.playerController::togglePlayPause,
                                onStopPlayer = viewModel.playerController::stop,
                                onOpenCutter = { path, title ->
                                    viewModel.loadAudioForCutter(path, title)
                                    selectedTab = AppTab.CUTTER
                                },
                                onOpenSticker = { path, title ->
                                    viewModel.loadVideoForSticker(path, title)
                                    selectedTab = AppTab.STICKER
                                },
                                onDelete = viewModel::deleteDownload,
                                onUpdateEngine = viewModel::updateExtractorEngine,
                                onDismissEngineMessage = viewModel::clearEngineMessage
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            checkClipboardForUrl()
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel.onAppStop()
    }

    private fun checkClipboardForUrl() {
        runCatching {
            val clipboard = getSystemService(ClipboardManager::class.java) ?: return
            val clip = clipboard.primaryClip ?: return
            if (clip.itemCount <= 0) return
            val text = clip.getItemAt(0).coerceToText(this)?.toString() ?: return
            val url = Regex("https?://\\S+").find(text)?.value ?: return
            viewModel.onClipboardUrlDetected(url)
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            val urlRegex = Regex("https?://\\S+")
            val url = urlRegex.find(sharedText)?.value ?: sharedText
            viewModel.setUrlInput(url)
            viewModel.analyzeUrl(url)
        }
    }

    private fun requestAppPermissions() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms += Manifest.permission.POST_NOTIFICATIONS
            perms += Manifest.permission.READ_MEDIA_AUDIO
            perms += Manifest.permission.READ_MEDIA_VIDEO
        } else {
            perms += Manifest.permission.READ_EXTERNAL_STORAGE
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                perms += Manifest.permission.WRITE_EXTERNAL_STORAGE
            }
        }
        permissionLauncher.launch(perms.toTypedArray())
    }
}
