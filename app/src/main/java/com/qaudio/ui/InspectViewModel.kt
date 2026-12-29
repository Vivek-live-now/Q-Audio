package com.qaudio.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qaudio.audio.DiffAudioPlayer
import com.qaudio.audio.LiveAudioEngine
import com.qaudio.audio.LiveScopeSnapshot
import com.qaudio.audio.NullListenMode
import com.qaudio.nativebridge.ForensicVerdict
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.nativebridge.NativeAudioEngine
import com.qaudio.nativebridge.NativeNullTestResult
import com.qaudio.nativebridge.NativeWaveWindow
import com.qaudio.ui.components.SpectrogramPalette
import com.qaudio.ui.export.FolderReportStore
import com.qaudio.ui.export.SavedFolderReport
import com.qaudio.ui.export.SavedReportMeta
import com.qaudio.ui.export.SpectrogramExporter
import com.qaudio.ui.theme.AlbumPaletteExtractor
import com.qaudio.ui.theme.DynamicLabTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface InspectUiState {
    data object Idle : InspectUiState
    data class Loading(
        val fileName: String,
        val queueIndex: Int = 0,
        val queueTotal: Int = 1
    ) : InspectUiState
    data class Success(
        val fileName: String,
        val result: NativeAnalysisResult,
        val albumArt: ImageBitmap? = null,
        val trackTitle: String? = null,
        val trackArtist: String? = null,
        val trackAlbum: String? = null,
        val dynamicTheme: DynamicLabTheme = DynamicLabTheme(),
        val queueIndex: Int = 0,
        val queueTotal: Int = 1
    ) : InspectUiState
    data class Error(val message: String) : InspectUiState
}

sealed interface NullTestUiState {
    data object Idle : NullTestUiState
    data class Loading(val fileNameA: String, val fileNameB: String) : NullTestUiState
    data class Success(
        val fileNameA: String,
        val fileNameB: String,
        val result: NativeNullTestResult,
        val channelMode: Int = 0,
        val resultA: NativeAnalysisResult? = null,
        val resultB: NativeAnalysisResult? = null
    ) : NullTestUiState
    data class Error(val message: String) : NullTestUiState
}

data class BatchScanItem(
    val uri: Uri,
    val fileName: String,
    val verdict: ForensicVerdict,
    val codecName: String,
    val sampleRate: Int,
    val effectiveBits: Int,
    val containerBits: Int,
    val detectedCutoffHz: Float,
    val fileSizeBytes: Long,
    val integratedLufs: Float,
    val drScore: Int,
    val truePeakDbtp: Float,
    val clippedSamples: Int,
    val relativePath: String = "",
    val strictOverSamples: Int = 0,
    val intersampleOvers: Int = 0,
    val loudnessRangeLu: Float = 0f,
    val durationSeconds: Double = 0.0,
    val bitRate: Long = 0L,
    val isLosslessCodec: Boolean = false,
    val explanation: String = ""
)

data class SkippedScanItem(
    val uri: String,
    val fileName: String,
    val relativePath: String = "",
    val reason: String
)

sealed interface BatchScanUiState {
    data object Idle : BatchScanUiState
    data class Scanning(
        val folderName: String,
        val currentIndex: Int,
        val totalCount: Int,
        val currentFile: String,
        val items: List<BatchScanItem>,
        val skippedItems: List<SkippedScanItem> = emptyList(),
        val isDiscovering: Boolean = false,
        val discoveredCount: Int = 0,
        val isPaused: Boolean = false,
        val elapsedMs: Long = 0L,
        val avgMsPerTrack: Long = 0L,
        val reportId: String = "",
        val folderTreeUri: String = ""
    ) : BatchScanUiState
    data class Complete(
        val folderName: String,
        val items: List<BatchScanItem>,
        val skippedItems: List<SkippedScanItem> = emptyList(),
        val reportId: String = "",
        val savedAtMs: Long = 0L,
        val isPartial: Boolean = false,
        val folderTreeUri: String = ""
    ) : BatchScanUiState
    data class Error(val message: String) : BatchScanUiState
}

data class LabSettings(
    val fftSize: Int = 8192,
    val windowType: Int = 0, // 0 = Hann, 1 = Blackman-Harris
    val channelMode: Int = 0, // 0 = Mono (L+R), 1 = Ch 1 (Left), 2 = Ch 2 (Right)
    val dbFloor: Float = -120f,
    val palette: SpectrogramPalette = SpectrogramPalette.STANDARD_BLUE,
    val adaptiveTheme: Boolean = true,
    val liveFps: Int = 60
)

private data class TrackTagInfo(
    val albumArt: ImageBitmap? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null
)

class InspectViewModel : ViewModel() {
    private val _uiState = MutableStateFlow<InspectUiState>(InspectUiState.Idle)
    val uiState: StateFlow<InspectUiState> = _uiState.asStateFlow()

    private val _settings = MutableStateFlow(LabSettings())
    val settings: StateFlow<LabSettings> = _settings.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _playbackProgress = MutableStateFlow(0f)
    val playbackProgress: StateFlow<Float> = _playbackProgress.asStateFlow()

    private val _waveScopeState = MutableStateFlow<WaveScopeUiState>(WaveScopeUiState.Idle)
    val waveScopeState: StateFlow<WaveScopeUiState> = _waveScopeState.asStateFlow()
    private var waveScopeJob: Job? = null

    private val _nullTestState = MutableStateFlow<NullTestUiState>(NullTestUiState.Idle)
    val nullTestState: StateFlow<NullTestUiState> = _nullTestState.asStateFlow()

