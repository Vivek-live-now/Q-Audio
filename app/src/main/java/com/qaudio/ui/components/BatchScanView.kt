package com.qaudio.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewHeadline
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.qaudio.nativebridge.ForensicVerdict
import com.qaudio.ui.BatchScanItem
import com.qaudio.ui.BatchScanUiState
import com.qaudio.ui.SkippedScanItem
import com.qaudio.ui.export.SavedReportMeta
import com.qaudio.ui.theme.MonoReadoutStyle
import com.qaudio.ui.theme.QAudioColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class BatchSortMode(val label: String) {
    WORST_FIRST("Worst First"),
    NAME("Name"),
    LOWEST_DR("Lowest DR"),
    LOUDEST_LUFS("Loudest"),
    TRUE_PEAK("True Peak"),
    MOST_CLIPS("Most Clips"),
    LOWEST_CUTOFF("Cutoff Hz"),
    LARGEST_SIZE("File Size")
}

fun verdictSeverityRank(verdict: ForensicVerdict): Int = when (verdict) {
    ForensicVerdict.LOSSY_TRANSCODE -> 0
    ForensicVerdict.FAKE_24BIT -> 1
    ForensicVerdict.UPSAMPLED_CD -> 2
    ForensicVerdict.INCONCLUSIVE -> 3
    ForensicVerdict.CD_QUALITY -> 4
    ForensicVerdict.TRUE_HIRES -> 5
}

fun filterBatchItems(
    items: List<BatchScanItem>,
    filterMode: Int,
    query: String
): List<BatchScanItem> {
    val q = query.trim().lowercase(Locale.US)
    return items.filter { item ->
        val matchesTab = when (filterMode) {
            1 -> item.verdict == ForensicVerdict.TRUE_HIRES
            2 -> item.verdict == ForensicVerdict.CD_QUALITY
            3 -> item.verdict == ForensicVerdict.UPSAMPLED_CD ||
                item.verdict == ForensicVerdict.LOSSY_TRANSCODE ||
                item.verdict == ForensicVerdict.FAKE_24BIT
            4 -> item.clippedSamples > 0
            5 -> item.truePeakDbtp > 0.0f
            else -> true
        }
        val matchesQuery = q.isEmpty() ||
            item.fileName.lowercase(Locale.US).contains(q) ||
            item.relativePath.lowercase(Locale.US).contains(q) ||
            item.codecName.lowercase(Locale.US).contains(q)
        matchesTab && matchesQuery
    }
}

fun sortBatchItems(items: List<BatchScanItem>, mode: BatchSortMode): List<BatchScanItem> = when (mode) {
    BatchSortMode.WORST_FIRST -> items.sortedWith(
        compareBy<BatchScanItem> { verdictSeverityRank(it.verdict) }
            .thenByDescending { it.clippedSamples }
            .thenBy { it.fileName.lowercase(Locale.US) }
    )
    BatchSortMode.NAME -> items.sortedWith(
        compareBy({ it.relativePath.lowercase(Locale.US) }, { it.fileName.lowercase(Locale.US) })
    )
    BatchSortMode.LOWEST_DR -> items.sortedWith(
        compareBy<BatchScanItem> { if (it.drScore <= 0) 999 else it.drScore }
            .thenByDescending { it.integratedLufs }
    )
    BatchSortMode.LOUDEST_LUFS -> items.sortedByDescending { it.integratedLufs }
    BatchSortMode.TRUE_PEAK -> items.sortedByDescending { it.truePeakDbtp }
    BatchSortMode.MOST_CLIPS -> items.sortedWith(
        compareByDescending<BatchScanItem> { it.clippedSamples }
            .thenByDescending { it.truePeakDbtp }
    )
    BatchSortMode.LOWEST_CUTOFF -> items.sortedBy { it.detectedCutoffHz }
    BatchSortMode.LARGEST_SIZE -> items.sortedByDescending { it.fileSizeBytes }
}

fun cutoffFraction(detectedCutoffHz: Float, sampleRate: Int): Float {
    val nyquist = (sampleRate / 2f).coerceAtLeast(1f)
    return (detectedCutoffHz / nyquist).coerceIn(0f, 1f)
}

