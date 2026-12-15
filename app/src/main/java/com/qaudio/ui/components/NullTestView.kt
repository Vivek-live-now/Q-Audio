package com.qaudio.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.qaudio.nativebridge.NullTestVerdict
import com.qaudio.ui.NullTestUiState
import com.qaudio.ui.theme.MonoReadoutStyle
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale

@Composable
fun NullTestDialog(
    state: NullTestUiState,
    dbFloor: Float,
    palette: SpectrogramPalette,
    onPickAnotherFile: () -> Unit,
    onDismiss: () -> Unit
) {
    if (state is NullTestUiState.Idle) return

    var graphTab by remember { mutableIntStateOf(0) } // 0 = Diff Spectro, 1 = Diff RTA
    var diffFullScreen by remember { mutableIntStateOf(0) } // 0 = normal, 1 = fullscreen

    Dialog(
        onDismissRequest = {
            if (diffFullScreen == 1) diffFullScreen = 0 else onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BackHandler(enabled = true) {
            if (diffFullScreen == 1) {
                diffFullScreen = 0
            } else {
                onDismiss()
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(QAudioColors.SurfaceGraphite)
                .safeDrawingPadding()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Null Test (A − B)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = QAudioColors.TextPrimary
                    )
                    if (state is NullTestUiState.Success) {
                        Text(
                            text = "${state.fileNameA}  vs  ${state.fileNameB}",
                            style = MaterialTheme.typography.labelSmall,
                            color = QAudioColors.LabCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onPickAnotherFile) {
                    Icon(
                        imageVector = Icons.Default.CompareArrows,
                        contentDescription = "Choose another file",
                        tint = QAudioColors.LabCyan
                    )
                }
                if (state is NullTestUiState.Success) {
                    IconButton(onClick = { diffFullScreen = if (diffFullScreen == 1) 0 else 1 }) {
                        Icon(
                            imageVector = if (diffFullScreen == 1) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            contentDescription = "Toggle Diff Fullscreen",
                            tint = Color.White
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = QAudioColors.TextPrimary
                    )
                }
            }

            when (state) {
                is NullTestUiState.Loading -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(24.dp)
                        ) {
                            CircularProgressIndicator(color = QAudioColors.LabCyan)
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "Aligning waveforms & subtracting difference...",
                                style = MaterialTheme.typography.titleSmall,
                                color = QAudioColors.TextPrimary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "${state.fileNameA}\nvs\n${state.fileNameB}",
                                style = MaterialTheme.typography.bodySmall,
                                color = QAudioColors.TextSecondary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                is NullTestUiState.Error -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = state.message,
                                color = QAudioColors.StatusDanger,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = onPickAnotherFile,
                                colors = ButtonDefaults.buttonColors(containerColor = QAudioColors.LabCyan)
                            ) {
                                Text("Choose Another File", color = QAudioColors.SurfaceGraphite)
                            }
                        }
                    }
                }

                is NullTestUiState.Success -> {
                    val r = state.result
                    val spectralResult = remember(r) { r.asSpectralAnalysisResult() }
                    val verdictColor = when (r.verdict) {
                        NullTestVerdict.BIT_IDENTICAL, NullTestVerdict.NEAR_IDENTICAL -> QAudioColors.LabTeal
                        NullTestVerdict.LOSSY_ARTIFACTS, NullTestVerdict.INCONCLUSIVE -> QAudioColors.StatusWarning
                        NullTestVerdict.DIFFERENT_MASTER -> QAudioColors.StatusDanger
                    }

                    if (diffFullScreen == 1) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            if (graphTab == 0) {
                                SpectrogramCanvas(
                                    result = spectralResult,
                                    dbFloor = dbFloor,
                                    palette = palette,
                                    isFullScreen = true
                                )
                            } else {
                                SpectrumRtaView(
                                    result = spectralResult,
                                    dbFloor = dbFloor,
                                    isFullScreen = true
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(containerColor = QAudioColors.SurfaceContainer)
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(verdictColor.copy(alpha = 0.18f))
                                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = r.verdict.label,
                                                color = verdictColor,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            text = String.format(Locale.US, "%.1f kHz ref", r.targetSampleRate / 1000f),
                                            style = MonoReadoutStyle,
                                            color = QAudioColors.TextSecondary
                                        )
                                    }

                                    Text(
                                        text = r.explanation,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = QAudioColors.TextSecondary
                                    )

                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        NullMetricCell(
                                            "NULL DEPTH",
                                            String.format(Locale.US, "%.1f dB", r.nullDepthDb),
                                            modifier = Modifier.weight(1f)
                                        )
                                        NullMetricCell(
                                            "CORRELATION",
                                            String.format(Locale.US, "%.5f", r.correlation),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        NullMetricCell(
                                            "TIME OFFSET",
                                            String.format(Locale.US, "%+.2f ms (%d smp)", r.offsetMs, r.offsetSamples),
                                            modifier = Modifier.weight(1f)
                                        )
                                        NullMetricCell(
                                            "GAIN DIFF",
                                            String.format(Locale.US, "%+.2f dB", r.gainDiffDb),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        NullMetricCell(
                                            "RESIDUAL PEAK",
                                            String.format(Locale.US, "%.1f dBFS", r.residualPeakDbfs),
                                            modifier = Modifier.weight(1f)
                                        )
                                        NullMetricCell(
                                            "RESIDUAL RMS",
                                            String.format(Locale.US, "%.1f dBFS", r.residualRmsDbfs),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        NullMetricCell(
                                            "POLARITY",
                                            if (r.isPolarityInverted) "Inverted (Corrected)" else "In-Phase",
                                            modifier = Modifier.weight(1f)
                                        )
                                        val overlapSec = r.overlapDurationSeconds.toInt().coerceAtLeast(0)
                                        NullMetricCell(
                                            "OVERLAP",
                                            String.format(Locale.US, "%d:%02d", overlapSec / 60, overlapSec % 60),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }

                            val tabs = listOf("Diff Spectrogram", "Diff RTA")
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                tabs.forEachIndexed { idx, label ->
                                    SegmentedButton(
                                        selected = graphTab == idx,
                                        onClick = { graphTab = idx },
                                        shape = SegmentedButtonDefaults.itemShape(idx, tabs.size),
                                        icon = {}
                                    ) {
                                        Text(label, fontSize = 12.sp, maxLines = 1)
                                    }
                                }
                            }

                            if (graphTab == 0) {
                                SpectrogramCanvas(
                                    result = spectralResult,
                                    dbFloor = dbFloor,
                                    palette = palette,
                                    isFullScreen = false
                                )
                            } else {
                                SpectrumRtaView(
                                    result = spectralResult,
                                    dbFloor = dbFloor,
                                    isFullScreen = false
                                )
                            }
                        }
                    }
                }

                NullTestUiState.Idle -> Unit
            }
        }
    }
}

@Composable
private fun NullMetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.padding(end = 8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = QAudioColors.TextSecondary
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MonoReadoutStyle,
            color = QAudioColors.TextPrimary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