    private val _batchScanState = MutableStateFlow<BatchScanUiState>(BatchScanUiState.Idle)
    val batchScanState: StateFlow<BatchScanUiState> = _batchScanState.asStateFlow()

    private val _batchDialogVisible = MutableStateFlow(false)
    val batchDialogVisible: StateFlow<Boolean> = _batchDialogVisible.asStateFlow()

    private val _batchShowReports = MutableStateFlow(false)
    val batchShowReports: StateFlow<Boolean> = _batchShowReports.asStateFlow()

    private val _savedReports = MutableStateFlow<List<SavedReportMeta>>(emptyList())
    val savedReports: StateFlow<List<SavedReportMeta>> = _savedReports.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val diffPlayer = DiffAudioPlayer(viewModelScope)
    private val liveEngine = LiveAudioEngine(viewModelScope)
    val liveSnapshot: StateFlow<LiveScopeSnapshot?> = liveEngine.liveSnapshot
    private var usingLiveEngine: Boolean = false
    private var liveBridgeJob: Job? = null
    val diffIsPlaying: StateFlow<Boolean> = diffPlayer.isPlaying
    val diffProgress: StateFlow<Float> = diffPlayer.progress
    val diffBoostDb: StateFlow<Float> = diffPlayer.boostDb
    val diffListenMode: StateFlow<NullListenMode> = diffPlayer.listenMode
    val diffGainMatch: StateFlow<Boolean> = diffPlayer.gainMatchEnabled
    val diffPolarityInverted: StateFlow<Boolean> = diffPlayer.polarityInverted
    val diffLoopEnabled: StateFlow<Boolean> = diffPlayer.loopEnabled
    val diffLoopStart: StateFlow<Float> = diffPlayer.loopStart
    val diffLoopEnd: StateFlow<Float> = diffPlayer.loopEnd
    val abxActive: StateFlow<Boolean> = diffPlayer.abxActive
    val abxCorrect: StateFlow<Int> = diffPlayer.abxCorrect
    val abxAttempts: StateFlow<Int> = diffPlayer.abxAttempts
    val abxFeedback: StateFlow<String?> = diffPlayer.abxLastFeedback

    private var queueUris: List<Uri> = emptyList()
    private var queueIndex: Int = 0
    private var lastUri: Uri? = null
    private var lastNullUriA: Uri? = null
    private var lastNullUriB: Uri? = null
    private var lastNullChannelMode: Int = 0
    private var cachedNullResultA: NativeAnalysisResult? = null
    private var cachedNullResultB: NativeAnalysisResult? = null
    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null
    private var seekFallbackJob: Job? = null
    private var seekToken: Long = 0L
    @Volatile private var isSeeking: Boolean = false
    private var resumeAfterSeek: Boolean = false
    private var batchJob: Job? = null
    @Volatile private var batchScanGen: Long = 0L
    @Volatile private var batchPaused: Boolean = false
    @Volatile private var batchItemsSnapshot: List<BatchScanItem> = emptyList()
    @Volatile private var batchSkippedSnapshot: List<SkippedScanItem> = emptyList()
    @Volatile private var batchActiveFolder: String = ""
    @Volatile private var batchActiveReportId: String = ""
    @Volatile private var batchActiveTreeUri: String = ""
    @Volatile private var batchTotalDiscovered: Int = 0

    fun analyzeUris(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        queueUris = uris
        queueIndex = 0
        analyzeUriInternal(context, uris[0])
    }

    fun nextTrack(context: Context) {
        if (queueUris.size <= 1) return
        queueIndex = (queueIndex + 1) % queueUris.size
        analyzeUriInternal(context, queueUris[queueIndex])
    }

    fun previousTrack(context: Context) {
        if (queueUris.size <= 1) return
        queueIndex = if (queueIndex > 0) queueIndex - 1 else queueUris.lastIndex
        analyzeUriInternal(context, queueUris[queueIndex])
    }

