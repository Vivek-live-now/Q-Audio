package com.qaudio.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qaudio.nativebridge.ForensicVerdict
import com.qaudio.nativebridge.NativeAnalysisResult
import com.qaudio.ui.theme.LocalDynamicLabTheme
import com.qaudio.ui.theme.MonoReadoutStyle
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale

@Composable
fun VerdictCard(
    fileName: String,
    result: NativeAnalysisResult,
    albumArt: ImageBitmap? = null,
    trackTitle: String? = null,
    trackArtist: String? = null,
    queueIndex: Int = 0,
    queueTotal: Int = 1,
    isPlaying: Boolean = false,
    onPreviousTrack: (() -> Unit)? = null,
    onNextTrack: (() -> Unit)? = null,
    onCompareNullTest: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val dynTheme = LocalDynamicLabTheme.current
    val statusColor = when (result.verdict) {
        ForensicVerdict.TRUE_HIRES, ForensicVerdict.CD_QUALITY -> QAudioColors.LabTeal
        ForensicVerdict.UPSAMPLED_CD, ForensicVerdict.INCONCLUSIVE -> QAudioColors.StatusWarning
        ForensicVerdict.LOSSY_TRANSCODE, ForensicVerdict.FAKE_24BIT -> QAudioColors.StatusDanger
    }

    val pulseScale = if (isPlaying) {
        val inf = rememberInfiniteTransition(label = "artPulse")
        val v by inf.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.04f,
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "scale"
        )
        v
    } else {
        1.0f
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                listOf(
                    dynTheme.accent.copy(alpha = 0.34f),
                    dynTheme.secondaryAccent.copy(alpha = 0.24f),
                    Color.White.copy(alpha = 0.08f)
                )
            )
        ),
        colors = CardDefaults.cardColors(containerColor = dynTheme.cardSurface)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(statusColor.copy(alpha = 0.18f))
                        .glossaryTrigger("cutoff")
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = result.verdict.label,
                        color = statusColor,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (queueTotal > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (result.fileSizeBytes > 0L) {
                            Text(
                                text = formatFileSizeCompact(result.fileSizeBytes),
                                style = MonoReadoutStyle,
                                fontSize = 11.sp,
                                color = QAudioColors.TextSecondary,
                                modifier = Modifier.padding(end = 6.dp)
                            )
                        }
                        IconButton(
                            onClick = { onPreviousTrack?.invoke() },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipPrevious,
                                contentDescription = "Previous Track",
                                tint = QAudioColors.TextPrimary
                            )
                        }
                        Text(
                            text = "${queueIndex + 1}/$queueTotal",
                            style = MonoReadoutStyle,
                            fontSize = 12.sp,
                            color = dynTheme.accent
                        )
                        IconButton(
                            onClick = { onNextTrack?.invoke() },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = "Next Track",
                                tint = QAudioColors.TextPrimary
                            )
                        }
                    }
                } else {
                    Text(
                        text = buildString {
                            if (result.fileSizeBytes > 0L) {
                                append(formatFileSizeCompact(result.fileSizeBytes))
                                append(" • ")
                            }
                            append(String.format(Locale.US, "%.0f%% conf", result.confidence * 100f))
                        },
                        style = MonoReadoutStyle,
                        fontSize = 12.sp,
                        color = QAudioColors.TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (albumArt != null) {
                    Image(
                        bitmap = albumArt,
                        contentDescription = "Album Art",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(54.dp)
                            .scale(pulseScale)
                            .clip(RoundedCornerShape(12.dp))
                            .then(
                                if (isPlaying) {
                                    Modifier.border(1.5.dp, dynTheme.accent.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                                } else {
                                    Modifier
                                }
                            )
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = trackTitle?.takeIf { it.isNotBlank() } ?: fileName,
                        style = MaterialTheme.typography.titleMedium,
                        color = QAudioColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!trackArtist.isNullOrBlank()) {
                        Text(
                            text = trackArtist,
                            style = MaterialTheme.typography.bodySmall,
                            color = dynTheme.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = result.explanation,
                        style = MaterialTheme.typography.bodySmall,
                        color = QAudioColors.TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MetricCell(
                    label = "SAMPLE RATE",
                    value = String.format(Locale.US, "%.1f kHz", result.sampleRate / 1000f),
                    glossaryKey = "sample_rate"
                )
                MetricCell(
                    label = "TRUE BITS",
                    value = "${result.effectiveBits}/${result.containerBits}-bit",
                    glossaryKey = "true_bits"
                )
                MetricCell(
                    label = "CUTOFF",
                    value = String.format(Locale.US, "%.1f kHz", result.detectedCutoffHz / 1000f),
                    glossaryKey = "cutoff"
                )
                MetricCell(
                    label = "CODEC",
                    value = result.codecName.uppercase(Locale.US),
                    glossaryKey = "codec"
                )
            }

            if (onCompareNullTest != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(dynTheme.secondaryAccent.copy(alpha = 0.16f))
                        .border(1.dp, dynTheme.secondaryAccent.copy(alpha = 0.34f), RoundedCornerShape(12.dp))
                        .clickable { onCompareNullTest() }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CompareArrows,
                        contentDescription = null,
                        tint = dynTheme.secondaryAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Compare with another file (Null Test)",
                        style = MaterialTheme.typography.labelLarge,
                        color = dynTheme.secondaryAccent
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricCell(label: String, value: String, glossaryKey: String? = null) {
    Column(
        modifier = if (glossaryKey != null) Modifier.glossaryTrigger(glossaryKey) else Modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = QAudioColors.TextSecondary
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            style = MonoReadoutStyle,
            color = QAudioColors.TextPrimary
        )
    }
}
