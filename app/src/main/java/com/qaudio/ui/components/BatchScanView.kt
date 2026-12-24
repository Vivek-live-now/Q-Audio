package com.qaudio.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.qaudio.nativebridge.ForensicVerdict
import com.qaudio.ui.BatchScanItem
import com.qaudio.ui.BatchScanUiState
import com.qaudio.ui.theme.MonoReadoutStyle
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale

@Composable
fun BatchScanDialog(
    state: BatchScanUiState,
    onPickFolder: () -> Unit,
    onStopScan: () -> Unit = {},
    onOpenTrack: (BatchScanItem, List<BatchScanItem>) -> Unit,
    onDismiss: () -> Unit
) {
    if (state is BatchScanUiState.Idle) return

    var filterMode by remember { mutableIntStateOf(0) } // 0=All, 1=HiRes, 2=CD, 3=Flagged, 4=Clipped

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BackHandler(enabled = true, onBack = onDismiss)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(QAudioColors.SurfaceGraphite)
                .safeDrawingPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Folder Audit",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = QAudioColors.TextPrimary
                    )
                    val subtitle = when (state) {
                        is BatchScanUiState.Scanning -> "${state.folderName} • Scanning ${state.currentIndex}/${state.totalCount}"
                        is BatchScanUiState.Complete -> "${state.folderName} • ${state.items.size} tracks audited"
                        is BatchScanUiState.Error -> "Scan error"
                        BatchScanUiState.Idle -> ""
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = QAudioColors.LabCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onPickFolder) {
                    Icon(Icons.Default.FolderOpen, contentDescription = "Pick Another Folder", tint = QAudioColors.LabCyan)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = QAudioColors.TextPrimary)
                }
            }

            if (state is BatchScanUiState.Scanning) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val prog = if (state.totalCount > 0) state.currentIndex.toFloat() / state.totalCount else 0f
                        LinearProgressIndicator(
                            progress = { prog.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = QAudioColors.LabCyan,
                            trackColor = QAudioColors.SurfaceContainer
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = state.currentFile,
                            style = MaterialTheme.typography.labelSmall,
                            color = QAudioColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(onClick = onStopScan) {
                        Text("Stop", color = QAudioColors.StatusDanger, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (state is BatchScanUiState.Error) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = state.message,
                        color = QAudioColors.StatusDanger,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                val allItems = when (state) {
                    is BatchScanUiState.Scanning -> state.items
                    is BatchScanUiState.Complete -> state.items
                    else -> emptyList()
                }

                val hiresCount = remember(allItems) {
                    allItems.count { it.verdict == ForensicVerdict.TRUE_HIRES }
                }
                val cdCount = remember(allItems) {
                    allItems.count { it.verdict == ForensicVerdict.CD_QUALITY }
                }
                val flaggedCount = remember(allItems) {
                    allItems.count {
                        it.verdict == ForensicVerdict.UPSAMPLED_CD ||
                            it.verdict == ForensicVerdict.LOSSY_TRANSCODE ||
                            it.verdict == ForensicVerdict.FAKE_24BIT
                    }
                }
                val clippedCount = remember(allItems) {
                    allItems.count { it.clippedSamples > 0 || it.truePeakDbtp > 0.0f }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        0 to "All (${allItems.size})",
                        1 to "Hi-Res ($hiresCount)",
                        2 to "CD ($cdCount)",
                        3 to "Flagged ($flaggedCount)",
                        4 to "Clip ($clippedCount)"
                    ).forEach { (idx, lbl) ->
                        FilterChip(
                            selected = filterMode == idx,
                            onClick = { filterMode = idx },
                            label = { Text(lbl, fontSize = 11.sp, maxLines = 1, softWrap = false) }
                        )
                    }
                }

                val shownItems = remember(allItems, filterMode) {
                    when (filterMode) {
                        1 -> allItems.filter { it.verdict == ForensicVerdict.TRUE_HIRES }
                        2 -> allItems.filter { it.verdict == ForensicVerdict.CD_QUALITY }
                        3 -> allItems.filter {
                            it.verdict == ForensicVerdict.UPSAMPLED_CD ||
                                it.verdict == ForensicVerdict.LOSSY_TRANSCODE ||
                                it.verdict == ForensicVerdict.FAKE_24BIT
                        }
                        4 -> allItems.filter { it.clippedSamples > 0 || it.truePeakDbtp > 0.0f }
                        else -> allItems
                    }
                }

                if (shownItems.isEmpty() && allItems.isNotEmpty()) {
                    val emptyLabel = when (filterMode) {
                        1 -> "No True Hi-Res tracks in this folder."
                        2 -> "No CD Quality tracks in this folder."
                        3 -> "No flagged tracks in this folder."
                        4 -> "No clipped or intersample-over tracks in this folder."
                        else -> "No tracks match this filter."
                    }
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = emptyLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = QAudioColors.TextSecondary
                        )
                    }
                } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(shownItems, key = { it.uri.toString() }) { item ->
                        val vColor = when (item.verdict) {
                            ForensicVerdict.TRUE_HIRES, ForensicVerdict.CD_QUALITY -> QAudioColors.LabTeal
                            ForensicVerdict.UPSAMPLED_CD, ForensicVerdict.INCONCLUSIVE -> QAudioColors.StatusWarning
                            ForensicVerdict.LOSSY_TRANSCODE, ForensicVerdict.FAKE_24BIT -> QAudioColors.StatusDanger
                        }
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenTrack(item, allItems) },
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                            colors = CardDefaults.cardColors(containerColor = QAudioColors.SurfaceContainer)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = item.fileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = QAudioColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(vColor.copy(alpha = 0.18f))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = item.verdict.label,
                                            color = vColor,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    val codecLower = item.codecName.lowercase(Locale.US)
                                    val isLossyHint = codecLower.startsWith("mp3") || codecLower == "aac" ||
                                        codecLower == "opus" || codecLower == "vorbis" || codecLower.startsWith("wm")
                                    Text(
                                        text = if (isLossyHint) {
                                            String.format(
                                                Locale.US,
                                                "%s • %.1fk • Lossy • Cut %.1fk",
                                                item.codecName.uppercase(Locale.US),
                                                item.sampleRate / 1000f,
                                                item.detectedCutoffHz / 1000f
                                            )
                                        } else {
                                            String.format(
                                                Locale.US,
                                                "%s • %.1fk • %d/%db • Cut %.1fk",
                                                item.codecName.uppercase(Locale.US),
                                                item.sampleRate / 1000f,
                                                item.effectiveBits,
                                                item.containerBits,
                                                item.detectedCutoffHz / 1000f
                                            )
                                        },
                                        style = MonoReadoutStyle,
                                        fontSize = 11.sp,
                                        color = QAudioColors.TextSecondary
                                    )
                                    Text(
                                        text = formatFileSizeCompact(item.fileSizeBytes),
                                        style = MonoReadoutStyle,
                                        fontSize = 11.sp,
                                        color = QAudioColors.LabCyan
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "%.1f LUFS • DR%d • %+.2f dBTP",
                                            item.integratedLufs,
                                            item.drScore,
                                            item.truePeakDbtp
                                        ),
                                        style = MonoReadoutStyle,
                                        fontSize = 11.sp,
                                        color = QAudioColors.TextPrimary
                                    )
                                    if (item.clippedSamples > 0) {
                                        Text(
                                            text = "${item.clippedSamples} clips",
                                            style = MonoReadoutStyle,
                                            fontSize = 11.sp,
                                            color = QAudioColors.StatusDanger
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(16.dp)) }
                }
                }
            }
        }
    }
}
