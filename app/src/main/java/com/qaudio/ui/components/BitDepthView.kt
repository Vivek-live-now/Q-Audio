package com.qaudio.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.ui.theme.MonoReadoutStyle
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale

@Composable
fun BitDepthView(
    result: NativeAnalysisResult,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = QAudioColors.SurfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "PCM Bit-Activity (${result.effectiveBits}-bit active / ${result.containerBits}-bit container)",
                style = MaterialTheme.typography.titleSmall,
                color = QAudioColors.TextPrimary
            )
            Spacer(modifier = Modifier.height(12.dp))

            val bits = result.containerBits.coerceIn(8, 32)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(QAudioColors.ViewportBlack)
                    .padding(12.dp)
            ) {
                val barW = size.width / bits
                for (b in 0 until bits) {
                    val act = result.bitActivity.getOrElse(b) { 0f }.coerceIn(0f, 1f)
                    val h = (size.height * act).coerceAtLeast(3f)
                    val color = if (act > 0.01f) QAudioColors.LabCyan else QAudioColors.StatusDanger.copy(alpha = 0.4f)
                    drawRect(
                        color = color,
                        topLeft = Offset(b * barW + 2f, size.height - h),
                        size = Size((barW - 4f).coerceAtLeast(2f), h)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("LSB (Bit 1)", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
                Text(
                    text = if (result.isFake24Bit) "Zero-padded 16-bit detected" else "Normal LSB entropy",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (result.isFake24Bit) QAudioColors.StatusDanger else QAudioColors.LabTeal
                )
                Text("MSB (Bit $bits)", style = MaterialTheme.typography.labelSmall, color = QAudioColors.TextSecondary)
            }
        }
    }
}

@Composable
fun SpectrumRtaView(
    result: NativeAnalysisResult,
    dbFloor: Float = -110f,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(260.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(QAudioColors.ViewportBlack)
            .padding(12.dp)
    ) {
        val peak = result.peakSpectrumDb
        val mean = result.meanSpectrumDb
        if (peak.isEmpty()) return@Canvas

        val range = (0f - dbFloor).coerceAtLeast(10f)
        val peakPath = Path()
        val meanPath = Path()

        val step = (peak.size / 256).coerceAtLeast(1)
        var first = true
        for (i in peak.indices step step) {
            val x = (i.toFloat() / (peak.size - 1)) * size.width
            val pNorm = ((peak[i] - dbFloor) / range).coerceIn(0f, 1f)
            val mNorm = ((mean.getOrElse(i) { dbFloor } - dbFloor) / range).coerceIn(0f, 1f)
            val py = size.height * (1f - pNorm)
            val my = size.height * (1f - mNorm)
            if (first) {
                peakPath.moveTo(x, py)
                meanPath.moveTo(x, my)
                first = false
            } else {
                peakPath.lineTo(x, py)
                meanPath.lineTo(x, my)
            }
        }

        drawPath(peakPath, color = QAudioColors.LabCyan, style = Stroke(width = 2.5f))
        drawPath(meanPath, color = QAudioColors.LabTeal.copy(alpha = 0.7f), style = Stroke(width = 2f))
    }
}

@Composable
fun MetadataPanel(
    result: NativeAnalysisResult,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = QAudioColors.SurfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MetaRow("Container", result.containerFormat)
            MetaRow("Codec", result.codecName)
            MetaRow("Channels", "${result.channels}")
            MetaRow("Duration", String.format(Locale.US, "%.1f sec", result.durationSeconds))
            MetaRow("Bitrate", if (result.bitRate > 0) "${result.bitRate / 1000} kbps" else "VBR / Lossless")
            MetaRow("Encoder Tag", result.encoderTag.ifBlank { "None" })
        }
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = QAudioColors.TextSecondary)
        Text(value, style = MonoReadoutStyle, color = QAudioColors.TextPrimary)
    }
}