    private fun analyzeUriInternal(context: Context, uri: Uri) {
        stopPlayback()
        _waveScopeState.value = WaveScopeUiState.Idle
        waveScopeJob?.cancel()
        lastUri = uri
        val appCtx = context.applicationContext
        val fileName = resolveFileName(appCtx, uri)
        val idx = queueIndex
        val total = queueUris.size.coerceAtLeast(1)
        _uiState.value = InspectUiState.Loading(fileName, idx, total)

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val pfd = appCtx.contentResolver.openFileDescriptor(uri, "r")
                if (pfd == null) {
                    _uiState.value = InspectUiState.Error("Unable to open selected audio file.")
                    return@launch
                }
                val current = _settings.value
                val res = pfd.use { descriptor ->
                    NativeAudioEngine.analyzeFd(
                        fd = descriptor.fd,
                        fftSize = current.fftSize,
                        windowType = current.windowType,
                        channelMode = current.channelMode
                    )
                }
                if (res.error.isNotBlank()) {
                    _uiState.value = InspectUiState.Error(res.error)
                } else {
                    val tags = extractTagInfo(appCtx, uri)
                    val dynTheme = AlbumPaletteExtractor.extract(tags.albumArt)
                    _uiState.value = InspectUiState.Success(
                        fileName = fileName,
                        result = res,
                        albumArt = tags.albumArt,
                        trackTitle = tags.title,
                        trackArtist = tags.artist,
                        trackAlbum = tags.album,
                        dynamicTheme = dynTheme,
                        queueIndex = idx,
                        queueTotal = total
                    )
                }
            } catch (t: Throwable) {
                _uiState.value = InspectUiState.Error(t.message ?: "Unexpected analysis error.")
            }
        }
    }

    private fun seekPlayerToMs(player: MediaPlayer, targetMs: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            player.seekTo(targetMs.toLong(), MediaPlayer.SEEK_CLOSEST)
        } else {
            player.seekTo(targetMs)
        }
    }

    private fun scheduleSeekFallback(player: MediaPlayer, token: Long) {
        seekFallbackJob?.cancel()
        seekFallbackJob = viewModelScope.launch {
            delay(750L)
            if (isSeeking && seekToken == token && mediaPlayer === player) {
                isSeeking = false
                if (resumeAfterSeek) {
                    resumeAfterSeek = false
                    try {
                        if (!player.isPlaying) {
                            player.start()
                        }
                        _isPlaying.value = true
                        startProgressLoop()
                    } catch (_: Throwable) {
                        _isPlaying.value = false
                    }
                }
            }
        }
    }

    private fun ensurePlayer(context: Context): MediaPlayer? {
        mediaPlayer?.let { return it }
        val uri = lastUri ?: return null
        return try {
            MediaPlayer().apply {
                setDataSource(context.applicationContext, uri)
                prepare()
                setOnSeekCompleteListener { mp ->
                    if (mediaPlayer !== mp) return@setOnSeekCompleteListener
                    seekFallbackJob?.cancel()
                    seekFallbackJob = null
                    isSeeking = false
                    val dur = mp.duration
                    if (dur > 0) {
                        _playbackProgress.value = (mp.currentPosition.toFloat() / dur).coerceIn(0f, 1f)
                    }
                    if (resumeAfterSeek) {
                        resumeAfterSeek = false
                        if (!mp.isPlaying) {
                            mp.start()
                        }
                        _isPlaying.value = true
                        startProgressLoop()
                    }
                }
                setOnCompletionListener {
                    seekFallbackJob?.cancel()
                    seekFallbackJob = null
                    isSeeking = false
                    resumeAfterSeek = false
                    _isPlaying.value = false
                    _playbackProgress.value = 0f
                    progressJob?.cancel()
                }
                mediaPlayer = this
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun ensureLiveEngine(context: Context): Boolean {
        val uri = lastUri ?: return false
        liveEngine.targetFps = _settings.value.liveFps
        if (usingLiveEngine && liveEngine.isReady()) return true
        val ok = liveEngine.load(context, uri)
        if (ok) {
            usingLiveEngine = true
            mediaPlayer?.release()
            mediaPlayer = null
            liveBridgeJob?.cancel()
            liveBridgeJob = viewModelScope.launch {
                launch {
                    liveEngine.isPlaying.collect { playing ->
                        if (usingLiveEngine) _isPlaying.value = playing
                    }
                }
                launch {
                    liveEngine.progress.collect { prog ->
                        if (usingLiveEngine) _playbackProgress.value = prog
                    }
                }
            }
        }
        return ok
    }

    fun togglePlayPause(context: Context) {
        if (ensureLiveEngine(context)) {
            liveEngine.togglePlayPause()
            return
        }
        val player = ensurePlayer(context) ?: return
        if (player.isPlaying || resumeAfterSeek) {
            seekFallbackJob?.cancel()
            seekFallbackJob = null
            isSeeking = false
            resumeAfterSeek = false
            if (player.isPlaying) {
                player.pause()
            }
            _isPlaying.value = false
            progressJob?.cancel()
        } else {
            val dur = player.duration
            val targetMs = if (dur > 0) (_playbackProgress.value * dur).toInt() else 0
            if (targetMs > 0 && kotlin.math.abs(player.currentPosition - targetMs) > 200) {
                isSeeking = true
                resumeAfterSeek = true
                val token = ++seekToken
                seekPlayerToMs(player, targetMs)
                scheduleSeekFallback(player, token)
            } else {
                player.start()
                _isPlaying.value = true
                startProgressLoop()
            }
        }
    }

    fun stopAudioPlayback() {
        if (usingLiveEngine) {
            liveEngine.stop()
            _isPlaying.value = false
            _playbackProgress.value = 0f
            return
        }
        seekFallbackJob?.cancel()
        seekFallbackJob = null
        isSeeking = false
        resumeAfterSeek = false
        progressJob?.cancel()
        progressJob = null
        val player = mediaPlayer
        if (player != null) {
            runCatching {
                if (player.isPlaying) player.pause()
                seekPlayerToMs(player, 0)
            }
        }
        _isPlaying.value = false
        _playbackProgress.value = 0f
    }

    fun seekToFraction(context: Context, fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        _playbackProgress.value = clamped
        if (ensureLiveEngine(context)) {
            liveEngine.seekFraction(clamped)
            return
        }
        val player = ensurePlayer(context) ?: return
        val dur = player.duration
        if (dur <= 0) return

        val targetMs = (dur * clamped).toInt().coerceIn(0, dur)
        val shouldPlay = player.isPlaying || _isPlaying.value || resumeAfterSeek
        isSeeking = true
        resumeAfterSeek = shouldPlay
        val token = ++seekToken

        if (player.isPlaying) {
            progressJob?.cancel()
            player.pause()
        }
        seekPlayerToMs(player, targetMs)
        scheduleSeekFallback(player, token)
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            while (isActive) {
                val player = mediaPlayer
                if (!isSeeking && player != null && player.isPlaying && player.duration > 0) {
                    _playbackProgress.value = (player.currentPosition.toFloat() / player.duration).coerceIn(0f, 1f)
                }
                val fps = _settings.value.liveFps.coerceIn(15, 120)
                delay((1000L / fps).coerceAtLeast(8L))
            }
        }
    }

    private fun stopPlayback() {
        if (usingLiveEngine) {
            liveBridgeJob?.cancel()
            liveBridgeJob = null
            liveEngine.release()
            usingLiveEngine = false
        }
        seekFallbackJob?.cancel()
        seekFallbackJob = null
        isSeeking = false
        resumeAfterSeek = false
        progressJob?.cancel()
        progressJob = null
        mediaPlayer?.release()
        mediaPlayer = null
        _isPlaying.value = false
        _playbackProgress.value = 0f
    }

    fun updateSettings(context: Context, transform: (LabSettings) -> LabSettings) {
        val old = _settings.value
        val updated = transform(old)
        _settings.value = updated
        liveEngine.targetFps = updated.liveFps.coerceIn(15, 120)
        val uri = lastUri
        if (uri != null && (
                old.fftSize != updated.fftSize ||
                    old.windowType != updated.windowType ||
                    old.channelMode != updated.channelMode
                )
        ) {
            analyzeUriInternal(context, uri)
        }
    }

    private fun extractTagInfo(context: Context, uri: Uri): TrackTagInfo {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val artBytes = mmr.embeddedPicture
            val artBitmap = artBytes?.let {
                BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap()
            }
            TrackTagInfo(
                albumArt = artBitmap,
                title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            )
        } catch (_: Throwable) {
            TrackTagInfo()
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun resolveFileName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment ?: "Audio Track"
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun clearNullTest() {
        diffPlayer.releaseFile()
        lastNullUriA = null
        lastNullUriB = null
        cachedNullResultA = null
        cachedNullResultB = null
        _nullTestState.value = NullTestUiState.Idle
    }

    fun toggleDiffPlayPause() {
        diffPlayer.togglePlayPause()
    }

    fun stopDiffPlayback() {
        diffPlayer.stop()
    }

    fun seekDiffFraction(fraction: Float) {
        diffPlayer.seekFraction(fraction)
    }

    fun setDiffBoostDb(db: Float) {
        diffPlayer.setBoostDb(db)
    }

    fun setDiffListenMode(mode: NullListenMode) {
        diffPlayer.setListenMode(mode)
    }

    fun setDiffGainMatch(enabled: Boolean) {
        diffPlayer.setGainMatchEnabled(enabled)
    }

    fun setDiffPolarityInverted(inverted: Boolean) {
        diffPlayer.setPolarityInverted(inverted)
    }

    fun setDiffLoopStart() {
        diffPlayer.setLoopStartAtCurrent()
    }

    fun setDiffLoopEnd() {
        diffPlayer.setLoopEndAtCurrent()
    }

    fun loopDiffPeakSpike() {
        val success = _nullTestState.value as? NullTestUiState.Success ?: return
        diffPlayer.loopAroundTimeSeconds(success.result.maxDiffTimeSeconds, halfWindowSec = 2.0)
    }

    fun clearDiffLoop() {
        diffPlayer.clearLoop()
    }

    fun toggleAbxMode() {
        if (diffPlayer.abxActive.value) diffPlayer.stopAbx() else diffPlayer.startAbx()
    }

    fun guessAbx(isA: Boolean) {
        diffPlayer.guessAbx(isA)
    }

    fun exportNullWav(context: Context) {
        val success = _nullTestState.value as? NullTestUiState.Success ?: return
        val appCtx = context.applicationContext
        val label = "${success.fileNameA.substringBeforeLast('.')}_vs_${success.fileNameB.substringBeforeLast('.')}"
        viewModelScope.launch {
            val res = diffPlayer.exportResidualWav(appCtx, label)
            _statusMessage.value = res.getOrElse { "WAV export failed: ${it.message ?: "unknown error"}" }
        }
    }

    fun switchNullChannelMode(context: Context, mode: Int) {
        val uriA = lastNullUriA ?: lastUri ?: return
        val uriB = lastNullUriB ?: return
        if (mode == lastNullChannelMode && _nullTestState.value is NullTestUiState.Success) return
        runNullTestInternal(
            context = context,
            uriA = uriA,
            uriB = uriB,
            channelMode = mode,
            reuseResultA = cachedNullResultA,
            reuseResultB = cachedNullResultB
        )
    }

    fun runNullTest(
        context: Context,
        uriB: Uri,
        channelMode: Int = 0,
        reuseResultB: NativeAnalysisResult? = null
    ) {
        val uriA = lastUri ?: return
        val currentSuccess = uiState.value as? InspectUiState.Success
        runNullTestInternal(
            context = context,
            uriA = uriA,
            uriB = uriB,
            channelMode = channelMode,
            reuseResultA = currentSuccess?.result,
            reuseResultB = reuseResultB
        )
    }

    fun runNullTestPair(context: Context, uriA: Uri, uriB: Uri) {
        minimizeBatchScan()
        runNullTestInternal(
            context = context,
            uriA = uriA,
            uriB = uriB,
            channelMode = 0,
            reuseResultA = null,
            reuseResultB = null
        )
    }

    private fun runNullTestInternal(
        context: Context,
        uriA: Uri,
        uriB: Uri,
        channelMode: Int,
        reuseResultA: NativeAnalysisResult?,
        reuseResultB: NativeAnalysisResult?
    ) {
        stopPlayback()
        diffPlayer.releaseFile()
        lastNullUriA = uriA
        lastNullUriB = uriB
        lastNullChannelMode = channelMode

        val appCtx = context.applicationContext
        val currentSuccess = uiState.value as? InspectUiState.Success
        val nameA = if (reuseResultA != null && lastUri == uriA) {
            currentSuccess?.fileName ?: resolveFileName(appCtx, uriA)
        } else {
            resolveFileName(appCtx, uriA)
        }
        val nameB = resolveFileName(appCtx, uriB)
        _nullTestState.value = NullTestUiState.Loading(nameA, nameB)

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val pfdA = appCtx.contentResolver.openFileDescriptor(uriA, "r")
                val pfdB = appCtx.contentResolver.openFileDescriptor(uriB, "r")
                if (pfdA == null || pfdB == null) {
                    pfdA?.close()
                    pfdB?.close()
                    _nullTestState.value = NullTestUiState.Error("Unable to open one of the selected files.")
                    return@launch
                }
                val current = _settings.value
                val diffFile = java.io.File(appCtx.cacheDir, "qaudio_null_diff.f32")
                diffFile.delete()

                var resA: NativeAnalysisResult? = reuseResultA
                var resB: NativeAnalysisResult? = reuseResultB
                val res = pfdA.use { a ->
                    pfdB.use { b ->
                        val cmp = NativeAudioEngine.compareFds(
                            fdA = a.fd,
                            fdB = b.fd,
                            fftSize = current.fftSize,
                            windowType = current.windowType,
                            channelMode = channelMode,
                            diffFloatPath = diffFile.absolutePath
                        )
                        if (resA == null) {
                            resA = NativeAudioEngine.analyzeFd(
                                fd = a.fd,
                                fftSize = current.fftSize,
                                windowType = current.windowType,
                                channelMode = 0
                            )
                        }
                        if (resB == null) {
                            resB = NativeAudioEngine.analyzeFd(
                                fd = b.fd,
                                fftSize = current.fftSize,
                                windowType = current.windowType,
                                channelMode = 0
                            )
                        }
                        cmp
                    }
                }
                if (res.error.isNotBlank()) {
                    java.io.File("${diffFile.absolutePath}.a").delete()
                    java.io.File("${diffFile.absolutePath}.b").delete()
                    diffFile.delete()
                    _nullTestState.value = NullTestUiState.Error(res.error)
                } else {
                    cachedNullResultA = resA?.takeIf { it.error.isBlank() }
                    cachedNullResultB = resB?.takeIf { it.error.isBlank() }
                    diffPlayer.loadPair(
                        basePath = diffFile,
                        sampleRateHz = res.targetSampleRate,
                        defaultGainMatched = res.isGainMatched,
                        gainDiffDb = res.gainDiffDb,
                        defaultPolarityInverted = res.isPolarityInverted
                    )
                    _nullTestState.value = NullTestUiState.Success(
                        fileNameA = nameA,
                        fileNameB = nameB,
                        result = res,
                        channelMode = channelMode,
                        resultA = cachedNullResultA,
                        resultB = cachedNullResultB
                    )
                }
            } catch (t: Throwable) {
                _nullTestState.value = NullTestUiState.Error(t.message ?: "Null test comparison failed.")
            }
        }
    }

    fun exportSpectrogramPng(context: Context) {
        val success = _uiState.value as? InspectUiState.Success ?: return
        val appCtx = context.applicationContext
        val current = _settings.value
        viewModelScope.launch(Dispatchers.IO) {
            val res = SpectrogramExporter.exportPng(
                context = appCtx,
                fileName = success.fileName,
                trackTitle = success.trackTitle,
                result = success.result,
                dbFloor = current.dbFloor,
                palette = current.palette
            )
            _statusMessage.value = res.getOrElse { "Export failed: ${it.message ?: "unknown error"}" }
        }
    }

    fun refreshSavedReports(context: Context) {
        val appCtx = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            _savedReports.value = FolderReportStore.listReports(appCtx)
        }
    }

    fun openBatchDialog() {
        _batchShowReports.value = false
        _batchDialogVisible.value = true
    }

    fun openReportsBrowser(context: Context) {
        refreshSavedReports(context)
        _batchShowReports.value = true
        _batchDialogVisible.value = true
    }

    fun setBatchShowReports(context: Context, show: Boolean) {
        if (show) refreshSavedReports(context)
        _batchShowReports.value = show
    }

    fun minimizeBatchScan() {
        _batchDialogVisible.value = false
    }

    fun clearBatchScan() {
        batchScanGen++
        batchPaused = false
        batchJob?.cancel()
        batchJob = null
        _batchDialogVisible.value = false
        _batchShowReports.value = false
        _batchScanState.value = BatchScanUiState.Idle
    }

    fun pauseBatchScan(context: Context? = null) {
        val cur = _batchScanState.value
        if (cur !is BatchScanUiState.Scanning || cur.isPaused) return
        batchPaused = true
        _batchScanState.value = cur.copy(isPaused = true)
        if (context != null && cur.items.isNotEmpty()) {
            val appCtx = context.applicationContext
            viewModelScope.launch(Dispatchers.IO) {
                persistCurrentCheckpoint(appCtx, isPartial = true)
            }
        }
    }

    fun resumeBatchScan() {
        val cur = _batchScanState.value
        if (cur !is BatchScanUiState.Scanning || !cur.isPaused) return
        batchPaused = false
        _batchScanState.value = cur.copy(isPaused = false)
    }

    fun stopBatchScan(context: Context) {
        batchScanGen++
        batchPaused = false
        batchJob?.cancel()
        batchJob = null
        val cur = _batchScanState.value
        if (cur is BatchScanUiState.Scanning) {
            val items = batchItemsSnapshot.ifEmpty { cur.items }
            val skipped = batchSkippedSnapshot.ifEmpty { cur.skippedItems }
            val savedAt = System.currentTimeMillis()
            val appCtx = context.applicationContext
            val reportId = cur.reportId.ifBlank { "audit_$savedAt" }
            _batchScanState.value = BatchScanUiState.Complete(
                folderName = cur.folderName,
                items = items,
                skippedItems = skipped,
                reportId = reportId,
                savedAtMs = savedAt,
                isPartial = true,
                folderTreeUri = cur.folderTreeUri
            )
            if (items.isNotEmpty() || skipped.isNotEmpty()) {
                viewModelScope.launch(Dispatchers.IO) {
                    FolderReportStore.saveReport(
                        appCtx,
                        SavedFolderReport(
                            id = reportId,
                            folderName = cur.folderName,
                            folderTreeUri = cur.folderTreeUri,
                            savedAtMs = savedAt,
                            isPartial = true,
                            totalDiscovered = cur.totalCount.coerceAtLeast(items.size + skipped.size),
                            items = items,
                            skippedItems = skipped
                        )
                    )
                    _savedReports.value = FolderReportStore.listReports(appCtx)
                }
                _statusMessage.value = "Audit stopped — partial report saved (${items.size} tracks)."
            }
        }
    }

    fun loadSavedReport(context: Context, reportId: String) {
        val appCtx = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            val loaded = FolderReportStore.loadReport(appCtx, reportId)
            loaded.onSuccess { rep ->
                // Stop any active scan before switching view to saved report
                batchScanGen++
                batchPaused = false
                batchJob?.cancel()
                batchJob = null
                _batchScanState.value = BatchScanUiState.Complete(
                    folderName = rep.folderName,
                    items = rep.items,
                    skippedItems = rep.skippedItems,
                    reportId = rep.id,
                    savedAtMs = rep.savedAtMs,
                    isPartial = rep.isPartial,
                    folderTreeUri = rep.folderTreeUri
                )
                _batchShowReports.value = false
                _batchDialogVisible.value = true
            }.onFailure { err ->
                _statusMessage.value = "Could not open report: ${err.message ?: "corrupted file"}"
            }
        }
    }

    fun deleteSavedReport(context: Context, reportId: String) {
        val appCtx = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            FolderReportStore.deleteReport(appCtx, reportId)
            _savedReports.value = FolderReportStore.listReports(appCtx)
        }
    }

    fun exportBatchCsv(
        context: Context,
        folderName: String,
        filterLabel: String,
        items: List<BatchScanItem>,
        skipped: List<SkippedScanItem>
    ) {
        val appCtx = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            val res = FolderReportStore.exportCsvToDownloads(appCtx, folderName, filterLabel, items, skipped)
            _statusMessage.value = res.getOrElse { "CSV export failed: ${it.message ?: "unknown error"}" }
        }
    }

    private fun persistCurrentCheckpoint(appCtx: Context, isPartial: Boolean) {
        val reportId = batchActiveReportId
        if (reportId.isBlank()) return
        val items = batchItemsSnapshot
        val skipped = batchSkippedSnapshot
        if (items.isEmpty() && skipped.isEmpty()) return
        val nowMs = System.currentTimeMillis()
        FolderReportStore.saveReport(
            appCtx,
            SavedFolderReport(
                id = reportId,
                folderName = batchActiveFolder,
                folderTreeUri = batchActiveTreeUri,
                savedAtMs = nowMs,
                isPartial = isPartial,
                totalDiscovered = batchTotalDiscovered.coerceAtLeast(items.size + skipped.size),
                items = items,
                skippedItems = skipped
            )
        )
        // Update saved report list in memory instead of re-parsing all JSON files from disk every 10 tracks
        val meta = SavedReportMeta(
            id = reportId,
            folderName = batchActiveFolder,
            folderTreeUri = batchActiveTreeUri,
            savedAtMs = nowMs,
            totalTracks = items.size,
            hiResCount = items.count { it.verdict == ForensicVerdict.TRUE_HIRES },
            cdCount = items.count { it.verdict == ForensicVerdict.CD_QUALITY },
            flaggedCount = items.count {
                it.verdict == ForensicVerdict.UPSAMPLED_CD ||
                    it.verdict == ForensicVerdict.LOSSY_TRANSCODE ||
                    it.verdict == ForensicVerdict.FAKE_24BIT
            },
            clippedCount = items.count { it.clippedSamples > 0 || it.truePeakDbtp > 0.0f },
            skippedCount = skipped.size,
            isPartial = isPartial,
            totalSizeBytes = items.sumOf { it.fileSizeBytes }
        )
        val updated = (_savedReports.value.filterNot { it.id == reportId } + meta)
            .sortedByDescending { it.savedAtMs }
        _savedReports.value = updated
    }

    fun openBatchItem(context: Context, itemUri: Uri, allItems: List<BatchScanItem>) {
        val uris = allItems.map { it.uri }
        val idx = uris.indexOf(itemUri).coerceAtLeast(0)
        // Minimize instead of clearing so the audit scan or report stays intact!
        _batchDialogVisible.value = false
        if (uris.isNotEmpty()) {
            queueUris = uris
            queueIndex = idx
            analyzeUriInternal(context, uris[idx])
        }
    }

    private data class DiscoveredAudioDoc(
        val uri: Uri,
        val displayName: String,
        val relativePath: String
    )

    fun scanFolderTree(context: Context, treeUri: Uri) {
        val myGen = ++batchScanGen
        batchPaused = false
        batchJob?.cancel()
        val appCtx = context.applicationContext

        // Keep persistable read access so saved reports remain clickable across app restarts
        runCatching {
            appCtx.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        val folderName = DocumentsContract.getTreeDocumentId(treeUri)
            .substringAfterLast(':')
            .substringAfterLast('/')
            .ifBlank { "Selected Folder" }
        val reportId = "audit_${System.currentTimeMillis()}"
        val treeUriStr = treeUri.toString()

        batchActiveFolder = folderName
        batchActiveReportId = reportId
        batchActiveTreeUri = treeUriStr
        batchItemsSnapshot = emptyList()
        batchSkippedSnapshot = emptyList()
        batchTotalDiscovered = 0

        _batchShowReports.value = false
        _batchDialogVisible.value = true
        _batchScanState.value = BatchScanUiState.Scanning(
            folderName = folderName,
            currentIndex = 0,
            totalCount = 0,
            currentFile = "Discovering audio files...",
            items = emptyList(),
            isDiscovering = true,
            discoveredCount = 0,
            isPaused = false,
            reportId = reportId,
            folderTreeUri = treeUriStr
        )

        batchJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                var lastDiscoveryEmitMs = 0L
                val found = collectAudioDocuments(
                    context = appCtx,
                    treeUri = treeUri,
                    isStopped = { !isActive || batchScanGen != myGen },
                    onDiscovered = { count, folderHint ->
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - lastDiscoveryEmitMs >= 160L) {
                            lastDiscoveryEmitMs = now
                            _batchScanState.value = BatchScanUiState.Scanning(
                                folderName = folderName,
                                currentIndex = 0,
                                totalCount = 0,
                                currentFile = if (folderHint.isNotBlank()) "Scanning $folderHint ($count found)" else "Found $count audio files...",
                                items = emptyList(),
                                isDiscovering = true,
                                discoveredCount = count,
                                isPaused = false,
                                reportId = reportId,
                                folderTreeUri = treeUriStr
                            )
                        }
                    }
                )
                if (!isActive || batchScanGen != myGen) return@launch
                if (found.isEmpty()) {
                    _batchScanState.value = BatchScanUiState.Error("No supported audio files found in $folderName.")
                    return@launch
                }

                batchTotalDiscovered = found.size
                val scanned = ArrayList<BatchScanItem>(found.size)
                val skipped = ArrayList<SkippedScanItem>()
                var activeElapsedMs = 0L
                var lastEmitMs = 0L
                var lastCheckpointCount = 0

                for ((idx, doc) in found.withIndex()) {
                    while (batchPaused && isActive && batchScanGen == myGen) {
                        delay(120L)
                    }
                    if (!isActive || batchScanGen != myGen) return@launch

                    val nowBefore = android.os.SystemClock.elapsedRealtime()
                    val avgMs = if (idx > 0) activeElapsedMs / idx else 0L
                    if (idx == 0 || nowBefore - lastEmitMs >= 180L || batchPaused) {
                        lastEmitMs = nowBefore
                        _batchScanState.value = BatchScanUiState.Scanning(
                            folderName = folderName,
                            currentIndex = idx + 1,
                            totalCount = found.size,
                            currentFile = doc.displayName,
                            items = scanned.toList(),
                            skippedItems = skipped.toList(),
                            isDiscovering = false,
                            discoveredCount = found.size,
                            isPaused = batchPaused,
                            elapsedMs = activeElapsedMs,
                            avgMsPerTrack = avgMs,
                            reportId = reportId,
                            folderTreeUri = treeUriStr
                        )
                    }

                    val tStart = android.os.SystemClock.elapsedRealtime()
                    try {
                        val pfd = appCtx.contentResolver.openFileDescriptor(doc.uri, "r")
                        if (pfd == null) {
                            skipped.add(
                                SkippedScanItem(
                                    uri = doc.uri.toString(),
                                    fileName = doc.displayName,
                                    relativePath = doc.relativePath,
                                    reason = "Unable to open file descriptor"
                                )
                            )
                        } else {
                            val res = pfd.use { descriptor ->
                                NativeAudioEngine.analyzeFd(
                                    fd = descriptor.fd,
                                    fftSize = 4096,
                                    windowType = 0,
                                    channelMode = 0,
                                    summaryOnly = true
                                )
                            }
                            if (!isActive || batchScanGen != myGen) return@launch
                            if (res.error.isBlank()) {
                                scanned.add(
                                    BatchScanItem(
                                        uri = doc.uri,
                                        fileName = doc.displayName,
                                        verdict = res.verdict,
                                        codecName = res.codecName,
                                        sampleRate = res.sampleRate,
                                        effectiveBits = res.effectiveBits,
                                        containerBits = res.containerBits,
                                        detectedCutoffHz = res.detectedCutoffHz,
                                        fileSizeBytes = res.fileSizeBytes,
                                        integratedLufs = res.integratedLufs,
                                        drScore = res.drScore,
                                        truePeakDbtp = res.truePeakDbtp,
                                        clippedSamples = res.clippedSamples,
                                        relativePath = doc.relativePath,
                                        strictOverSamples = res.strictOverSamples,
                                        intersampleOvers = res.intersampleOvers,
                                        loudnessRangeLu = res.loudnessRangeLu,
                                        durationSeconds = res.durationSeconds,
                                        bitRate = res.bitRate,
                                        isLosslessCodec = res.isLosslessCodec,
                                        explanation = res.explanation
                                    )
                                )
                            } else {
                                skipped.add(
                                    SkippedScanItem(
                                        uri = doc.uri.toString(),
                                        fileName = doc.displayName,
                                        relativePath = doc.relativePath,
                                        reason = res.error.take(120)
                                    )
                                )
                            }
                        }
                    } catch (ce: kotlinx.coroutines.CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        skipped.add(
                            SkippedScanItem(
                                uri = doc.uri.toString(),
                                fileName = doc.displayName,
                                relativePath = doc.relativePath,
                                reason = (t.message ?: t.javaClass.simpleName).take(120)
                            )
                        )
                    }

                    activeElapsedMs += (android.os.SystemClock.elapsedRealtime() - tStart).coerceAtLeast(0L)
                    batchItemsSnapshot = scanned.toList()
                    batchSkippedSnapshot = skipped.toList()

                    val processedCount = scanned.size + skipped.size
                    if (processedCount - lastCheckpointCount >= 10) {
                        lastCheckpointCount = processedCount
                        persistCurrentCheckpoint(appCtx, isPartial = true)
                    }
                }

                if (isActive && batchScanGen == myGen) {
                    val finalItems = scanned.toList()
                    val finalSkipped = skipped.toList()
                    val savedAt = System.currentTimeMillis()
                    batchItemsSnapshot = finalItems
                    batchSkippedSnapshot = finalSkipped
                    FolderReportStore.saveReport(
                        appCtx,
                        SavedFolderReport(
                            id = reportId,
                            folderName = folderName,
                            folderTreeUri = treeUriStr,
                            savedAtMs = savedAt,
                            isPartial = false,
                            totalDiscovered = found.size,
                            items = finalItems,
                            skippedItems = finalSkipped
                        )
                    )
                    _savedReports.value = FolderReportStore.listReports(appCtx)
                    _batchScanState.value = BatchScanUiState.Complete(
                        folderName = folderName,
                        items = finalItems,
                        skippedItems = finalSkipped,
                        reportId = reportId,
                        savedAtMs = savedAt,
                        isPartial = false,
                        folderTreeUri = treeUriStr
                    )
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                // Cancelled cleanly
            } catch (t: Throwable) {
                if (isActive && batchScanGen == myGen) {
                    _batchScanState.value = BatchScanUiState.Error(t.message ?: "Folder scan failed.")
                }
            }
        }
    }

    private fun collectAudioDocuments(
        context: Context,
        treeUri: Uri,
        isStopped: () -> Boolean,
        onDiscovered: (count: Int, folderHint: String) -> Unit
    ): List<DiscoveredAudioDoc> {
        val audioExts = setOf("flac", "wav", "m4a", "alac", "mp3", "aac", "ogg", "opus", "dsf", "dff", "ape", "wv", "aiff", "aif")
        val results = mutableListOf<DiscoveredAudioDoc>()
        val queue = ArrayDeque<Pair<String, String>>()
        queue.add(DocumentsContract.getTreeDocumentId(treeUri) to "")

        while (queue.isNotEmpty() && !isStopped()) {
            val (parentDocId, parentRel) = queue.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            try {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    if (idCol < 0) return@use
                    while (cursor.moveToNext() && !isStopped()) {
                        val docId = cursor.getString(idCol) ?: continue
                        val name = if (nameCol >= 0) (cursor.getString(nameCol) ?: docId) else docId
                        val mime = if (mimeCol >= 0) (cursor.getString(mimeCol) ?: "") else ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            val subRel = if (parentRel.isBlank()) name else "$parentRel/$name"
                            queue.addLast(docId to subRel)
                        } else {
                            val ext = name.substringAfterLast('.', "").lowercase()
                            if (mime.startsWith("audio/") || ext in audioExts) {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                results.add(DiscoveredAudioDoc(docUri, name, parentRel))
                                onDiscovered(results.size, parentRel)
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                // Skip unreadable subfolder without breaking tree traversal
            }
        }
        return results
            .distinctBy { it.uri }
            .sortedWith(compareBy({ it.relativePath.lowercase() }, { it.displayName.lowercase() }))
    }

    fun inspectWaveAt(
        context: Context,
        centerSec: Double,
        label: String,
        windowSamples: Int = 256,
        silent: Boolean = false
    ) {
        val uri = lastUri ?: return
        val appCtx = context.applicationContext
        val chMode = _settings.value.channelMode
        if (silent && waveScopeJob?.isActive == true) return
        waveScopeJob?.cancel()
        if (!silent) {
            _waveScopeState.value = WaveScopeUiState.Loading(label, centerSec)
        }
        waveScopeJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val pfd = appCtx.contentResolver.openFileDescriptor(uri, "r")
                if (pfd == null) {
                    if (!silent) _waveScopeState.value = WaveScopeUiState.Error("Unable to open audio file.")
                    return@launch
                }
                val win = pfd.use { d ->
                    NativeAudioEngine.extractWaveWindowFd(
                        fd = d.fd,
                        centerSec = centerSec,
                        windowSamples = windowSamples,
                        channelMode = chMode
                    )
                }
                if (win.error.isNotEmpty() || win.rawSamples.isEmpty()) {
                    if (!silent) _waveScopeState.value = WaveScopeUiState.Error(win.error.ifBlank { "No samples decoded." })
                } else {
                    _waveScopeState.value = WaveScopeUiState.Ready(label, centerSec, win)
                }
            } catch (t: Throwable) {
                if (!silent) _waveScopeState.value = WaveScopeUiState.Error(t.message ?: "Wave extraction failed.")
            }
        }
    }

    fun clearWaveScope() {
        waveScopeJob?.cancel()
        _waveScopeState.value = WaveScopeUiState.Idle
    }

    override fun onCleared() {
        super.onCleared()
        batchJob?.cancel()
        waveScopeJob?.cancel()
        stopPlayback()
        diffPlayer.releaseFile()
    }
}
