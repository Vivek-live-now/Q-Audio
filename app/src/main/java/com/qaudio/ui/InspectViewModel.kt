package com.qaudio.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
        val resultA: NativeAnalysisResult? = null,
        val resultB: NativeAnalysisResult? = null
    ) : NullTestUiState
    data class Error(val message: String) : NullTestUiState
}

data class LabSettings(
    val fftSize: Int = 8192,
    val windowType: Int = 0, // 0 = Hann, 1 = Blackman-Harris
    val channelMode: Int = 0, // 0 = Mono (L+R), 1 = Ch 1 (Left), 2 = Ch 2 (Right)
    val dbFloor: Float = -120f,
    val palette: SpectrogramPalette = SpectrogramPalette.STANDARD_BLUE,
    val adaptiveTheme: Boolean = true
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

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private var queueUris: List<Uri> = emptyList()
    private var queueIndex: Int = 0
    private var lastUri: Uri? = null
    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null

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

    private fun ensurePlayer(context: Context): MediaPlayer? {
        mediaPlayer?.let { return it }
        val uri = lastUri ?: return null
        return try {
            MediaPlayer().apply {
                setDataSource(context.applicationContext, uri)
                prepare()
                setOnCompletionListener {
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
        if (player.isPlaying) {
            player.pause()
            _isPlaying.value = false
            progressJob?.cancel()
        } else {
            val dur = player.duration
            val targetMs = if (dur > 0) (_playbackProgress.value * dur).toInt() else 0
            if (targetMs > 0 && kotlin.math.abs(player.currentPosition - targetMs) > 250) {
                player.seekTo(targetMs)
            }
            player.start()
            _isPlaying.value = true
            startProgressLoop()
        }
    }

    fun seekToFraction(context: Context, fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        _playbackProgress.value = clamped
        val player = ensurePlayer(context) ?: return
        val dur = player.duration
        if (dur > 0) {
            player.seekTo((dur * clamped).toInt())
        }
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            while (isActive) {
                val player = mediaPlayer
                if (player != null && player.isPlaying && player.duration > 0) {
                    _playbackProgress.value = (player.currentPosition.toFloat() / player.duration).coerceIn(0f, 1f)
                }
                delay(50L)
            }
        }
    }

    private fun stopPlayback() {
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
        _nullTestState.value = NullTestUiState.Idle
    }

    fun runNullTest(context: Context, uriB: Uri) {
        val uriA = lastUri ?: return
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
                var resB: NativeAnalysisResult? = null
                val res = pfdA.use { a ->
                    pfdB.use { b ->
                        val cmp = NativeAudioEngine.compareFds(
                            fdA = a.fd,
                            fdB = b.fd,
                            fftSize = current.fftSize,
                            windowType = current.windowType
                        )
                        resB = NativeAudioEngine.analyzeFd(
                            fd = b.fd,
                            fftSize = current.fftSize,
                            windowType = current.windowType,
                            channelMode = 0
                        )
                        cmp
                    }
                }
                if (res.error.isNotBlank()) {
                    _nullTestState.value = NullTestUiState.Error(res.error)
                } else {
                    _nullTestState.value = NullTestUiState.Success(
                        fileNameA = nameA,
                        fileNameB = nameB,
                        result = res,
                        resultA = currentSuccess?.result,
                        resultB = resB?.takeIf { it.error.isBlank() }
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

    override fun onCleared() {
        super.onCleared()
        stopPlayback()
    }
}
