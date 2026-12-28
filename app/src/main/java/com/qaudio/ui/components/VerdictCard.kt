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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    onAnalyzeNewFile: (() -> Unit)? = null,
    onCompareNullTest: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val dynTheme = LocalDynamicLabTheme.current
    var showConfidenceSheet by remember(result) { mutableStateOf(false) }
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(statusColor.copy(alpha = 0.18f))
                            .glossaryTrigger("cutoff")
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = result.verdict.label,
                            color = statusColor,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    ConfidenceBadge(
                        confidence = result.confidence,
                        accent = dynTheme.accent,
                        onClick = { showConfidenceSheet = true }
                    )

                    if (result.isPadded24BitCd) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(QAudioColors.StatusWarning.copy(alpha = 0.16f))
                                .glossaryTrigger("padded_24bit")
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "PAD 24b",
                                color = QAudioColors.StatusWarning,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (result.flacMd5Status == 2) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(QAudioColors.StatusDanger.copy(alpha = 0.2f))
                                .glossaryTrigger("flac_md5")
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "MD5 ERR",
                                color = QAudioColors.StatusDanger,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (queueTotal > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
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
                } else if (result.fileSizeBytes > 0L) {
                    Text(
                        text = formatFileSizeCompact(result.fileSizeBytes),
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
                    value = if (result.isLosslessCodec) "${result.effectiveBits}/${result.containerBits}-bit" else "— (Lossy)",
                    glossaryKey = "true_bits"
                )
                MetricCell(
                    label = "CUTOFF",
                    value = String.format(Locale.US, "%.1f kHz", result.detectedCutoffHz / 1000f),
                    glossaryKey = "cutoff"
                )
                MetricCell(
                    label = "CODEC",
                    value = result.friendlyCodecName.substringBefore(" · "),
                    glossaryKey = "codec"
                )
            }

            if (onAnalyzeNewFile != null || onCompareNullTest != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onAnalyzeNewFile != null) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(dynTheme.accent.copy(alpha = 0.14f))
                                .border(1.dp, dynTheme.accent.copy(alpha = 0.34f), RoundedCornerShape(12.dp))
                                .clickable { onAnalyzeNewFile() }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.AudioFile,
                                contentDescription = null,
                                tint = dynTheme.accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Analyze File",
                                style = MaterialTheme.typography.labelMedium,
                                color = dynTheme.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (onCompareNullTest != null) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(dynTheme.secondaryAccent.copy(alpha = 0.16f))
                                .border(1.dp, dynTheme.secondaryAccent.copy(alpha = 0.34f), RoundedCornerShape(12.dp))
                                .clickable { onCompareNullTest() }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CompareArrows,
                                contentDescription = null,
                                tint = dynTheme.secondaryAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Null Test",
                                style = MaterialTheme.typography.labelMedium,
                                color = dynTheme.secondaryAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    if (showConfidenceSheet) {
        ConfidenceBreakdownSheet(
            result = result,
            statusColor = statusColor,
            onDismiss = { showConfidenceSheet = false }
        )
    }
}

@Composable
private fun ConfidenceBadge(
    confidence: Float,
    accent: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(QAudioColors.ViewportBlack.copy(alpha = 0.72f))
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = String.format(Locale.US, "%.0f%% conf", confidence * 100f),
            style = MonoReadoutStyle,
            fontSize = 11.sp,
            color = QAudioColors.TextPrimary
        )
        Icon(
            imageVector = Icons.Default.Info,
            contentDescription = "Explain forensic confidence score",
            tint = accent,
            modifier = Modifier.size(13.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfidenceBreakdownSheet(
    result: NativeAnalysisResult,
    statusColor: Color,
    onDismiss: () -> Unit
) {
    val dynTheme = LocalDynamicLabTheme.current
    val rows = remember(result) {
        result.confidenceFactorRows.ifEmpty {
            listOf(
                Triple(
                    "Codec Classification",
                    if (result.isLosslessCodec) "Lossless (${result.codecName.uppercase(Locale.US)})"
                    else "Lossy (${result.codecName.uppercase(Locale.US)})",
                    "Evaluated from stream header codec type."
                ),
                Triple(
                    "Detected Ceiling",
                    String.format(Locale.US, "%.1f kHz", result.detectedCutoffHz / 1000f),
                    "Highest active spectral band above adaptive cutoff floor."
                ),
                Triple(
                    "PCM Bit Activity",
                    if (result.isLosslessCodec) "${result.effectiveBits}/${result.containerBits}-bit" else "N/A (lossy)",
                    when {
                        !result.isLosslessCodec -> "Lossy codec has no native PCM bit depth."
                        result.isFake24Bit -> "Lower 8 LSBs inactive (padded 16-bit)."
                        else -> "Active LSB entropy verified."
                    }
                )
            )
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = QAudioColors.SurfaceContainer
    ) {
        TransparentSheetNavigationBar()
        val navBottom = sheetNavigationBarBottomPadding()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp + navBottom),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(statusColor.copy(alpha = 0.18f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = result.verdict.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusColor
                    )
                }
                Text(
                    text = String.format(Locale.US, "Heuristic Score: %.0f%%", result.confidence * 100f),
                    style = MonoReadoutStyle,
                    fontWeight = FontWeight.Bold,
                    color = dynTheme.accent
                )
            }

            Text(
                text = "What Contributed to This Score",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = QAudioColors.TextPrimary
            )

            // Explicit non-probabilistic calibration disclaimer
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, QAudioColors.StatusWarning.copy(alpha = 0.45f)),
                colors = CardDefaults.cardColors(containerColor = QAudioColors.StatusWarning.copy(alpha = 0.10f))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = QAudioColors.StatusWarning,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "Heuristic Indicator — Not a Calibrated Probability",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = QAudioColors.StatusWarning
                        )
                        Text(
                            text = "This percentage is a deterministic rule weight reflecting how strongly DSP thresholds matched a forensic pattern—not a statistical probability of studio authenticity. Dark mixes, warm analog tape masters, or soft solo instruments can roll off naturally below ultrasonic thresholds.",
                            style = MaterialTheme.typography.bodySmall,
                            color = QAudioColors.TextPrimary
                        )
                    }
                }
            }

            Text(
                text = "MEASURED INPUTS & DECISION GATES",
                style = MaterialTheme.typography.labelSmall,
                color = QAudioColors.TextSecondary
            )

            rows.forEach { (metric, value, note) ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = QAudioColors.ViewportBlack)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = metric,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = QAudioColors.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = value,
                                style = MonoReadoutStyle,
                                fontSize = 12.sp,
                                color = dynTheme.secondaryAccent
                            )
                        }
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodySmall,
                            color = QAudioColors.TextSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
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
