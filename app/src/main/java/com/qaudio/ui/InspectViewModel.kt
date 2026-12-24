package com.qaudio.ui

import android.content.Context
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
import com.qaudio.nativebridge.ForensicVerdict
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.nativebridge.NativeAudioEngine
import com.qaudio.nativebridge.NativeNullTestResult
import com.qaudio.ui.components.SpectrogramPalette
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
    val clippedSamples: Int
)

sealed interface BatchScanUiState {
    data object Idle : BatchScanUiState
    data class Scanning(
        val folderName: String,
        val currentIndex: Int,
        val totalCount: Int,
        val currentFile: String,
        val items: List<BatchScanItem>
    ) : BatchScanUiState
    data class Complete(
        val folderName: String,
        val items: List<BatchScanItem>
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
    val useLogScale: Boolean = false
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

    private val _nullTestState = MutableStateFlow<NullTestUiState>(NullTestUiState.Idle)
    val nullTestState: StateFlow<NullTestUiState> = _nullTestState.asStateFlow()

    private val _batchScanState = MutableStateFlow<BatchScanUiState>(BatchScanUiState.Idle)
    val batchScanState: StateFlow<BatchScanUiState> = _batchScanState.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val diffPlayer = DiffAudioPlayer(viewModelScope)
    val diffIsPlaying: StateFlow<Boolean> = diffPlayer.isPlaying
    val diffProgress: StateFlow<Float> = diffPlayer.progress
    val diffBoostDb: StateFlow<Float> = diffPlayer.boostDb

    private var queueUris: List<Uri> = emptyList()
    private var queueIndex: Int = 0
    private var lastUri: Uri? = null
    private var lastNullUriB: Uri? = null
    private var lastNullChannelMode: Int = 0
    private var cachedNullResultB: NativeAnalysisResult? = null
    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null
    private var seekFallbackJob: Job? = null
    private var seekToken: Long = 0L
    @Volatile private var isSeeking: Boolean = false
    private var resumeAfterSeek: Boolean = false
    private var batchJob: Job? = null
    @Volatile private var batchScanGen: Long = 0L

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

    fun togglePlayPause(context: Context) {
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
                delay(16L)
            }
        }
    }

    private fun stopPlayback() {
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
        lastNullUriB = null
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

    fun switchNullChannelMode(context: Context, mode: Int) {
        val uriB = lastNullUriB ?: return
        if (mode == lastNullChannelMode && _nullTestState.value is NullTestUiState.Success) return
        runNullTest(context, uriB, channelMode = mode, reuseResultB = cachedNullResultB)
    }

    fun runNullTest(
        context: Context,
        uriB: Uri,
        channelMode: Int = 0,
        reuseResultB: NativeAnalysisResult? = null
    ) {
        val uriA = lastUri ?: return
        stopPlayback()
        diffPlayer.releaseFile()
        lastNullUriB = uriB
        lastNullChannelMode = channelMode

        val appCtx = context.applicationContext
        val currentSuccess = uiState.value as? InspectUiState.Success
        val nameA = currentSuccess?.fileName ?: resolveFileName(appCtx, uriA)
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
                    diffFile.delete()
                    _nullTestState.value = NullTestUiState.Error(res.error)
                } else {
                    cachedNullResultB = resB?.takeIf { it.error.isBlank() }
                    diffPlayer.load(diffFile, res.targetSampleRate)
                    _nullTestState.value = NullTestUiState.Success(
                        fileNameA = nameA,
                        fileNameB = nameB,
                        result = res,
                        channelMode = channelMode,
                        resultA = currentSuccess?.result,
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

    fun clearBatchScan() {
        batchScanGen++
        batchJob?.cancel()
        batchJob = null
        _batchScanState.value = BatchScanUiState.Idle
    }

    fun stopBatchScan() {
        batchScanGen++
        batchJob?.cancel()
        batchJob = null
        val cur = _batchScanState.value
        if (cur is BatchScanUiState.Scanning) {
            _batchScanState.value = BatchScanUiState.Complete(cur.folderName, cur.items)
        }
    }

    fun openBatchItem(context: Context, itemUri: Uri, allItems: List<BatchScanItem>) {
        val uris = allItems.map { it.uri }
        val idx = uris.indexOf(itemUri).coerceAtLeast(0)
        clearBatchScan()
        if (uris.isNotEmpty()) {
            queueUris = uris
            queueIndex = idx
            analyzeUriInternal(context, uris[idx])
        }
    }

    fun scanFolderTree(context: Context, treeUri: Uri) {
        val myGen = ++batchScanGen
        batchJob?.cancel()
        val appCtx = context.applicationContext
        val folderName = DocumentsContract.getTreeDocumentId(treeUri)
            .substringAfterLast(':')
            .substringAfterLast('/')
            .ifBlank { "Selected Folder" }

        _batchScanState.value = BatchScanUiState.Scanning(folderName, 0, 0, "Listing files...", emptyList())

        batchJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val found = collectAudioDocuments(appCtx, treeUri, maxItems = 500) {
                    !isActive || batchScanGen != myGen
                }
                if (!isActive || batchScanGen != myGen) return@launch
                if (found.isEmpty()) {
                    _batchScanState.value = BatchScanUiState.Error("No supported audio files found in $folderName.")
                    return@launch
                }

                val scanned = ArrayList<BatchScanItem>(found.size)
                for ((idx, pair) in found.withIndex()) {
                    if (!isActive || batchScanGen != myGen) return@launch
                    val (fileUri, displayName) = pair
                    _batchScanState.value = BatchScanUiState.Scanning(
                        folderName = folderName,
                        currentIndex = idx + 1,
                        totalCount = found.size,
                        currentFile = displayName,
                        items = scanned.toList()
                    )
                    try {
                        val pfd = appCtx.contentResolver.openFileDescriptor(fileUri, "r") ?: continue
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
                                    uri = fileUri,
                                    fileName = displayName,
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
                                    clippedSamples = res.clippedSamples
                                )
                            )
                        }
                    } catch (ce: kotlinx.coroutines.CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        // Skip individual corrupted/unreadable files cleanly without aborting folder audit
                    }
                }
                if (isActive && batchScanGen == myGen) {
                    _batchScanState.value = BatchScanUiState.Complete(folderName, scanned.toList())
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
        maxItems: Int,
        isStopped: () -> Boolean
    ): List<Pair<Uri, String>> {
        val audioExts = setOf("flac", "wav", "m4a", "alac", "mp3", "aac", "ogg", "opus", "dsf", "dff", "ape", "wv", "aiff", "aif")
        val results = mutableListOf<Pair<Uri, String>>()
        val queue = ArrayDeque<String>()
        queue.add(DocumentsContract.getTreeDocumentId(treeUri))

        while (queue.isNotEmpty() && results.size < maxItems && !isStopped()) {
            val parentDocId = queue.removeFirst()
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
                    while (cursor.moveToNext() && results.size < maxItems && !isStopped()) {
                        val docId = cursor.getString(idCol) ?: continue
                        val name = if (nameCol >= 0) (cursor.getString(nameCol) ?: docId) else docId
                        val mime = if (mimeCol >= 0) (cursor.getString(mimeCol) ?: "") else ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            queue.addLast(docId)
                        } else {
                            val ext = name.substringAfterLast('.', "").lowercase()
                            if (mime.startsWith("audio/") || ext in audioExts) {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                results.add(docUri to name)
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                // Skip unreadable subfolder without breaking tree traversal
            }
        }
        return results.distinctBy { it.first }.sortedBy { it.second.lowercase() }
    }

    override fun onCleared() {
        super.onCleared()
        batchJob?.cancel()
        stopPlayback()
        diffPlayer.releaseFile()
    }
}
