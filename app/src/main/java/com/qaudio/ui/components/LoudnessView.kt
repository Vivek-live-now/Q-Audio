package com.qaudio.ui.components

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.ui.theme.MonoReadoutStyle
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale

@Composable
fun LoudnessView(
    result: NativeAnalysisResult,
    isFullScreen: Boolean = false,
    modifier: Modifier = Modifier
) {
    val drColor = when {
        result.drScore >= 10 -> QAudioColors.LabTeal
        result.drScore >= 6 -> QAudioColors.StatusWarning
        else -> QAudioColors.StatusDanger
    }
    val tpColor = if (result.truePeakDbtp > 0.0f) QAudioColors.StatusDanger else QAudioColors.LabTeal

    val rootMod = if (isFullScreen) {
        modifier
            .fillMaxSize()
            .background(QAudioColors.SurfaceGraphite)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    } else {
        modifier.fillMaxWidth()
    }

    Column(modifier = rootMod, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = QAudioColors.SurfaceContainer)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "EBU R128 / ITU-R BS.1770-4 Loudness & Dynamics",
                    style = MaterialTheme.typography.titleSmall,
                    color = QAudioColors.TextPrimary
                )
                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("INTEGRATED", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
                        Text(
                            text = String.format(Locale.US, "%.1f LUFS", result.integratedLufs),
                            style = MonoReadoutStyle,
                            fontSize = 20.sp,
                            color = QAudioColors.LabCyan
                        )
                    }
                    Column {
                        Text("TRUE PEAK", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
                        Text(
                            text = String.format(Locale.US, "%+.2f dBTP", result.truePeakDbtp),
                            style = MonoReadoutStyle,
                            fontSize = 20.sp,
                            color = tpColor
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(drColor.copy(alpha = 0.18f))
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("DR", style = MaterialTheme.typography.labelSmall, color = drColor)
                            Text(
                                text = "DR${result.drScore}",
                                style = MonoReadoutStyle,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = drColor
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Integrated LUFS Meter Bar (-40 .. 0 LUFS, with -14 LUFS target marker)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(QAudioColors.ViewportBlack)
                ) {
                    val norm = ((result.integratedLufs + 40f) / 40f).coerceIn(0f, 1f)
                    val barColor = when {
                        result.integratedLufs > -9f -> QAudioColors.StatusDanger
                        result.integratedLufs > -13f -> QAudioColors.StatusWarning
                        else -> QAudioColors.LabCyan
                    }
                    drawRect(
                        color = barColor,
                        topLeft = Offset.Zero,
                        size = Size(size.width * norm, size.height)
                    )
                    // -14 LUFS streaming reference marker
                    val refX = size.width * ((-14f + 40f) / 40f)
                    drawLine(
                        color = Color.White.copy(alpha = 0.85f),
                        start = Offset(refX, 0f),
                        end = Offset(refX, size.height),
                        strokeWidth = 2.dp.toPx()
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("-40 LUFS", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
                    Text("-14 Ref", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
                    Text("0 LUFS", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = QAudioColors.SurfaceContainer)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LoudnessRow("Max Short-Term (3s)", String.format(Locale.US, "%.1f LUFS", result.maxShortTermLufs))
                LoudnessRow("Loudness Range (LRA)", String.format(Locale.US, "%.1f LU", result.loudnessRangeLu))
                LoudnessRow("Sample Peak", String.format(Locale.US, "%.2f dBFS", result.samplePeakDbfs))
                LoudnessRow("Average RMS", String.format(Locale.US, "%.2f dBFS", result.rmsDbfs))
                LoudnessRow("Crest Factor", String.format(Locale.US, "%.1f dB", result.crestFactorDb))
                LoudnessRow(
                    label = "Clipped Samples",
                    value = "${result.clippedSamples}",
                    valueColor = if (result.clippedSamples > 0) QAudioColors.StatusDanger else QAudioColors.LabTeal
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    color = QAudioColors.GridLine
                )
                Text(
                    text = "Per-channel Stats",
                    style = MaterialTheme.typography.labelMedium,
                    color = QAudioColors.LabCyan
                )
                LoudnessRow(
                    label = if (result.channels >= 2) "Ch 1 (Left)" else "Channel 1",
                    value = String.format(
                        Locale.US,
                        "P %.1f / R %.1f / DR%d",
                        result.ch1PeakDbfs,
                        result.ch1RmsDbfs,
                        result.ch1DrScore
                    )
                )
                if (result.channels >= 2) {
                    LoudnessRow(
                        label = "Ch 2 (Right)",
                        value = String.format(
                            Locale.US,
                            "P %.1f / R %.1f / DR%d",
                            result.ch2PeakDbfs,
                            result.ch2RmsDbfs,
                            result.ch2DrScore
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun LoudnessRow(
    label: String,
    value: String,
    valueColor: Color = QAudioColors.TextPrimary
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = QAudioColors.TextSecondary)
        Text(value, style = MonoReadoutStyle, color = valueColor)
    }
}
