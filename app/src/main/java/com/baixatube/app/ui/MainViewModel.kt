package com.baixatube.app.ui

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.baixatube.app.core.database.DownloadDao
import com.baixatube.app.core.database.DownloadEntity
import com.baixatube.app.core.database.DownloadMode
import com.baixatube.app.core.database.DownloadStatus
import com.baixatube.app.core.media.AudioCutMode
import com.baixatube.app.core.media.FFmpegAudioEditor
import com.baixatube.app.core.media.FFmpegVideoStickerEditor
import com.baixatube.app.core.media.MediaStoreHelper
import com.baixatube.app.core.media.StickerPackInfo
import com.baixatube.app.core.media.WhatsAppStickerPackManager
import com.baixatube.app.core.player.AudioPlayerController
import com.baixatube.app.core.player.PlayerState
import com.baixatube.app.feature.downloader.DownloadWorker
import com.baixatube.app.feature.extractor.ExtractorRepository
import com.baixatube.app.feature.extractor.MediaMetadata
import com.yausername.youtubedl_android.YoutubeDL
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class DownloadUiState(
    val urlInput: String = "",
    val clipboardSuggestion: String? = null,
    val isExtracting: Boolean = false,
    val preview: MediaMetadata? = null,
    val extractError: String? = null,
    val selectedMode: DownloadMode = DownloadMode.SIMULTANEOUS,
    val selectedQuality: Int = 720,
    val selectedBitrate: Int = 192,
    val isUpdatingEngine: Boolean = false,
    val engineMessage: String? = null,
    val connectedNetworks: Set<String> = emptySet(),
    val browserInitialUrl: String? = null,
    val browserUserAgent: String = ""
)

data class CutterUiState(
    val sourceTitle: String = "",
    val sourceFile: File? = null,
    val waveform: List<Float> = emptyList(),
    val isLoadingAudio: Boolean = false,
    val durationMs: Long = 0L,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val zoomLevel: Float = 1f,
    val viewStartMs: Long = 0L,
    val viewEndMs: Long = 0L,
    val loopSelection: Boolean = true,
    val cutMode: AudioCutMode = AudioCutMode.KEEP_SELECTION,
    val fadeIn: Boolean = false,
    val fadeOut: Boolean = false,
    val bitrateKbps: Int = 192,
    val outputName: String = "",
    val isProcessing: Boolean = false,
    val pendingCutFile: File? = null,
    val pendingCutName: String = "",
    val pendingCutDurationMs: Long = 0L,
    val pendingCutWaveform: List<Float> = emptyList(),
    val resultMessage: String? = null,
    val errorMessage: String? = null
)

data class StickerUiState(
    val sourceTitle: String = "",
    val sourceFile: File? = null,
    val frames: List<android.graphics.Bitmap> = emptyList(),
    val isLoadingVideo: Boolean = false,
    val durationMs: Long = 0L,
    val startMs: Long = 0L,
    val clipDurationMs: Long = 4000L,
    val zoomLevel: Float = 1f,
    val viewStartMs: Long = 0L,
    val viewEndMs: Long = 0L,
    val cropSquare: Boolean = true,
    val imageZoom: Float = 1f,
    val imageOffsetX: Float = 0f,
    val imageOffsetY: Float = 0f,
    val isGenerating: Boolean = false,
    val generatedStickerFile: File? = null,
    val stickerPackInfo: StickerPackInfo? = null,
    val errorMessage: String? = null
)

