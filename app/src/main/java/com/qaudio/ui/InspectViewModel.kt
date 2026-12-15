package com.qaudio.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.nativebridge.NativeAudioEngine
import com.qaudio.ui.components.SpectrogramPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface InspectUiState {
    data object Idle : InspectUiState
    data class Loading(val fileName: String) : InspectUiState
    data class Success(val fileName: String, val result: NativeAnalysisResult) : InspectUiState
    data class Error(val message: String) : InspectUiState
}

data class LabSettings(
    val fftSize: Int = 8192,
    val windowType: Int = 0, // 0 = Hann, 1 = Blackman-Harris
    val dbFloor: Float = -120f,
    val palette: SpectrogramPalette = SpectrogramPalette.ASPECT_BLUE
)

class InspectViewModel : ViewModel() {
    private val _uiState = MutableStateFlow<InspectUiState>(InspectUiState.Idle)
    val uiState: StateFlow<InspectUiState> = _uiState.asStateFlow()

    private val _settings = MutableStateFlow(LabSettings())
    val settings: StateFlow<LabSettings> = _settings.asStateFlow()

    private var lastUri: Uri? = null

    fun analyzeUri(context: Context, uri: Uri) {
        lastUri = uri
        val appCtx = context.applicationContext
        val fileName = resolveFileName(appCtx, uri)
        _uiState.value = InspectUiState.Loading(fileName)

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
                        windowType = current.windowType
                    )
                }
                if (res.error.isNotBlank()) {
                    _uiState.value = InspectUiState.Error(res.error)
                } else {
                    _uiState.value = InspectUiState.Success(fileName, res)
                }
            } catch (t: Throwable) {
                _uiState.value = InspectUiState.Error(t.message ?: "Unexpected analysis error.")
            }
        }
    }

    fun updateSettings(context: Context, transform: (LabSettings) -> LabSettings) {
        val old = _settings.value
        val updated = transform(old)
        _settings.value = updated
        val uri = lastUri
        if (uri != null && (old.fftSize != updated.fftSize || old.windowType != updated.windowType)) {
            analyzeUri(context, uri)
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
}