fun formatEtaMs(avgMsPerTrack: Long, remainingCount: Int): String {
    if (avgMsPerTrack <= 0L || remainingCount <= 0) return ""
    val totalSec = ((avgMsPerTrack * remainingCount) / 1000L).coerceAtLeast(1L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return when {
        h > 0 -> "~${h}h ${m}m left"
        m > 0 -> "~${m}m ${s}s left"
        else -> "~${s}s left"
    }
}

private fun filterTabLabel(filterMode: Int): String = when (filterMode) {
    1 -> "Hi-Res"
    2 -> "CD"
    3 -> "Flagged"
    4 -> "Clip"
    5 -> ">0 dBTP"
    6 -> "Skipped"
    else -> "All"
}

private fun verdictAccentColor(verdict: ForensicVerdict): Color = when (verdict) {
    ForensicVerdict.TRUE_HIRES -> QAudioColors.LabTeal
    ForensicVerdict.CD_QUALITY -> QAudioColors.LabCyan
    ForensicVerdict.UPSAMPLED_CD, ForensicVerdict.INCONCLUSIVE -> QAudioColors.StatusWarning
    ForensicVerdict.LOSSY_TRANSCODE, ForensicVerdict.FAKE_24BIT -> QAudioColors.StatusDanger
}

private fun shortFriendlyCodec(rawCodec: String): String {
    val c = rawCodec.trim().lowercase(Locale.US)
    return when {
        c.startsWith("mp3") -> "MP3"
        c == "flac" -> "FLAC"
        c == "alac" -> "ALAC"
        c == "aac" -> "AAC"
        c == "opus" -> "Opus"
        c == "vorbis" -> "OGG"
        c == "ape" -> "APE"
        c == "wavpack" -> "WV"
        c.startsWith("dsd_") -> "DSD"
        c.startsWith("pcm_") -> "PCM"
        c.isBlank() -> "AUDIO"
        else -> rawCodec.uppercase(Locale.US)
    }
}

private fun formatClipsCompact(count: Int): String =
    String.format(Locale.US, "%,d %s", count, if (count == 1) "clip" else "clips")

private fun isLossyCodecHint(item: BatchScanItem): Boolean {
    if (item.isLosslessCodec) return false
    val c = item.codecName.lowercase(Locale.US)
    if (c == "flac" || c == "alac" || c == "ape" || c == "wavpack" ||
        c.startsWith("dsd_") || c.startsWith("pcm_")
    ) {
        return false
    }
    return c.startsWith("mp3") || c == "aac" || c == "opus" || c == "vorbis" || c.startsWith("wm")
}

@Composable
fun BatchScanDialog(
    visible: Boolean,
    showReports: Boolean,
    state: BatchScanUiState,
    savedReports: List<SavedReportMeta>,
    onPickFolder: () -> Unit,
    onPauseScan: () -> Unit = {},
    onResumeScan: () -> Unit = {},
    onStopScan: () -> Unit = {},
    onMinimize: () -> Unit = {},
    onToggleReports: (Boolean) -> Unit = {},
    onOpenReport: (String) -> Unit = {},
    onDeleteReport: (String) -> Unit = {},
    onExportCsv: (folderName: String, filterLabel: String, items: List<BatchScanItem>, skipped: List<SkippedScanItem>) -> Unit = { _, _, _, _ -> },
    onShareMarkdown: (folderName: String, filterLabel: String, items: List<BatchScanItem>, skipped: List<SkippedScanItem>) -> Unit = { _, _, _, _ -> },
    onOpenTrack: (BatchScanItem, List<BatchScanItem>) -> Unit,
    onRunNullTestPair: (BatchScanItem, BatchScanItem) -> Unit = { _, _ -> },
    onDismiss: () -> Unit
) {
    if (!visible) return
    if (!showReports && state is BatchScanUiState.Idle) return

    var filterMode by remember { mutableIntStateOf(0) } // 0=All, 1=HiRes, 2=CD, 3=Flagged, 4=Clip, 5=>0 dBTP, 6=Skipped
    var sortMode by remember { mutableStateOf(BatchSortMode.WORST_FIRST) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var compactMode by remember { mutableStateOf(false) }
    var groupByFolder by remember { mutableStateOf(false) }
    val collapsedFolders = remember { mutableStateMapOf<String, Boolean>() }
    var selectedUris by remember { mutableStateOf<List<String>>(emptyList()) }
    var reportToDelete by remember { mutableStateOf<SavedReportMeta?>(null) }

    val allItems = when (state) {
        is BatchScanUiState.Scanning -> state.items
        is BatchScanUiState.Complete -> state.items
        else -> emptyList()
    }
    val allSkipped = when (state) {
        is BatchScanUiState.Scanning -> state.skippedItems
        is BatchScanUiState.Complete -> state.skippedItems
        else -> emptyList()
    }
    val activeFolderName = when (state) {
        is BatchScanUiState.Scanning -> state.folderName
        is BatchScanUiState.Complete -> state.folderName
        else -> "Folder Audit"
    }

    val filteredItems = remember(allItems, filterMode, searchQuery) {
        filterBatchItems(allItems, filterMode, searchQuery)
    }
    val shownItems = remember(filteredItems, sortMode) {
        sortBatchItems(filteredItems, sortMode)
    }
    val shownSkipped = remember(allSkipped, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        if (q.isEmpty()) allSkipped
        else allSkipped.filter {
            it.fileName.lowercase(Locale.US).contains(q) ||
                it.relativePath.lowercase(Locale.US).contains(q) ||
                it.reason.lowercase(Locale.US).contains(q)
        }
    }

    Dialog(
        onDismissRequest = onMinimize,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BackHandler(enabled = true) {
            when {
                selectedUris.isNotEmpty() -> selectedUris = emptyList()
                showReports && state !is BatchScanUiState.Idle -> onToggleReports(false)
                else -> onMinimize()
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(QAudioColors.SurfaceGraphite)
                .safeDrawingPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showReports && state !is BatchScanUiState.Idle) {
                        IconButton(onClick = { onToggleReports(false) }) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to Audit",
                                tint = QAudioColors.TextPrimary
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = if (showReports && state !is BatchScanUiState.Idle) 0.dp else 8.dp)
                    ) {
                        Text(
                            text = if (showReports) "Saved Audit Reports" else "Folder Audit",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = QAudioColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = if (showReports) {
                            "${savedReports.size} saved report${if (savedReports.size == 1) "" else "s"} • tap to reopen"
                        } else when (state) {
                            is BatchScanUiState.Scanning -> when {
                                state.isDiscovering -> "${state.folderName} • Finding files (${state.discoveredCount})"
                                state.isPaused -> "${state.folderName} • Paused at ${state.currentIndex}/${state.totalCount}"
                                else -> "${state.folderName} • Scanning ${state.currentIndex}/${state.totalCount}"
                            }
                            is BatchScanUiState.Complete -> {
                                val tag = if (state.isPartial) "Partial" else "Complete"
                                val dateStr = if (state.savedAtMs > 0L) {
                                    " • ${formatShortDate(state.savedAtMs)}"
                                } else ""
                                "${state.folderName} • ${state.items.size} tracks ($tag)$dateStr"
                            }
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

                    if (!showReports && state !is BatchScanUiState.Error) {
                        IconButton(onClick = { showSearch = !showSearch; if (!showSearch) searchQuery = "" }) {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = "Search",
                                tint = if (showSearch) QAudioColors.LabCyan else QAudioColors.TextSecondary
                            )
                        }
                    }
                    if (showReports) {
                        IconButton(onClick = onPickFolder) {
                            Icon(Icons.Default.FolderOpen, contentDescription = "Scan Folder", tint = QAudioColors.LabCyan)
                        }
                    }
                    IconButton(onClick = onMinimize) {
                        Icon(
                            Icons.Default.KeyboardArrowDown,
                            contentDescription = "Minimize",
                            tint = QAudioColors.TextPrimary
                        )
                    }
                    Box {
                        IconButton(onClick = { showMoreMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Audit Menu", tint = QAudioColors.TextPrimary)
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Audit Another Folder") },
                                leadingIcon = { Icon(Icons.Default.FolderOpen, null, tint = QAudioColors.LabCyan) },
                                onClick = { showMoreMenu = false; onPickFolder() }
                            )
                            DropdownMenuItem(
                                text = { Text(if (showReports) "Back to Active Audit" else "Saved Reports (${savedReports.size})") },
                                leadingIcon = { Icon(Icons.Default.History, null, tint = QAudioColors.LabTeal) },
                                enabled = !showReports || state !is BatchScanUiState.Idle,
                                onClick = {
                                    showMoreMenu = false
                                    onToggleReports(!showReports)
                                }
                            )
                            if (!showReports && allItems.isNotEmpty()) {
                                val exportLabel = filterTabLabel(filterMode)
                                val exportList = if (filterMode == 6) emptyList() else shownItems
                                val exportSkipped = if (filterMode == 0 || filterMode == 6) shownSkipped else emptyList()
                                DropdownMenuItem(
                                    text = { Text("Save CSV ($exportLabel)") },
                                    leadingIcon = { Icon(Icons.Default.Download, null, tint = QAudioColors.LabCyan) },
                                    onClick = {
                                        showMoreMenu = false
                                        onExportCsv(activeFolderName, exportLabel, exportList, exportSkipped)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Share Report ($exportLabel)") },
                                    leadingIcon = { Icon(Icons.Default.Share, null, tint = QAudioColors.TextPrimary) },
                                    onClick = {
                                        showMoreMenu = false
                                        onShareMarkdown(activeFolderName, exportLabel, exportList, exportSkipped)
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (state is BatchScanUiState.Scanning) "Stop & Clear Audit" else "Close & Clear Audit",
                                        color = QAudioColors.StatusDanger
                                    )
                                },
                                leadingIcon = { Icon(Icons.Default.Close, null, tint = QAudioColors.StatusDanger) },
                                onClick = { showMoreMenu = false; onDismiss() }
                            )
                        }
                    }
                }

                if (showReports) {
                    SavedReportsList(
                        reports = savedReports,
                        onOpenReport = onOpenReport,
                        onRequestDelete = { reportToDelete = it },
                        onPickFolder = onPickFolder,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    // Live Scanning Banner
                    if (state is BatchScanUiState.Scanning) {
                        LiveScanBanner(
                            state = state,
                            onPause = onPauseScan,
                            onResume = onResumeScan,
                            onStop = onStopScan
                        )
                    }

                    if (state is BatchScanUiState.Error) {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = state.message,
                                    color = QAudioColors.StatusDanger,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Button(
                                    onClick = onPickFolder,
                                    colors = ButtonDefaults.buttonColors(containerColor = QAudioColors.LabCyan)
                                ) {
                                    Text("Choose Another Folder", color = QAudioColors.SurfaceGraphite)
                                }
                            }
                        }
                    } else {
                        // Optional Search Field
                        if (showSearch) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search file, subfolder, or codec...", fontSize = 13.sp) },
                                singleLine = true,
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Default.Close, contentDescription = "Clear search", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = QAudioColors.LabCyan,
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                                    focusedTextColor = QAudioColors.TextPrimary,
                                    unfocusedTextColor = QAudioColors.TextPrimary
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 4.dp)
                            )
                        }

                        // Filter Chips
                        val hiresCount = remember(allItems) { allItems.count { it.verdict == ForensicVerdict.TRUE_HIRES } }
                        val cdCount = remember(allItems) { allItems.count { it.verdict == ForensicVerdict.CD_QUALITY } }
                        val flaggedCount = remember(allItems) {
                            allItems.count {
                                it.verdict == ForensicVerdict.UPSAMPLED_CD ||
                                    it.verdict == ForensicVerdict.LOSSY_TRANSCODE ||
                                    it.verdict == ForensicVerdict.FAKE_24BIT
                            }
                        }
                        val clippedCount = remember(allItems) {
                            allItems.count { it.clippedSamples > 0 }
                        }
                        val tpOverCount = remember(allItems) {
                            allItems.count { it.truePeakDbtp > 0.0f }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val chips = buildList {
                                add(0 to "All (${allItems.size})")
                                add(1 to "Hi-Res ($hiresCount)")
                                add(2 to "CD ($cdCount)")
                                add(3 to "Flagged ($flaggedCount)")
                                add(4 to "Clip ($clippedCount)")
                                add(5 to ">0 dBTP ($tpOverCount)")
                                if (allSkipped.isNotEmpty()) {
                                    add(6 to "Skipped (${allSkipped.size})")
                                }
                            }
                            chips.forEach { (idx, lbl) ->
                                FilterChip(
                                    selected = filterMode == idx,
                                    onClick = { filterMode = idx },
                                    label = { Text(lbl, fontSize = 11.sp, maxLines = 1, softWrap = false) }
                                )
                            }
                        }

                        // Sort / Group / Density Toolbar
                        if (filterMode != 6 && allItems.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box {
                                    FilterChip(
                                        selected = false,
                                        onClick = { showSortMenu = true },
                                        leadingIcon = {
                                            Icon(Icons.Default.Sort, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        label = { Text(sortMode.label, fontSize = 11.sp, maxLines = 1) }
                                    )
                                    DropdownMenu(
                                        expanded = showSortMenu,
                                        onDismissRequest = { showSortMenu = false }
                                    ) {
                                        BatchSortMode.entries.forEach { mode ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        mode.label,
                                                        fontWeight = if (mode == sortMode) FontWeight.Bold else FontWeight.Normal,
                                                        color = if (mode == sortMode) QAudioColors.LabCyan else QAudioColors.TextPrimary
                                                    )
                                                },
                                                onClick = {
                                                    sortMode = mode
                                                    showSortMenu = false
                                                }
                                            )
                                        }
                                    }
                                }

                                val hasSubfolders = remember(allItems) { allItems.any { it.relativePath.isNotBlank() } }
                                if (hasSubfolders) {
                                    FilterChip(
                                        selected = groupByFolder,
                                        onClick = { groupByFolder = !groupByFolder },
                                        leadingIcon = {
                                            Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(15.dp))
                                        },
                                        label = { Text("Folders", fontSize = 11.sp, maxLines = 1) }
                                    )
                                }

                                Spacer(modifier = Modifier.weight(1f))

                                IconButton(
                                    onClick = { compactMode = !compactMode },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = if (compactMode) Icons.Default.ViewAgenda else Icons.Default.ViewHeadline,
                                        contentDescription = if (compactMode) "Rich Card View" else "Compact List View",
                                        tint = QAudioColors.LabCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        // List Content
                        val bottomBarPadding = if (selectedUris.isNotEmpty()) 76.dp else 16.dp
                        if (filterMode == 6) {
                            if (shownSkipped.isEmpty()) {
                                EmptyAuditHint("No skipped files match your search.", Modifier.weight(1f))
                            } else {
                                LazyColumn(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(shownSkipped, key = { "${it.uri}_${it.fileName}" }) { sk ->
                                        SkippedItemCard(sk)
                                    }
                                    item { Spacer(modifier = Modifier.height(16.dp)) }
                                }
                            }
                        } else if (shownItems.isEmpty() && allItems.isNotEmpty()) {
                            val emptyLabel = when {
                                searchQuery.isNotBlank() -> "No tracks match \"$searchQuery\"."
                                filterMode == 1 -> "No True Hi-Res tracks in this folder."
                                filterMode == 2 -> "No CD Quality tracks in this folder."
                                filterMode == 3 -> "No flagged tracks in this folder."
                                filterMode == 4 -> "No tracks with digital sample clipping."
                                filterMode == 5 -> "No tracks exceeding 0.0 dBTP."
                                else -> "No tracks match this filter."
                            }
                            EmptyAuditHint(emptyLabel, Modifier.weight(1f))
                        } else {
                            val grouped = remember(shownItems, groupByFolder) {
                                if (!groupByFolder) emptyMap()
                                else shownItems.groupBy { it.relativePath.ifBlank { activeFolderName } }
                                    .toSortedMap(compareBy { it.lowercase(Locale.US) })
                            }
                            val onToggleSelect: (BatchScanItem) -> Unit = { item ->
                                val key = item.uri.toString()
                                selectedUris = if (key in selectedUris) {
                                    selectedUris - key
                                } else {
                                    (selectedUris + key).takeLast(2)
                                }
                            }
                            LazyColumn(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(if (compactMode) 5.dp else 8.dp)
                            ) {
                                if (groupByFolder && grouped.isNotEmpty()) {
                                    grouped.forEach { (folderKey, groupItems) ->
                                        val isCollapsed = collapsedFolders[folderKey] == true
                                        item(key = "hdr_$folderKey") {
                                            FolderGroupHeader(
                                                folderName = folderKey,
                                                items = groupItems,
                                                collapsed = isCollapsed,
                                                onToggle = { collapsedFolders[folderKey] = !isCollapsed }
                                            )
                                        }
                                        if (!isCollapsed) {
                                            items(groupItems, key = { it.uri.toString() }) { item ->
                                                val isSelected = item.uri.toString() in selectedUris
                                                BatchTrackItemRow(
                                                    item = item,
                                                    folderKey = item.relativePath.ifBlank { activeFolderName },
                                                    compact = compactMode,
                                                    selected = isSelected,
                                                    inSelectionMode = selectedUris.isNotEmpty(),
                                                    onClick = {
                                                        if (selectedUris.isNotEmpty()) onToggleSelect(item)
                                                        else onOpenTrack(item, shownItems)
                                                    },
                                                    onLongClick = { onToggleSelect(item) }
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    items(shownItems, key = { it.uri.toString() }) { item ->
                                        val isSelected = item.uri.toString() in selectedUris
                                        BatchTrackItemRow(
                                            item = item,
                                            folderKey = item.relativePath.ifBlank { activeFolderName },
                                            compact = compactMode,
                                            selected = isSelected,
                                            inSelectionMode = selectedUris.isNotEmpty(),
                                            onClick = {
                                                if (selectedUris.isNotEmpty()) onToggleSelect(item)
                                                else onOpenTrack(item, shownItems)
                                            },
                                            onLongClick = { onToggleSelect(item) }
                                        )
                                    }
                                }
                                item { Spacer(modifier = Modifier.height(bottomBarPadding)) }
                            }
                        }
                    }
                }
            }

            // Multi-select Null Test Floating Action Bar
            if (!showReports && selectedUris.isNotEmpty()) {
                val chosenItems = selectedUris.mapNotNull { u -> allItems.firstOrNull { it.uri.toString() == u } }
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF16212C),
                    border = BorderStroke(1.dp, QAudioColors.LabCyan.copy(alpha = 0.55f)),
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (chosenItems.size == 1) "Pick 1 more for Null Test" else "2 tracks selected",
                            style = MaterialTheme.typography.labelMedium,
                            color = QAudioColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (chosenItems.size == 2) {
                            Button(
                                onClick = {
                                    val a = chosenItems[0]
                                    val b = chosenItems[1]
                                    selectedUris = emptyList()
                                    onRunNullTestPair(a, b)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = QAudioColors.LabCyan),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    Icons.Default.CompareArrows,
                                    contentDescription = null,
                                    tint = QAudioColors.SurfaceGraphite,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Null Test", color = QAudioColors.SurfaceGraphite, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                        TextButton(onClick = { selectedUris = emptyList() }) {
                            Text("Clear", color = QAudioColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    reportToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { reportToDelete = null },
            containerColor = QAudioColors.SurfaceContainer,
            title = { Text("Delete Saved Report?", color = QAudioColors.TextPrimary) },
            text = {
                Text(
                    "Remove the saved audit for \"${target.folderName}\" (${target.totalTracks} tracks)?",
                    color = QAudioColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteReport(target.id)
                    reportToDelete = null
                }) {
                    Text("Delete", color = QAudioColors.StatusDanger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { reportToDelete = null }) {
                    Text("Cancel", color = QAudioColors.TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun LiveScanBanner(
    state: BatchScanUiState.Scanning,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit
) {
    val hires = remember(state.items) { state.items.count { it.verdict == ForensicVerdict.TRUE_HIRES } }
    val cd = remember(state.items) { state.items.count { it.verdict == ForensicVerdict.CD_QUALITY } }
    val flagged = remember(state.items) {
        state.items.count {
            it.verdict == ForensicVerdict.UPSAMPLED_CD ||
                it.verdict == ForensicVerdict.LOSSY_TRANSCODE ||
                it.verdict == ForensicVerdict.FAKE_24BIT
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, (if (state.isPaused) QAudioColors.StatusWarning else QAudioColors.LabCyan).copy(alpha = 0.35f)),
        colors = CardDefaults.cardColors(containerColor = QAudioColors.SurfaceContainer)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (state.isDiscovering) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                    color = QAudioColors.LabCyan,
                    trackColor = Color.White.copy(alpha = 0.1f)
                )
            } else {
                val prog = if (state.totalCount > 0) state.currentIndex.toFloat() / state.totalCount else 0f
                LinearProgressIndicator(
                    progress = { prog.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                    color = if (state.isPaused) QAudioColors.StatusWarning else QAudioColors.LabCyan,
                    trackColor = Color.White.copy(alpha = 0.1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val eta = if (!state.isDiscovering && !state.isPaused) {
                        formatEtaMs(state.avgMsPerTrack, (state.totalCount - state.currentIndex).coerceAtLeast(0))
                    } else ""
                    val pct = if (state.totalCount > 0) "${(state.currentIndex * 100) / state.totalCount}%" else ""
                    val statusMeta = when {
                        state.isDiscovering -> "Finding audio files…"
                        state.isPaused -> "PAUSED • $pct"
                        eta.isNotEmpty() -> "$pct • $eta"
                        else -> pct
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = statusMeta,
                            style = MonoReadoutStyle,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (state.isPaused) QAudioColors.StatusWarning else QAudioColors.LabCyan
                        )
                        if (state.items.isNotEmpty()) {
                            Text(
                                text = "$hires HR · $cd CD · $flagged Flg",
                                style = MonoReadoutStyle,
                                fontSize = 10.sp,
                                color = QAudioColors.TextSecondary
                            )
                        }
                    }
                    Text(
                        text = state.currentFile,
                        style = MaterialTheme.typography.labelSmall,
                        color = QAudioColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (!state.isDiscovering) {
                    Surface(
                        onClick = { if (state.isPaused) onResume() else onPause() },
                        shape = RoundedCornerShape(10.dp),
                        color = (if (state.isPaused) QAudioColors.LabTeal else QAudioColors.LabCyan).copy(alpha = 0.18f),
                        border = BorderStroke(
                            1.dp,
                            (if (state.isPaused) QAudioColors.LabTeal else QAudioColors.LabCyan).copy(alpha = 0.5f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (state.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (state.isPaused) "Resume" else "Pause",
                                tint = if (state.isPaused) QAudioColors.LabTeal else QAudioColors.LabCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (state.isPaused) "Resume" else "Pause",
                                color = if (state.isPaused) QAudioColors.LabTeal else QAudioColors.LabCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                TextButton(
                    onClick = onStop,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text("Stop", color = QAudioColors.StatusDanger, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun AuditSummaryCard(
    items: List<BatchScanItem>,
    skippedCount: Int,
    modifier: Modifier = Modifier
) {
    val hiRes = remember(items) { items.count { it.verdict == ForensicVerdict.TRUE_HIRES } }
    val cd = remember(items) { items.count { it.verdict == ForensicVerdict.CD_QUALITY } }
    val inc = remember(items) { items.count { it.verdict == ForensicVerdict.INCONCLUSIVE } }
    val flagged = remember(items) {
        items.count {
            it.verdict == ForensicVerdict.UPSAMPLED_CD ||
                it.verdict == ForensicVerdict.LOSSY_TRANSCODE ||
                it.verdict == ForensicVerdict.FAKE_24BIT
        }
    }
    val totalBytes = remember(items) { items.sumOf { it.fileSizeBytes } }
    val avgLufs = remember(items) {
        val valid = items.filter { it.integratedLufs > -69f }
        if (valid.isEmpty()) -70.0 else valid.map { it.integratedLufs.toDouble() }.average()
    }
    val avgDr = remember(items) {
        val valid = items.filter { it.drScore > 0 }
        if (valid.isEmpty()) 0.0 else valid.map { it.drScore }.average()
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.07f)),
        colors = CardDefaults.cardColors(containerColor = QAudioColors.SurfaceContainer)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ProportionalVerdictBar(
                hiRes = hiRes,
                cd = cd,
                inconclusive = inc,
                flagged = flagged,
                modifier = Modifier.fillMaxWidth().height(7.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = buildString {
                        append(formatFileSizeCompact(totalBytes))
                        if (avgLufs > -69.0) append(String.format(Locale.US, " • %.1f LUFS", avgLufs))
                        if (avgDr > 0.0) append(String.format(Locale.US, " • DR%.1f", avgDr))
                    },
                    style = MonoReadoutStyle,
                    fontSize = 11.sp,
                    color = QAudioColors.TextPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "$hiRes HR",
                        style = MonoReadoutStyle,
                        fontSize = 10.sp,
                        color = QAudioColors.LabTeal
                    )
                    Text(
                        text = "$cd CD",
                        style = MonoReadoutStyle,
                        fontSize = 10.sp,
                        color = QAudioColors.LabCyan
                    )
                    if (flagged > 0) {
                        Text(
                            text = "$flagged Flg",
                            style = MonoReadoutStyle,
                            fontSize = 10.sp,
                            color = QAudioColors.StatusDanger
                        )
                    }
                    if (skippedCount > 0) {
                        Text(
                            text = "$skippedCount Skip",
                            style = MonoReadoutStyle,
                            fontSize = 10.sp,
                            color = QAudioColors.StatusWarning
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProportionalVerdictBar(
    hiRes: Int,
    cd: Int,
    inconclusive: Int,
    flagged: Int,
    modifier: Modifier = Modifier
) {
    val total = (hiRes + cd + inconclusive + flagged).coerceAtLeast(1)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(QAudioColors.ViewportBlack)
    ) {
        if (hiRes > 0) {
            Box(Modifier.weight(hiRes.toFloat() / total).fillMaxHeight().background(QAudioColors.LabTeal))
        }
        if (cd > 0) {
            Box(Modifier.weight(cd.toFloat() / total).fillMaxHeight().background(QAudioColors.LabCyan))
        }
        if (inconclusive > 0) {
            Box(Modifier.weight(inconclusive.toFloat() / total).fillMaxHeight().background(QAudioColors.StatusWarning))
        }
        if (flagged > 0) {
            Box(Modifier.weight(flagged.toFloat() / total).fillMaxHeight().background(QAudioColors.StatusDanger))
        }
    }
}

@Composable
private fun FolderGroupHeader(
    folderName: String,
    items: List<BatchScanItem>,
    collapsed: Boolean,
    onToggle: () -> Unit
) {
    val flagged = items.count {
        it.verdict == ForensicVerdict.UPSAMPLED_CD ||
            it.verdict == ForensicVerdict.LOSSY_TRANSCODE ||
            it.verdict == ForensicVerdict.FAKE_24BIT
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Folder,
            contentDescription = null,
            tint = if (flagged > 0) QAudioColors.StatusWarning else QAudioColors.LabCyan,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = folderName,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = QAudioColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (flagged > 0) "${items.size} • $flagged flagged" else "${items.size} tracks",
            style = MonoReadoutStyle,
            fontSize = 10.sp,
            color = if (flagged > 0) QAudioColors.StatusWarning else QAudioColors.TextSecondary
        )
        Icon(
            imageVector = if (collapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
            contentDescription = null,
            tint = QAudioColors.TextSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BatchTrackItemRow(
    item: BatchScanItem,
    folderKey: String,
    compact: Boolean,
    selected: Boolean,
    inSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val vColor = verdictAccentColor(item.verdict)
    val borderColor = when {
        selected -> QAudioColors.LabCyan
        else -> Color.White.copy(alpha = 0.08f)
    }
    val cardBg = if (selected) QAudioColors.LabCyan.copy(alpha = 0.12f) else QAudioColors.SurfaceContainer

    if (compact) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
            colors = CardDefaults.cardColors(containerColor = cardBg)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (inSelectionMode) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = if (selected) QAudioColors.LabCyan else Color.White.copy(alpha = 0.22f),
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(vColor)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = QAudioColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.relativePath.isNotBlank()) {
                        Text(
                            text = item.relativePath,
                            fontSize = 10.sp,
                            color = QAudioColors.TextSecondary.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    text = String.format(
                        Locale.US,
                        "%.1fk • DR%d • %s",
                        item.detectedCutoffHz / 1000f,
                        item.drScore,
                        formatFileSizeCompact(item.fileSizeBytes)
                    ),
                    style = MonoReadoutStyle,
                    fontSize = 10.sp,
                    color = if (item.clippedSamples > 0) QAudioColors.StatusDanger else QAudioColors.TextSecondary,
                    maxLines = 1
                )
            }
        }
        return
    }

    // Rich Card with lazy per-track thumbnail, verdict edge stripe, and mini cutoff ceiling bar
    val context = LocalContext.current
    var thumb by remember(item.uri) {
        mutableStateOf<ImageBitmap?>(AlbumArtCache.getCached(item.uri))
    }
    LaunchedEffect(item.uri) {
        if (thumb == null) {
            thumb = AlbumArtCache.loadThumbnail(context, item.uri)
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        colors = CardDefaults.cardColors(containerColor = cardBg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
        ) {
            // Subtle verdict stripe on left edge
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .fillMaxHeight()
                    .background(vColor.copy(alpha = 0.85f))
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Lazy thumbnail or fallback icon
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(vColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (thumb != null) {
                        Image(
                            bitmap = thumb!!,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = vColor.copy(alpha = 0.9f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    if (inSelectionMode) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = if (selected) 0.48f else 0.25f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = if (selected) QAudioColors.LabCyan else Color.White.copy(alpha = 0.65f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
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
                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(vColor.copy(alpha = 0.18f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            val badgeText = if (item.verdict == ForensicVerdict.LOSSY_TRANSCODE && isLossyCodecHint(item)) {
                                "LOSSY"
                            } else {
                                item.verdict.label
                            }
                            Text(
                                text = badgeText,
                                color = vColor,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val shortCodec = shortFriendlyCodec(item.codecName)
                        val bitLabel = if (isLossyCodecHint(item)) {
                            String.format(Locale.US, "%s %.1fk Lossy", shortCodec, item.sampleRate / 1000f)
                        } else {
                            val padTag = if (item.containerBits >= 24 && item.effectiveBits in 1..16 &&
                                item.verdict == ForensicVerdict.CD_QUALITY
                            ) " pad" else ""
                            String.format(
                                Locale.US,
                                "%s %.1fk %d/%db%s",
                                shortCodec,
                                item.sampleRate / 1000f,
                                item.effectiveBits,
                                item.containerBits,
                                padTag
                            )
                        }
                        Text(
                            text = if (item.relativePath.isNotBlank()) "${item.relativePath} • $bitLabel" else bitLabel,
                            style = MonoReadoutStyle,
                            fontSize = 10.sp,
                            color = QAudioColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        Text(
                            text = formatFileSizeCompact(item.fileSizeBytes),
                            style = MonoReadoutStyle,
                            fontSize = 10.sp,
                            color = QAudioColors.LabCyan
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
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
                            fontSize = 10.5.sp,
                            color = QAudioColors.TextPrimary
                        )
                        if (item.clippedSamples > 0) {
                            Text(
                                text = formatClipsCompact(item.clippedSamples),
                                style = MonoReadoutStyle,
                                fontSize = 10.sp,
                                color = QAudioColors.StatusDanger,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // Mini Cutoff Ceiling Bar (detected cutoff relative to Nyquist)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val cutFrac = cutoffFraction(item.detectedCutoffHz, item.sampleRate)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(QAudioColors.ViewportBlack)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(cutFrac.coerceAtLeast(0.02f))
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(vColor.copy(alpha = 0.85f))
                            )
                        }
                        Text(
                            text = String.format(Locale.US, "Cut %.1f / %.0fk", item.detectedCutoffHz / 1000f, item.sampleRate / 2000f),
                            style = MonoReadoutStyle,
                            fontSize = 9.sp,
                            color = QAudioColors.TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SkippedItemCard(sk: SkippedScanItem) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, QAudioColors.StatusWarning.copy(alpha = 0.3f)),
        colors = CardDefaults.cardColors(containerColor = QAudioColors.SurfaceContainer)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = QAudioColors.StatusWarning, modifier = Modifier.size(18.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (sk.relativePath.isNotBlank()) "${sk.relativePath}/${sk.fileName}" else sk.fileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = QAudioColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = sk.reason,
                    style = MonoReadoutStyle,
                    fontSize = 10.sp,
                    color = QAudioColors.StatusWarning,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SavedReportsList(
    reports: List<SavedReportMeta>,
    onOpenReport: (String) -> Unit,
    onRequestDelete: (SavedReportMeta) -> Unit,
    onPickFolder: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (reports.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.History, contentDescription = null, tint = QAudioColors.TextSecondary, modifier = Modifier.size(36.dp))
                Text("No saved folder audits yet", style = MaterialTheme.typography.titleSmall, color = QAudioColors.TextPrimary)
                Text(
                    "Audits are auto-saved here so you can reopen them in this exact view anytime.",
                    style = MaterialTheme.typography.bodySmall,
                    color = QAudioColors.TextSecondary
                )
                Button(
                    onClick = onPickFolder,
                    colors = ButtonDefaults.buttonColors(containerColor = QAudioColors.LabCyan)
                ) {
                    Text("Audit a Folder", color = QAudioColors.SurfaceGraphite, fontWeight = FontWeight.Bold)
                }
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(reports, key = { it.id }) { rep ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenReport(rep.id) },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                colors = CardDefaults.cardColors(containerColor = QAudioColors.SurfaceContainer)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = rep.folderName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = QAudioColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (rep.isPartial) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(QAudioColors.StatusWarning.copy(alpha = 0.2f))
                                            .padding(horizontal = 6.dp, vertical = 1.dp)
                                    ) {
                                        Text("PARTIAL", fontSize = 9.sp, color = QAudioColors.StatusWarning, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            Text(
                                text = "${rep.totalTracks} tracks • ${formatFileSizeCompact(rep.totalSizeBytes)} • ${formatShortDate(rep.savedAtMs)}",
                                style = MonoReadoutStyle,
                                fontSize = 10.sp,
                                color = QAudioColors.TextSecondary
                            )
                        }
                        IconButton(onClick = { onRequestDelete(rep) }) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "Delete Report",
                                tint = QAudioColors.TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    val inc = (rep.totalTracks - rep.hiResCount - rep.cdCount - rep.flaggedCount).coerceAtLeast(0)
                    ProportionalVerdictBar(
                        hiRes = rep.hiResCount,
                        cd = rep.cdCount,
                        inconclusive = inc,
                        flagged = rep.flaggedCount,
                        modifier = Modifier.fillMaxWidth().height(5.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("${rep.hiResCount} Hi-Res", style = MonoReadoutStyle, fontSize = 10.sp, color = QAudioColors.LabTeal)
                        Text("${rep.cdCount} CD", style = MonoReadoutStyle, fontSize = 10.sp, color = QAudioColors.LabCyan)
                        Text("${rep.flaggedCount} Flagged", style = MonoReadoutStyle, fontSize = 10.sp, color = if (rep.flaggedCount > 0) QAudioColors.StatusDanger else QAudioColors.TextSecondary)
                        if (rep.skippedCount > 0) {
                            Text("${rep.skippedCount} Skipped", style = MonoReadoutStyle, fontSize = 10.sp, color = QAudioColors.StatusWarning)
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun EmptyAuditHint(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, style = MaterialTheme.typography.bodyMedium, color = QAudioColors.TextSecondary)
    }
}

private fun formatShortDate(ms: Long): String {
    if (ms <= 0L) return ""
    return SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(ms))
}