@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadDao: DownloadDao,
    private val workManager: WorkManager,
    private val extractorRepository: ExtractorRepository,
    private val ffmpegAudioEditor: FFmpegAudioEditor,
    private val ffmpegVideoStickerEditor: FFmpegVideoStickerEditor,
    private val whatsAppStickerPackManager: WhatsAppStickerPackManager,
    private val mediaStoreHelper: MediaStoreHelper,
    val playerController: AudioPlayerController
) : ViewModel() {

    val downloads: StateFlow<List<DownloadEntity>> = downloadDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playerState: StateFlow<PlayerState> = playerController.state

    private val _downloadUi = MutableStateFlow(
        DownloadUiState(
            connectedNetworks = extractorRepository.getConnectedNetworks(),
            browserUserAgent = extractorRepository.getBrowserUserAgent()
        )
    )
    val downloadUi: StateFlow<DownloadUiState> = _downloadUi.asStateFlow()

    private val _cutterUi = MutableStateFlow(CutterUiState())
    val cutterUi: StateFlow<CutterUiState> = _cutterUi.asStateFlow()

    private val _stickerUi = MutableStateFlow(StickerUiState())
    val stickerUi: StateFlow<StickerUiState> = _stickerUi.asStateFlow()

    private var lastSeenClipboardUrl: String? = null
    private var autoAnalyzeJob: kotlinx.coroutines.Job? = null
    private val urlRegex = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)

    fun setUrlInput(url: String) {
        _downloadUi.update {
            it.copy(
                urlInput = url,
                extractError = null,
                preview = if (url.trim() == it.preview?.url) it.preview else null
            )
        }
        autoAnalyzeJob?.cancel()
        val clean = url.trim()
        if (urlRegex.matches(clean) && clean != _downloadUi.value.preview?.url) {
            autoAnalyzeJob = viewModelScope.launch {
                kotlinx.coroutines.delay(400L)
                analyzeUrl(clean)
            }
        }
    }

    fun onClipboardUrlDetected(url: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return
        val state = _downloadUi.value
        if (cleanUrl == lastSeenClipboardUrl ||
            cleanUrl == state.urlInput.trim() ||
            cleanUrl == state.preview?.url
        ) {
            return
        }
        lastSeenClipboardUrl = cleanUrl
        _downloadUi.update { it.copy(clipboardSuggestion = cleanUrl) }
    }

    fun acceptClipboardSuggestion() {
        val url = _downloadUi.value.clipboardSuggestion ?: return
        _downloadUi.update {
            it.copy(
                urlInput = url,
                clipboardSuggestion = null,
                extractError = null
            )
        }
        analyzeUrl(url)
    }

    fun dismissClipboardSuggestion() {
        _downloadUi.update { it.copy(clipboardSuggestion = null) }
    }

    fun setMode(mode: DownloadMode) {
        _downloadUi.update { it.copy(selectedMode = mode) }
    }

    fun setQuality(quality: Int) {
        _downloadUi.update { it.copy(selectedQuality = quality) }
    }

    fun setBitrate(bitrate: Int) {
        _downloadUi.update { it.copy(selectedBitrate = bitrate) }
    }

    fun analyzeUrl(urlOverride: String? = null) {
        val url = (urlOverride ?: _downloadUi.value.urlInput).trim()
        if (url.isBlank()) {
            _downloadUi.update { it.copy(extractError = "Cole um link de vídeo para analisar.") }
            return
        }
        viewModelScope.launch {
            _downloadUi.update { it.copy(isExtracting = true, extractError = null, preview = null) }
            extractorRepository.fetchMediaInfo(url)
                .onSuccess { meta ->
                    val bestMatch = meta.availableQualities.firstOrNull { it <= 720 }
                        ?: meta.availableQualities.firstOrNull()
                        ?: 720
                    _downloadUi.update {
                        it.copy(
                            isExtracting = false,
                            preview = meta,
                            selectedQuality = bestMatch
                        )
                    }
                }
                .onFailure { err ->
                    _downloadUi.update {
                        it.copy(
                            isExtracting = false,
                            extractError = err.message ?: "Não foi possível analisar este link."
                        )
                    }
                }
        }
    }

    fun startDownload() {
        val state = _downloadUi.value
        val url = state.preview?.url ?: state.urlInput.trim()
        if (url.isBlank()) {
            _downloadUi.update { it.copy(extractError = "Informe um link válido.") }
            return
        }

        val title = state.preview?.title ?: "Baixando mídia..."
        val author = state.preview?.author ?: ""
        val thumb = state.preview?.thumbnailUrl ?: ""
        val duration = state.preview?.durationSeconds ?: 0L

        viewModelScope.launch {
            val taskId = downloadDao.insert(
                DownloadEntity(
                    title = title,
                    author = author,
                    sourceUrl = url,
                    thumbnailUrl = thumb,
                    mode = state.selectedMode,
                    status = DownloadStatus.QUEUED,
                    durationSeconds = duration
                )
            )

            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(
                    workDataOf(
                        DownloadWorker.KEY_TASK_ID to taskId,
                        DownloadWorker.KEY_URL to url,
                        DownloadWorker.KEY_MODE to state.selectedMode.name,
                        DownloadWorker.KEY_MAX_HEIGHT to state.selectedQuality,
                        DownloadWorker.KEY_MP3_BITRATE to state.selectedBitrate,
                        DownloadWorker.KEY_TITLE to title,
                        DownloadWorker.KEY_AUTHOR to author,
                        DownloadWorker.KEY_THUMB to thumb,
                        DownloadWorker.KEY_DURATION to duration
                    )
                )
                .build()

            workManager.enqueueUniqueWork(
                "download_$taskId",
                ExistingWorkPolicy.REPLACE,
                request
            )

            _downloadUi.update { it.copy(urlInput = "", preview = null, extractError = null) }
        }
    }

    fun updateExtractorEngine() {
        viewModelScope.launch {
            _downloadUi.update { it.copy(isUpdatingEngine = true, engineMessage = null) }
            val result = extractorRepository.updateExtractor()
            _downloadUi.update {
                it.copy(
                    isUpdatingEngine = false,
                    engineMessage = result.getOrElse { e -> "Erro ao atualizar: ${e.message}" }
                )
            }
        }
    }

    fun clearEngineMessage() {
        _downloadUi.update { it.copy(engineMessage = null) }
    }

    fun openInAppBrowser(targetUrl: String? = null) {
        val url = targetUrl?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
            ?: _downloadUi.value.urlInput.trim().takeIf { it.startsWith("http", ignoreCase = true) }
            ?: "https://www.instagram.com/"
        _downloadUi.update { it.copy(browserInitialUrl = url) }
    }

    fun closeInAppBrowser() {
        val networks = extractorRepository.syncBrowserCookies()
        _downloadUi.update {
            it.copy(
                browserInitialUrl = null,
                connectedNetworks = networks
            )
        }
    }

    fun syncBrowserCookies() {
        val networks = extractorRepository.syncBrowserCookies()
        _downloadUi.update { it.copy(connectedNetworks = networks) }
    }

    fun clearBrowserSessions() {
        extractorRepository.clearBrowserSessions()
        _downloadUi.update { it.copy(connectedNetworks = emptySet()) }
    }

    fun extractFromBrowserPage(pageUrl: String) {
        val networks = extractorRepository.syncBrowserCookies()
        _downloadUi.update {
            it.copy(
                browserInitialUrl = null,
                connectedNetworks = networks,
                urlInput = pageUrl,
                extractError = null
            )
        }
        analyzeUrl(pageUrl)
    }

    fun startDirectCapturedDownload(
        pageUrl: String,
        mediaUrl: String,
        title: String,
        thumbnailUrl: String
    ) {
        val networks = extractorRepository.syncBrowserCookies()
        val state = _downloadUi.value
        val cleanTitle = title.ifBlank { "Vídeo do Navegador" }

        viewModelScope.launch {
            val taskId = downloadDao.insert(
                DownloadEntity(
                    title = cleanTitle,
                    author = "Navegador BaixaTube",
                    sourceUrl = pageUrl,
                    thumbnailUrl = thumbnailUrl,
                    mode = state.selectedMode,
                    status = DownloadStatus.QUEUED,
                    durationSeconds = 0L
                )
            )

            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(
                    workDataOf(
                        DownloadWorker.KEY_TASK_ID to taskId,
                        DownloadWorker.KEY_URL to pageUrl,
                        DownloadWorker.KEY_MODE to state.selectedMode.name,
                        DownloadWorker.KEY_MAX_HEIGHT to state.selectedQuality,
                        DownloadWorker.KEY_MP3_BITRATE to state.selectedBitrate,
                        DownloadWorker.KEY_TITLE to cleanTitle,
                        DownloadWorker.KEY_AUTHOR to "Navegador BaixaTube",
                        DownloadWorker.KEY_THUMB to thumbnailUrl,
                        DownloadWorker.KEY_DURATION to 0L,
                        DownloadWorker.KEY_DIRECT_MEDIA_URL to mediaUrl,
                        DownloadWorker.KEY_REFERER_URL to pageUrl
                    )
                )
                .build()

            workManager.enqueueUniqueWork(
                "download_$taskId",
                ExistingWorkPolicy.REPLACE,
                request
            )

            _downloadUi.update {
                it.copy(
                    browserInitialUrl = null,
                    connectedNetworks = networks,
                    urlInput = "",
                    preview = null,
                    extractError = null
                )
            }
        }
    }

    fun cancelDownload(item: DownloadEntity) {
        workManager.cancelUniqueWork("download_${item.id}")
        runCatching { YoutubeDL.getInstance().destroyProcessById("task_${item.id}") }
        viewModelScope.launch {
            downloadDao.updateProgress(
                id = item.id,
                status = DownloadStatus.CANCELLED,
                progress = 0,
                error = null
            )
        }
    }

    fun deleteDownload(item: DownloadEntity) {
        val isTerminal = item.status == DownloadStatus.COMPLETED ||
            item.status == DownloadStatus.FAILED ||
            item.status == DownloadStatus.CANCELLED
        if (!isTerminal) {
            workManager.cancelUniqueWork("download_${item.id}")
            runCatching { YoutubeDL.getInstance().destroyProcessById("task_${item.id}") }
        }
        if (item.audioPath != null && playerController.state.value.currentUri?.contains(item.audioPath) == true) {
            playerController.stop()
        }
        viewModelScope.launch {
            mediaStoreHelper.deleteMediaFile(item.videoPath, isVideo = true)
            mediaStoreHelper.deleteMediaFile(item.audioPath, isVideo = false)
            downloadDao.delete(item)
        }
    }

    fun onAppStop() {
        playerController.pauseIfPlaying()
    }

    override fun onCleared() {
        super.onCleared()
        playerController.release()
    }

    fun playAudio(pathOrUri: String, title: String) {
        val uri = if (pathOrUri.startsWith("content://")) {
            pathOrUri.toUri()
        } else {
            Uri.fromFile(File(pathOrUri))
        }
        playerController.loadAndPlay(uri, title)
    }

    // --- MP3 Cutter Actions ---

    fun loadAudioForCutter(pathOrUri: String, title: String) {
        val uri = if (pathOrUri.startsWith("content://")) {
            pathOrUri.toUri()
        } else {
            Uri.fromFile(File(pathOrUri))
        }
        loadUriForCutter(uri, title)
    }

    fun loadUriForCutter(uri: Uri, displayName: String = "audio") {
        viewModelScope.launch {
            _cutterUi.update {
                it.copy(
                    isLoadingAudio = true,
                    resultMessage = null,
                    errorMessage = null
                )
            }
            try {
                val cachedFile = if (uri.scheme == "file" && uri.path != null) {
                    File(uri.path!!)
                } else {
                    mediaStoreHelper.copyUriToCache(uri, "cut_src")
                }

                val cleanTitle = displayName.substringBeforeLast(".")
                    .ifBlank { "faixa_editada" }

                playerController.loadOnly(Uri.fromFile(cachedFile), cleanTitle)
                val waveform = ffmpegAudioEditor.extractWaveform(cachedFile, sampleBars = 240)

                // Wait briefly if ExoPlayer hasn't populated duration yet
                var dur = playerController.state.value.durationMs
                var retries = 0
                while (dur <= 0L && retries < 25) {
                    kotlinx.coroutines.delay(80L)
                    dur = playerController.state.value.durationMs
                    retries++
                }
                val safeDur = dur.coerceAtLeast(1000L)

                _cutterUi.value.pendingCutFile?.delete()
                _cutterUi.update {
                    it.copy(
                        sourceTitle = cleanTitle,
                        sourceFile = cachedFile,
                        waveform = waveform,
                        isLoadingAudio = false,
                        durationMs = safeDur,
                        startMs = 0L,
                        endMs = safeDur,
                        zoomLevel = 1f,
                        viewStartMs = 0L,
                        viewEndMs = safeDur,
                        pendingCutFile = null,
                        pendingCutName = "",
                        pendingCutDurationMs = 0L,
                        pendingCutWaveform = emptyList(),
                        outputName = "${cleanTitle}_corte"
                    )
                }
                if (_cutterUi.value.loopSelection) {
                    playerController.setLoopRange(0L to safeDur)
                }
            } catch (e: Exception) {
                _cutterUi.update {
                    it.copy(
                        isLoadingAudio = false,
                        errorMessage = e.message ?: "Erro ao carregar áudio para edição."
                    )
                }
            }
        }
    }

    fun updateCutRange(startMs: Long, endMs: Long) {
        val dur = _cutterUi.value.durationMs.coerceAtLeast(1000L)
        val clampedStart = startMs.coerceIn(0L, (dur - 500L).coerceAtLeast(0L))
        val clampedEnd = endMs.coerceIn((clampedStart + 500L).coerceAtMost(dur), dur)
        _cutterUi.update { it.copy(startMs = clampedStart, endMs = clampedEnd) }
        if (_cutterUi.value.loopSelection) {
            playerController.setLoopRange(clampedStart to clampedEnd)
        }
    }

    fun toggleLoopSelection() {
        val next = !_cutterUi.value.loopSelection
        _cutterUi.update { it.copy(loopSelection = next) }
        if (next) {
            playerController.setLoopRange(_cutterUi.value.startMs to _cutterUi.value.endMs)
        } else {
            playerController.setLoopRange(null)
        }
    }

    fun setCutMode(mode: AudioCutMode) {
        _cutterUi.update { it.copy(cutMode = mode) }
    }

    fun toggleFadeIn() {
        _cutterUi.update { it.copy(fadeIn = !it.fadeIn) }
    }

    fun toggleFadeOut() {
        _cutterUi.update { it.copy(fadeOut = !it.fadeOut) }
    }

    fun setCutterBitrate(bitrate: Int) {
        _cutterUi.update { it.copy(bitrateKbps = bitrate) }
    }

    fun setOutputName(name: String) {
        _cutterUi.update { it.copy(outputName = name) }
    }

    fun zoomIn() {
        val state = _cutterUi.value
        val nextZoom = (state.zoomLevel * 2f).coerceAtMost(16f)
        if (nextZoom == state.zoomLevel) return
        applyZoomWindow(nextZoom)
    }

    fun zoomOut() {
        val state = _cutterUi.value
        val nextZoom = (state.zoomLevel / 2f).coerceAtLeast(1f)
        if (nextZoom == state.zoomLevel) return
        applyZoomWindow(nextZoom)
    }

    fun panViewWindow(direction: Int) {
        val state = _cutterUi.value
        val span = (state.viewEndMs - state.viewStartMs).coerceAtLeast(500L)
        val step = (span * 0.35f).toLong() * direction
        panWindowByMs(step)
    }

    fun panWindowByMs(deltaMs: Long) {
        val state = _cutterUi.value
        val dur = state.durationMs.coerceAtLeast(1000L)
        val span = (state.viewEndMs - state.viewStartMs).coerceAtLeast(500L)
        if (span >= dur) return
        val newStart = (state.viewStartMs + deltaMs).coerceIn(0L, (dur - span).coerceAtLeast(0L))
        val newEnd = (newStart + span).coerceAtMost(dur)
        _cutterUi.update { it.copy(viewStartMs = newStart, viewEndMs = newEnd) }
    }

    fun setZoomScale(targetZoom: Float, focusRatio: Float = 0.5f) {
        val state = _cutterUi.value
        val dur = state.durationMs.coerceAtLeast(1000L)
        val clampedZoom = targetZoom.coerceIn(1f, 16f)
        if (clampedZoom <= 1.02f) {
            _cutterUi.update { it.copy(zoomLevel = 1f, viewStartMs = 0L, viewEndMs = dur) }
            return
        }
        val oldSpan = (state.viewEndMs - state.viewStartMs).coerceAtLeast(500L)
        val clampedFocus = focusRatio.coerceIn(0f, 1f)
        val focusTimeMs = state.viewStartMs + (oldSpan * clampedFocus).toLong()
        val newSpan = (dur / clampedZoom).toLong().coerceAtLeast(1000L)
        val newStart = (focusTimeMs - (newSpan * clampedFocus).toLong())
            .coerceIn(0L, (dur - newSpan).coerceAtLeast(0L))
        val newEnd = (newStart + newSpan).coerceAtMost(dur)
        _cutterUi.update { it.copy(zoomLevel = clampedZoom, viewStartMs = newStart, viewEndMs = newEnd) }
    }

    private fun applyZoomWindow(nextZoom: Float) {
        val state = _cutterUi.value
        val dur = state.durationMs.coerceAtLeast(1000L)
        if (nextZoom <= 1f) {
            _cutterUi.update { it.copy(zoomLevel = 1f, viewStartMs = 0L, viewEndMs = dur) }
            return
        }
        val newSpan = (dur / nextZoom).toLong().coerceAtLeast(1000L)
        val center = (state.startMs + state.endMs) / 2L
        val newStart = (center - newSpan / 2L).coerceIn(0L, (dur - newSpan).coerceAtLeast(0L))
        val newEnd = (newStart + newSpan).coerceAtMost(dur)
        _cutterUi.update { it.copy(zoomLevel = nextZoom, viewStartMs = newStart, viewEndMs = newEnd) }
    }

    fun executeAudioCut() {
        val state = _cutterUi.value
        val src = state.sourceFile ?: return
        viewModelScope.launch {
            _cutterUi.update { it.copy(isProcessing = true, resultMessage = null, errorMessage = null) }
            val outName = mediaStoreHelper.sanitizeFileName(state.outputName.ifBlank { "${state.sourceTitle}_corte" })
            val tempOut = File(mediaStoreHelper.getWorkingDir(), "preview_${System.currentTimeMillis()}_$outName.mp3")

            ffmpegAudioEditor.cutAudio(
                inputFile = src,
                outputFile = tempOut,
                startMs = state.startMs,
                endMs = state.endMs,
                totalDurationMs = state.durationMs,
                mode = state.cutMode,
                bitrateKbps = state.bitrateKbps,
                fadeInMs = if (state.fadeIn) 1200L else 0L,
                fadeOutMs = if (state.fadeOut) 1500L else 0L
            ).onSuccess { cutFile ->
                val cutWave = ffmpegAudioEditor.extractWaveform(cutFile, sampleBars = 72)
                playerController.loadAndPlay(Uri.fromFile(cutFile), outName)
                var cutDur = playerController.state.value.durationMs
                var retries = 0
                while (cutDur <= 0L && retries < 20) {
                    kotlinx.coroutines.delay(80L)
                    cutDur = playerController.state.value.durationMs
                    retries++
                }
                val fallbackDur = if (state.cutMode == AudioCutMode.KEEP_SELECTION) {
                    (state.endMs - state.startMs).coerceAtLeast(200L)
                } else {
                    (state.durationMs - (state.endMs - state.startMs)).coerceAtLeast(200L)
                }

                _cutterUi.value.pendingCutFile?.delete()
                _cutterUi.update {
                    it.copy(
                        isProcessing = false,
                        pendingCutFile = cutFile,
                        pendingCutName = outName,
                        pendingCutDurationMs = cutDur.takeIf { d -> d > 0L } ?: fallbackDur,
                        pendingCutWaveform = cutWave
                    )
                }
            }.onFailure { err ->
                tempOut.delete()
                _cutterUi.update {
                    it.copy(
                        isProcessing = false,
                        errorMessage = err.message ?: "Erro ao cortar o áudio."
                    )
                }
            }
        }
    }

    fun approveAndSaveCut() {
        val state = _cutterUi.value
        val cutFile = state.pendingCutFile ?: return
        val outName = state.pendingCutName.ifBlank { "corte_${System.currentTimeMillis()}" }
        viewModelScope.launch {
            _cutterUi.update { it.copy(isProcessing = true, errorMessage = null) }
            runCatching {
                val savedPath = mediaStoreHelper.saveAudioToPublic(cutFile, outName, "BaixaTube/Cuts")
                cutFile.delete()
                downloadDao.insert(
                    DownloadEntity(
                        title = outName,
                        author = "Editado no BaixaTube",
                        mode = DownloadMode.AUDIO_CUT,
                        status = DownloadStatus.COMPLETED,
                        progress = 100,
                        audioPath = savedPath,
                        durationSeconds = (state.pendingCutDurationMs / 1000L).coerceAtLeast(1L)
                    )
                )
            }.onSuccess {
                state.sourceFile?.let { src ->
                    playerController.loadOnly(Uri.fromFile(src), state.sourceTitle)
                    if (state.loopSelection) {
                        playerController.setLoopRange(state.startMs to state.endMs)
                    }
                }
                _cutterUi.update {
                    it.copy(
                        isProcessing = false,
                        pendingCutFile = null,
                        pendingCutName = "",
                        pendingCutDurationMs = 0L,
                        pendingCutWaveform = emptyList(),
                        resultMessage = "Áudio aprovado e salvo em Music/BaixaTube/Cuts/$outName.mp3"
                    )
                }
            }.onFailure { err ->
                _cutterUi.update {
                    it.copy(
                        isProcessing = false,
                        errorMessage = err.message ?: "Erro ao salvar o áudio aprovado."
                    )
                }
            }
        }
    }

    fun discardPendingCut() {
        val state = _cutterUi.value
        state.pendingCutFile?.delete()
        state.sourceFile?.let { src ->
            playerController.loadOnly(Uri.fromFile(src), state.sourceTitle)
            if (state.loopSelection) {
                playerController.setLoopRange(state.startMs to state.endMs)
            }
        }
        _cutterUi.update {
            it.copy(
                pendingCutFile = null,
                pendingCutName = "",
                pendingCutDurationMs = 0L,
                pendingCutWaveform = emptyList()
            )
        }
    }

    // --- Video Sticker Editor Actions ---

    fun loadVideoForSticker(pathOrUri: String, title: String) {
        val uri = if (pathOrUri.startsWith("content://")) {
            pathOrUri.toUri()
        } else {
            Uri.fromFile(File(pathOrUri))
        }
        loadVideoUriForSticker(uri, title)
    }

    fun loadVideoUriForSticker(uri: Uri, displayName: String = "video") {
        viewModelScope.launch {
            _stickerUi.update {
                it.copy(
                    isLoadingVideo = true,
                    generatedStickerFile = null,
                    errorMessage = null
                )
            }
            try {
                val cachedFile = if (uri.scheme == "file" && uri.path != null) {
                    File(uri.path!!)
                } else {
                    mediaStoreHelper.copyUriToCache(uri, "sticker_src")
                }
                val cleanTitle = displayName.substringBeforeLast(".").ifBlank { "figurinha" }
                val (durationMs, frames) = ffmpegVideoStickerEditor.extractTimelineFrames(cachedFile, frameCount = 16)
                val initialClip = 4000L.coerceAtMost(durationMs)
                _stickerUi.update {
                    it.copy(
                        sourceTitle = cleanTitle,
                        sourceFile = cachedFile,
                        frames = frames,
                        isLoadingVideo = false,
                        durationMs = durationMs,
                        startMs = 0L,
                        clipDurationMs = initialClip,
                        zoomLevel = 1f,
                        viewStartMs = 0L,
                        viewEndMs = durationMs,
                        imageZoom = 1f,
                        imageOffsetX = 0f,
                        imageOffsetY = 0f
                    )
                }
            } catch (e: Exception) {
                _stickerUi.update {
                    it.copy(
                        isLoadingVideo = false,
                        errorMessage = e.message ?: "Erro ao carregar vídeo para figurinha."
                    )
                }
            }
        }
    }

    fun updateStickerStart(startMs: Long) {
        val state = _stickerUi.value
        val maxStart = (state.durationMs - state.clipDurationMs).coerceAtLeast(0L)
        _stickerUi.update {
            it.copy(
                startMs = startMs.coerceIn(0L, maxStart),
                generatedStickerFile = null
            )
        }
    }

    fun setStickerClipDuration(clipMs: Long) {
        val state = _stickerUi.value
        val safeClip = clipMs.coerceIn(1000L, 4000L).coerceAtMost(state.durationMs.coerceAtLeast(1000L))
        val maxStart = (state.durationMs - safeClip).coerceAtLeast(0L)
        _stickerUi.update {
            it.copy(
                clipDurationMs = safeClip,
                startMs = it.startMs.coerceIn(0L, maxStart),
                generatedStickerFile = null
            )
        }
    }

    fun setStickerZoomScale(targetZoom: Float, focusRatio: Float = 0.5f) {
        val state = _stickerUi.value
        val dur = state.durationMs.coerceAtLeast(1000L)
        val clampedZoom = targetZoom.coerceIn(1f, 16f)
        if (clampedZoom <= 1.02f) {
            _stickerUi.update { it.copy(zoomLevel = 1f, viewStartMs = 0L, viewEndMs = dur) }
            return
        }
        val oldSpan = (state.viewEndMs - state.viewStartMs).coerceAtLeast(1000L)
        val clampedFocus = focusRatio.coerceIn(0f, 1f)
        val focusTime = state.viewStartMs + (oldSpan * clampedFocus).toLong()
        val newSpan = (dur / clampedZoom).toLong().coerceAtLeast(1000L)
        val newStart = (focusTime - (newSpan * clampedFocus).toLong())
            .coerceIn(0L, (dur - newSpan).coerceAtLeast(0L))
        val newEnd = (newStart + newSpan).coerceAtMost(dur)
        _stickerUi.update { it.copy(zoomLevel = clampedZoom, viewStartMs = newStart, viewEndMs = newEnd) }
    }

    fun panStickerViewWindow(deltaMs: Long) {
        val state = _stickerUi.value
        val dur = state.durationMs.coerceAtLeast(1000L)
        val span = (state.viewEndMs - state.viewStartMs).coerceAtLeast(1000L)
        if (span >= dur) return
        val newStart = (state.viewStartMs + deltaMs).coerceIn(0L, (dur - span).coerceAtLeast(0L))
        val newEnd = (newStart + span).coerceAtMost(dur)
        _stickerUi.update { it.copy(viewStartMs = newStart, viewEndMs = newEnd) }
    }

    fun toggleStickerCropSquare() {
        _stickerUi.update {
            it.copy(
                cropSquare = !it.cropSquare,
                imageZoom = 1f,
                imageOffsetX = 0f,
                imageOffsetY = 0f,
                generatedStickerFile = null
            )
        }
    }

    fun updateStickerImageTransform(zoom: Float, offsetX: Float, offsetY: Float) {
        val clampedZoom = zoom.coerceIn(1f, 4f)
        val resetOffset = clampedZoom <= 1.01f
        _stickerUi.update {
            it.copy(
                imageZoom = if (resetOffset) 1f else clampedZoom,
                imageOffsetX = if (resetOffset) 0f else offsetX.coerceIn(-1f, 1f),
                imageOffsetY = if (resetOffset) 0f else offsetY.coerceIn(-1f, 1f),
                generatedStickerFile = null
            )
        }
    }

    fun resetStickerImageTransform() {
        _stickerUi.update {
            it.copy(
                imageZoom = 1f,
                imageOffsetX = 0f,
                imageOffsetY = 0f,
                generatedStickerFile = null
            )
        }
    }

    fun generateSticker() {
        val state = _stickerUi.value
        val src = state.sourceFile ?: return
        viewModelScope.launch {
            _stickerUi.update {
                it.copy(
                    isGenerating = true,
                    errorMessage = null,
                    generatedStickerFile = null,
                    stickerPackInfo = null
                )
            }
            val safeName = mediaStoreHelper.sanitizeFileName(state.sourceTitle)
            val stamp = System.currentTimeMillis()
            val outFile = File(
                mediaStoreHelper.getWorkingDir(),
                "sticker_${safeName}_$stamp.webp"
            )
            val trayTempFile = File(
                mediaStoreHelper.getWorkingDir(),
                "tray_$stamp.png"
            )
            ffmpegVideoStickerEditor.createAnimatedWebpSticker(
                inputFile = src,
                outputFile = outFile,
                startMs = state.startMs,
                durationMs = state.clipDurationMs,
                cropSquare = state.cropSquare,
                imageZoom = state.imageZoom,
                imageOffsetX = state.imageOffsetX,
                imageOffsetY = state.imageOffsetY
            ).onSuccess { createdWebp ->
                val trayFile = ffmpegVideoStickerEditor.createTrayIcon(
                    inputFile = src,
                    startMs = state.startMs,
                    outputPng = trayTempFile
                ).getOrNull()
                val packInfo = runCatching {
                    whatsAppStickerPackManager.addStickerToPack(createdWebp, trayFile)
                }.getOrNull()
                runCatching { trayTempFile.delete() }
                _stickerUi.update {
                    it.copy(
                        isGenerating = false,
                        generatedStickerFile = createdWebp,
                        stickerPackInfo = packInfo
                    )
                }
            }.onFailure { err ->
                outFile.delete()
                trayTempFile.delete()
                _stickerUi.update {
                    it.copy(
                        isGenerating = false,
                        errorMessage = err.message ?: "Erro ao gerar figurinha."
                    )
                }
            }
        }
    }
}
