package com.qaudio.ui

import com.qaudio.nativebridge.NativeWaveWindow

sealed interface WaveScopeUiState {
    data object Idle : WaveScopeUiState
    data class Loading(val label: String, val centerSec: Double) : WaveScopeUiState
    data class Ready(val label: String, val centerSec: Double, val window: NativeWaveWindow) : WaveScopeUiState
    data class Error(val message: String) : WaveScopeUiState
}
