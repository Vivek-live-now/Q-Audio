package com.qaudio.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import com.qaudio.ui.BatchScanUiState
import com.qaudio.ui.components.LivePlaybackStrip
import com.qaudio.ui.export.buildFolderAuditMarkdown
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qaudio.ui.InspectUiState
import com.qaudio.ui.InspectViewModel
import com.qaudio.ui.components.BatchScanDialog
import com.qaudio.ui.components.BitDepthView
import com.qaudio.ui.components.ForensicGlossarySheet
import com.qaudio.ui.components.FrequencyBandSummaryCard
import com.qaudio.ui.components.LocalGlossaryOpener
import com.qaudio.ui.components.LoudnessView
import com.qaudio.ui.components.MetadataPanel
import com.qaudio.ui.components.NullTestDialog
import com.qaudio.ui.components.SpectrogramCanvas
import com.qaudio.ui.components.SpectrogramPalette
import com.qaudio.ui.components.SpectrumRtaView
import com.qaudio.ui.components.StereoFullScreenOverlay
import com.qaudio.ui.components.StereoView
import com.qaudio.ui.components.WaveScopeDialog
import com.qaudio.ui.components.TransparentSheetNavigationBar
import com.qaudio.ui.components.VerdictCard
import com.qaudio.ui.components.sheetNavigationBarBottomPadding
import com.qaudio.ui.theme.DynamicLabTheme
import com.qaudio.ui.theme.LocalDynamicLabTheme
import com.qaudio.ui.theme.MonoReadoutStyle
import com.qaudio.ui.theme.QAudioColors
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InspectScreen(viewModel: InspectViewModel) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val playbackProgress by viewModel.playbackProgress.collectAsState()
    val liveSnapshot by viewModel.liveSnapshot.collectAsState()
    val waveScopeState by viewModel.waveScopeState.collectAsState()
    val nullTestState by viewModel.nullTestState.collectAsState()
    val batchScanState by viewModel.batchScanState.collectAsState()
    val batchDialogVisible by viewModel.batchDialogVisible.collectAsState()
    val batchShowReports by viewModel.batchShowReports.collectAsState()
    val savedReports by viewModel.savedReports.collectAsState()
    val diffIsPlaying by viewModel.diffIsPlaying.collectAsState()
    val diffProgress by viewModel.diffProgress.collectAsState()
    val diffBoostDb by viewModel.diffBoostDb.collectAsState()
    val diffListenMode by viewModel.diffListenMode.collectAsState()
    val diffGainMatch by viewModel.diffGainMatch.collectAsState()
    val diffPolarityInverted by viewModel.diffPolarityInverted.collectAsState()
    val diffLoopEnabled by viewModel.diffLoopEnabled.collectAsState()
    val diffLoopStart by viewModel.diffLoopStart.collectAsState()
    val diffLoopEnd by viewModel.diffLoopEnd.collectAsState()
    val abxActive by viewModel.abxActive.collectAsState()
    val abxCorrect by viewModel.abxCorrect.collectAsState()
    val abxAttempts by viewModel.abxAttempts.collectAsState()
    val abxFeedback by viewModel.abxFeedback.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.refreshSavedReports(context)
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var showLabSheet by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var isFullScreen by remember { mutableStateOf(false) }
    var stereoFullScreenCard by remember { mutableStateOf<String?>(null) }
    var activeGlossaryKey by remember { mutableStateOf<String?>(null) }
    var hideAuditBanner by remember { mutableStateOf(false) }

    LaunchedEffect(batchDialogVisible) {
        if (batchDialogVisible) hideAuditBanner = false
    }

    BackHandler(enabled = stereoFullScreenCard != null) {
        stereoFullScreenCard = null
    }
    BackHandler(enabled = isFullScreen && stereoFullScreenCard == null) {
        isFullScreen = false
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.analyzeUris(context, uris)
        }
    }

    val nullTestPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.runNullTest(context, uri)
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.scanFolderTree(context, treeUri)
        }
    }

    val targetTheme = if (settings.adaptiveTheme && uiState is InspectUiState.Success) {
        (uiState as InspectUiState.Success).dynamicTheme
    } else {
        DynamicLabTheme()
    }
    val animAccent by animateColorAsState(targetTheme.accent, tween(650, easing = FastOutSlowInEasing), label = "accent")
    val animSecondary by animateColorAsState(targetTheme.secondaryAccent, tween(650, easing = FastOutSlowInEasing), label = "secondary")
    val animTertiary by animateColorAsState(targetTheme.tertiaryAccent, tween(650, easing = FastOutSlowInEasing), label = "tertiary")
    val animTopBg by animateColorAsState(targetTheme.backdropTop, tween(650, easing = FastOutSlowInEasing), label = "topBg")
    val animBotBg by animateColorAsState(targetTheme.backdropBottom, tween(650, easing = FastOutSlowInEasing), label = "botBg")
    val animCard by animateColorAsState(targetTheme.cardSurface, tween(650, easing = FastOutSlowInEasing), label = "cardBg")
    val animPill by animateColorAsState(targetTheme.pillBackground, tween(650, easing = FastOutSlowInEasing), label = "pillBg")
    val animatedTheme = DynamicLabTheme(
        accent = animAccent,
        secondaryAccent = animSecondary,
        tertiaryAccent = animTertiary,
        backdropTop = animTopBg,
        backdropBottom = animBotBg,
        cardSurface = animCard,
        pillBackground = animPill,
        blurredBackdrop = targetTheme.blurredBackdrop
    )

    CompositionLocalProvider(
        LocalDynamicLabTheme provides animatedTheme,
        LocalGlossaryOpener provides { key -> activeGlossaryKey = key }
    ) {
    if (stereoFullScreenCard != null && uiState is InspectUiState.Success) {
        val success = uiState as InspectUiState.Success
        StereoFullScreenOverlay(
            cardType = stereoFullScreenCard!!,
            result = success.result,
            playbackProgress = playbackProgress,
            isPlaying = isPlaying,
            liveSnapshot = liveSnapshot,
            onSeekFraction = { frac -> viewModel.seekToFraction(context, frac) },
            onDismiss = { stereoFullScreenCard = null }
        )
    } else if (isFullScreen && uiState is InspectUiState.Success) {
        val success = uiState as InspectUiState.Success
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(animatedTheme.backdropTop, Color.Black)))
        ) {
            if (animatedTheme.blurredBackdrop != null) {
                Image(
                    bitmap = animatedTheme.blurredBackdrop,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.25f,
                    modifier = Modifier.fillMaxSize()
                )
            }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(animatedTheme.backdropTop.copy(alpha = 0.72f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (success.albumArt != null) {
                    Image(
                        bitmap = success.albumArt,
                        contentDescription = "Album Art",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = success.trackTitle?.takeIf { it.isNotBlank() } ?: success.fileName,
                        color = QAudioColors.TextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (success.result.isLosslessCodec) {
                            String.format(
                                Locale.US,
                                "%s • %.1f kHz • %d/%d-bit",
                                success.result.verdict.label,
                                success.result.sampleRate / 1000f,
                                success.result.effectiveBits,
                                success.result.containerBits
                            )
                        } else {
                            String.format(
                                Locale.US,
                                "%s • %.1f kHz • %s",
                                success.result.verdict.label,
                                success.result.sampleRate / 1000f,
                                success.result.friendlyCodecName
                            )
                        },
                        color = animatedTheme.accent,
                        style = MonoReadoutStyle,
                        fontSize = 11.sp
                    )
                }
                if (success.queueTotal > 1) {
                    IconButton(onClick = { viewModel.previousTrack(context) }) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = Color.White)
                    }
                }
                IconButton(onClick = { viewModel.togglePlayPause(context) }) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.White
                    )
                }
                if (isPlaying || playbackProgress > 0.001f) {
                    IconButton(onClick = { viewModel.stopAudioPlayback() }) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = "Stop",
                            tint = Color.White
                        )
                    }
                }
                if (success.queueTotal > 1) {
                    IconButton(onClick = { viewModel.nextTrack(context) }) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = Color.White)
                    }
                }
                IconButton(onClick = { showLabSheet = true }) {
                    Icon(Icons.Default.Tune, contentDescription = "Lab Settings", tint = animatedTheme.accent)
                }
                IconButton(onClick = { isFullScreen = false }) {
                    Icon(Icons.Default.FullscreenExit, contentDescription = "Exit Fullscreen", tint = Color.White)
                }
            }

            LivePlaybackStrip(
                result = success.result,
                isPlaying = isPlaying,
                playbackProgress = playbackProgress,
                dbFloor = settings.dbFloor,
                compact = true,
                onTogglePlayPause = { viewModel.togglePlayPause(context) },
                onStop = { viewModel.stopAudioPlayback() },
                onSeekFraction = { frac -> viewModel.seekToFraction(context, frac) }
            )

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selectedTab) {
                    0 -> SpectrogramCanvas(
                        result = success.result,
                        dbFloor = settings.dbFloor,
                        palette = settings.palette,
                        playbackProgress = playbackProgress,
                        onSeekFraction = { frac -> viewModel.seekToFraction(context, frac) },
                        isFullScreen = true
                    )
                    1 -> SpectrumRtaView(
                        result = success.result,
                        dbFloor = settings.dbFloor,
                        playbackProgress = playbackProgress,
                        isPlaying = isPlaying,
                        isFullScreen = true,
                        liveSnapshot = liveSnapshot
                    )
                    2 -> LoudnessView(
                        result = success.result,
                        playbackProgress = playbackProgress,
                        isPlaying = isPlaying,
                        isFullScreen = true,
                        onSeekFraction = { frac -> viewModel.seekToFraction(context, frac) },
                        onInspectWave = { sec, lbl -> viewModel.inspectWaveAt(context, sec, lbl) }
                    )
                    3 -> StereoView(
                        result = success.result,
                        playbackProgress = playbackProgress,
                        isPlaying = isPlaying,
                        isFullScreen = true,
                        liveSnapshot = liveSnapshot,
                        onSeekFraction = { frac -> viewModel.seekToFraction(context, frac) },
                        onOpenFullScreenCard = { card -> stereoFullScreenCard = card }
                    )
                    else -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(QAudioColors.SurfaceGraphite)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        BitDepthView(
                            result = success.result,
                            playbackProgress = playbackProgress,
                            isPlaying = isPlaying
                        )
                        MetadataPanel(result = success.result)
                    }
                }
            }
        }
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(animatedTheme.backdropTop, animatedTheme.backdropBottom)))
        ) {
            Crossfade(
                targetState = animatedTheme.blurredBackdrop,
                animationSpec = tween(650),
                label = "blurredCoverBg"
            ) { bgBmp ->
                if (bgBmp != null) {
                    Image(
                        bitmap = bgBmp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = 0.44f,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                animatedTheme.backdropTop.copy(alpha = 0.35f),
                                animatedTheme.backdropBottom.copy(alpha = 0.78f)
                            )
                        )
                    )
            )
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "Q-Audio",
                            fontWeight = FontWeight.Bold,
                            color = QAudioColors.TextPrimary
                        )
                    },
                    actions = {
                        if (uiState is InspectUiState.Success) {
                            if (isPlaying) {
                                MiniPlayingBars(accent = animatedTheme.accent)
                            }
                            IconButton(onClick = { viewModel.togglePlayPause(context) }) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = QAudioColors.TextPrimary
                                )
                            }
                            if (isPlaying || playbackProgress > 0.001f) {
                                IconButton(onClick = { viewModel.stopAudioPlayback() }) {
                                    Icon(
                                        imageVector = Icons.Default.Stop,
                                        contentDescription = "Stop",
                                        tint = QAudioColors.TextPrimary
                                    )
                                }
                            }
                            IconButton(onClick = { isFullScreen = true }) {
                                Icon(
                                    imageVector = Icons.Default.Fullscreen,
                                    contentDescription = "Fullscreen Graph",
                                    tint = QAudioColors.TextPrimary
                                )
                            }
                        }
                        IconButton(onClick = { showLabSheet = true }) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "Lab Settings",
                                tint = animatedTheme.accent
                            )
                        }
                        Box {
                            IconButton(onClick = { showOverflowMenu = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "More Actions",
                                    tint = QAudioColors.TextPrimary
                                )
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Analyze Song") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.AudioFile,
                                            contentDescription = null,
                                            tint = animatedTheme.accent
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        picker.launch(arrayOf("audio/*", "*/*"))
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Audit Folder") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.FolderOpen,
                                            contentDescription = null,
                                            tint = animatedTheme.secondaryAccent
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        folderPicker.launch(null)
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (savedReports.isNotEmpty()) "Saved Audits (${savedReports.size})"
                                            else "Saved Audits"
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.History,
                                            contentDescription = null,
                                            tint = animatedTheme.accent
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        viewModel.openReportsBrowser(context)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Forensic Glossary") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.HelpOutline,
                                            contentDescription = null,
                                            tint = QAudioColors.TextSecondary
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        activeGlossaryKey = "cutoff"
                                    }
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent
                    )
                )
            },
            bottomBar = {
                val showAuditBar = !hideAuditBanner &&
                    !batchDialogVisible &&
                    (batchScanState is BatchScanUiState.Scanning || batchScanState is BatchScanUiState.Complete)
                if (showAuditBar) {
                    val pillText = when (val b = batchScanState) {
                        is BatchScanUiState.Scanning -> when {
                            b.isDiscovering -> "Audit: Finding files (${b.discoveredCount})…"
                            b.isPaused -> "Audit Paused • ${b.currentIndex}/${b.totalCount}"
                            else -> "Auditing ${b.currentIndex}/${b.totalCount}"
                        }
                        is BatchScanUiState.Complete -> {
                            val flg = b.items.count {
                                it.verdict == com.qaudio.nativebridge.ForensicVerdict.UPSAMPLED_CD ||
                                    it.verdict == com.qaudio.nativebridge.ForensicVerdict.LOSSY_TRANSCODE ||
                                    it.verdict == com.qaudio.nativebridge.ForensicVerdict.FAKE_24BIT
                            }
                            if (flg > 0) "Audit: ${b.items.size} tracks · $flg flagged"
                            else "Audit: ${b.items.size} tracks"
                        }
                        else -> ""
                    }
                    Surface(
                        onClick = { viewModel.openBatchDialog() },
                        color = Color(0xF0111B24),
                        border = BorderStroke(1.dp, animatedTheme.accent.copy(alpha = 0.28f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = animatedTheme.accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = pillText,
                                style = MaterialTheme.typography.labelMedium,
                                color = QAudioColors.TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "View",
                                style = MaterialTheme.typography.labelMedium,
                                color = animatedTheme.accent,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = { hideAuditBanner = true },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Hide Audit Bar",
                                    tint = QAudioColors.TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp)
            ) {
                AnimatedContent(
                    targetState = uiState,
                    transitionSpec = {
                        (fadeIn(tween(260)) togetherWith fadeOut(tween(200)))
                    },
                    contentKey = { state ->
                        when (state) {
                            is InspectUiState.Success -> "success_${state.fileName}_${state.queueIndex}"
                            is InspectUiState.Loading -> "loading_${state.fileName}"
                            is InspectUiState.Error -> "error"
                            InspectUiState.Idle -> "idle"
                        }
                    },
                    label = "screenState"
                ) { state ->
                when (state) {
                    InspectUiState.Idle -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(horizontal = 24.dp)
                            ) {
                                Text(
                                    text = "Analyze a song to begin",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = QAudioColors.TextPrimary
                                )
                                Text(
                                    text = "FLAC, WAV, DSD, ALAC, MP3 • Detects fake hi-res, padded 24-bit, loudness & clipping.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = QAudioColors.TextSecondary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Button(
                                    onClick = { picker.launch(arrayOf("audio/*", "*/*")) },
                                    modifier = Modifier.fillMaxWidth(0.78f).height(48.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = animatedTheme.accent,
                                        contentColor = QAudioColors.SurfaceGraphite
                                    )
                                ) {
                                    Icon(Icons.Default.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Analyze Song", fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = { folderPicker.launch(null) },
                                    modifier = Modifier.fillMaxWidth(0.78f).height(44.dp),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(
                                        Icons.Default.FolderOpen,
                                        contentDescription = null,
                                        tint = animatedTheme.secondaryAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Audit Folder", color = QAudioColors.TextPrimary)
                                }
                                if (savedReports.isNotEmpty()) {
                                    androidx.compose.material3.TextButton(
                                        onClick = { viewModel.openReportsBrowser(context) }
                                    ) {
                                        Icon(
                                            Icons.Default.History,
                                            contentDescription = null,
                                            tint = animatedTheme.accent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            "View Saved Audits (${savedReports.size})",
                                            color = animatedTheme.accent,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is InspectUiState.Loading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            ScannerLoadingIndicator(fileName = state.fileName)
                        }
                    }

                    is InspectUiState.Error -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = state.message,
                                color = QAudioColors.StatusDanger,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    is InspectUiState.Success -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            VerdictCard(
                                fileName = state.fileName,
                                result = state.result,
                                albumArt = state.albumArt,
                                trackTitle = state.trackTitle,
                                trackArtist = state.trackArtist,
                                queueIndex = state.queueIndex,
                                queueTotal = state.queueTotal,
                                isPlaying = isPlaying,
                                onPreviousTrack = { viewModel.previousTrack(context) },
                                onNextTrack = { viewModel.nextTrack(context) },
                                onAnalyzeNewFile = {
                                    picker.launch(arrayOf("audio/*", "*/*"))
                                },
                                onCompareNullTest = {
                                    nullTestPicker.launch(arrayOf("audio/*", "*/*"))
                                }
                            )

                            LivePlaybackStrip(
                                result = state.result,
                                isPlaying = isPlaying,
                                playbackProgress = playbackProgress,
                                dbFloor = settings.dbFloor,
                                compact = false,
                                onTogglePlayPause = { viewModel.togglePlayPause(context) },
                                onStop = { viewModel.stopAudioPlayback() },
                                onSeekFraction = { frac -> viewModel.seekToFraction(context, frac) }
                            )

                            val tabs = listOf("Spectro", "RTA", "LUFS", "Stereo", "Bits")
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                tabs.forEachIndexed { index, label ->
                                    SegmentedButton(
                                        selected = selectedTab == index,
                                        onClick = { selectedTab = index },
                                        shape = SegmentedButtonDefaults.itemShape(index, tabs.size),
                                        colors = SegmentedButtonDefaults.colors(
                                            activeContainerColor = animatedTheme.pillBackground,
                                            activeContentColor = animatedTheme.secondaryAccent,
                                            inactiveContainerColor = animatedTheme.cardSurface.copy(alpha = 0.55f),
                                            inactiveContentColor = QAudioColors.TextSecondary
                                        ),
                                        icon = {}
                                    ) {
                                        Text(
                                            text = label,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }

                            AnimatedContent(
                                targetState = selectedTab,
                                transitionSpec = {
                                    val forward = targetState > initialState
                                    val slideIn = slideInHorizontally(
                                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                                    ) { fullW -> if (forward) fullW / 4 else -fullW / 4 } + fadeIn(tween(220))
                                    val slideOut = slideOutHorizontally(
                                        animationSpec = tween(180)
                                    ) { fullW -> if (forward) -fullW / 5 else fullW / 5 } + fadeOut(tween(160))
                                    slideIn togetherWith slideOut
                                },
                                label = "tabSwitch"
                            ) { tab ->
                            when (tab) {
                                0 -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            val channelOptions = if (state.result.channels >= 2) {
                                                listOf(0 to "Mix", 1 to "Ch 1", 2 to "Ch 2")
                                            } else {
                                                listOf(0 to "Mono")
                                            }
                                            channelOptions.forEach { (mode, label) ->
                                                FilterChip(
                                                    selected = settings.channelMode == mode,
                                                    onClick = {
                                                        viewModel.updateSettings(context) {
                                                            it.copy(channelMode = mode)
                                                        }
                                                    },
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = animatedTheme.tertiaryAccent.copy(alpha = 0.24f),
                                                        selectedLabelColor = animatedTheme.tertiaryAccent,
                                                        containerColor = animatedTheme.cardSurface.copy(alpha = 0.50f)
                                                    ),
                                                    label = { Text(label, fontSize = 11.sp) }
                                                )
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = { viewModel.exportSpectrogramPng(context) },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Download,
                                                    contentDescription = "Export Spectrogram PNG",
                                                    tint = animatedTheme.secondaryAccent
                                                )
                                            }
                                            IconButton(
                                                onClick = { activeGlossaryKey = "spectrogram" },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.HelpOutline,
                                                    contentDescription = "Spectrogram Guide",
                                                    tint = QAudioColors.TextSecondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                    SpectrogramCanvas(
                                        result = state.result,
                                        dbFloor = settings.dbFloor,
                                        palette = settings.palette,
                                        playbackProgress = playbackProgress,
                                        onSeekFraction = { frac -> viewModel.seekToFraction(context, frac) },
                                        isFullScreen = false
                                    )
                                    FrequencyBandSummaryCard(
                                        result = state.result,
                                        playbackProgress = playbackProgress,
                                        isPlaying = isPlaying,
                                        dbFloor = settings.dbFloor
                                    )
                                }
                                1 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    SpectrumRtaView(
                                        result = state.result,
                                        dbFloor = settings.dbFloor,
                                        playbackProgress = playbackProgress,
                                        isPlaying = isPlaying,
                                        liveSnapshot = liveSnapshot
                                    )
                                    FrequencyBandSummaryCard(
                                        result = state.result,
                                        playbackProgress = playbackProgress,
                                        isPlaying = isPlaying,
                                        dbFloor = settings.dbFloor
                                    )
                                }
                                2 -> LoudnessView(
                                    result = state.result,
                                    playbackProgress = playbackProgress,
                                    isPlaying = isPlaying,
                                    onSeekFraction = { frac -> viewModel.seekToFraction(context, frac) },
                                    onInspectWave = { sec, lbl -> viewModel.inspectWaveAt(context, sec, lbl) }
                                )
                                3 -> StereoView(
                                    result = state.result,
                                    playbackProgress = playbackProgress,
                                    isPlaying = isPlaying,
                                    liveSnapshot = liveSnapshot,
                                    onSeekFraction = { frac -> viewModel.seekToFraction(context, frac) },
                                    onOpenFullScreenCard = { card -> stereoFullScreenCard = card }
                                )
                                else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    BitDepthView(
                                        result = state.result,
                                        playbackProgress = playbackProgress,
                                        isPlaying = isPlaying
                                    )
                                    MetadataPanel(result = state.result)
                                }
                            }
                            }
                        }
                    }
                }
                }
            }
        }
        }
    }

    if (showLabSheet) {
        ModalBottomSheet(
            onDismissRequest = { showLabSheet = false },
            containerColor = QAudioColors.SurfaceContainer
        ) {
            TransparentSheetNavigationBar()
            val navBottom = sheetNavigationBarBottomPadding()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp + navBottom),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Lab DSP Settings", style = MaterialTheme.typography.titleMedium)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Album Art Dynamic Theme",
                            style = MaterialTheme.typography.bodyMedium,
                            color = QAudioColors.TextPrimary
                        )
                        Text(
                            text = "Extract UI accent & backdrop tint from cover art",
                            style = MaterialTheme.typography.labelSmall,
                            color = QAudioColors.TextSecondary
                        )
                    }
                    Switch(
                        checked = settings.adaptiveTheme,
                        onCheckedChange = { enabled ->
                            viewModel.updateSettings(context) { it.copy(adaptiveTheme = enabled) }
                        }
                    )
                }

                Text("Channel", style = MaterialTheme.typography.labelMedium, color = QAudioColors.TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "L + R Mono", 1 to "Ch 1 (Left)", 2 to "Ch 2 (Right)").forEach { (mode, label) ->
                        FilterChip(
                            selected = settings.channelMode == mode,
                            onClick = {
                                viewModel.updateSettings(context) { it.copy(channelMode = mode) }
                            },
                            label = { Text(label) }
                        )
                    }
                }

                Text("Live Refresh Rate (FPS)", style = MaterialTheme.typography.labelMedium, color = QAudioColors.TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(15, 30, 60, 90, 120).forEach { fps ->
                        FilterChip(
                            selected = settings.liveFps == fps,
                            onClick = { viewModel.updateSettings(context) { it.copy(liveFps = fps) } },
                            label = { Text("$fps FPS", maxLines = 1, softWrap = false) }
                        )
                    }
                }

                Text("FFT Size", style = MaterialTheme.typography.labelMedium, color = QAudioColors.TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(2048, 4096, 8192, 16384, 32768).forEach { size ->
                        FilterChip(
                            selected = settings.fftSize == size,
                            onClick = {
                                viewModel.updateSettings(context) { it.copy(fftSize = size) }
                            },
                            label = { Text("$size", maxLines = 1, softWrap = false) }
                        )
                    }
                }

                Text("Window Function", style = MaterialTheme.typography.labelMedium, color = QAudioColors.TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.windowType == 0,
                        onClick = { viewModel.updateSettings(context) { it.copy(windowType = 0) } },
                        label = { Text("Hann") }
                    )
                    FilterChip(
                        selected = settings.windowType == 1,
                        onClick = { viewModel.updateSettings(context) { it.copy(windowType = 1) } },
                        label = { Text("Blackman-Harris") }
                    )
                }

                Text("Spectrogram Theme", style = MaterialTheme.typography.labelMedium, color = QAudioColors.TextSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = settings.palette == SpectrogramPalette.SPEK,
                        onClick = {
                            viewModel.updateSettings(context) { it.copy(palette = SpectrogramPalette.SPEK) }
                        },
                        label = { Text("Spek") }
                    )
                    FilterChip(
                        selected = settings.palette == SpectrogramPalette.STANDARD_BLUE,
                        onClick = {
                            viewModel.updateSettings(context) { it.copy(palette = SpectrogramPalette.STANDARD_BLUE) }
                        },
                        label = { Text("Blue Linear") }
                    )
                    FilterChip(
                        selected = settings.palette == SpectrogramPalette.CLASSIC_BLUE,
                        onClick = {
                            viewModel.updateSettings(context) { it.copy(palette = SpectrogramPalette.CLASSIC_BLUE) }
                        },
                        label = { Text("Classic Blue") }
                    )
                    FilterChip(
                        selected = settings.palette == SpectrogramPalette.INFERNO,
                        onClick = {
                            viewModel.updateSettings(context) { it.copy(palette = SpectrogramPalette.INFERNO) }
                        },
                        label = { Text("Inferno") }
                    )
                    FilterChip(
                        selected = settings.palette == SpectrogramPalette.LAB_CYAN,
                        onClick = {
                            viewModel.updateSettings(context) { it.copy(palette = SpectrogramPalette.LAB_CYAN) }
                        },
                        label = { Text("Lab Cyan") }
                    )
                }

                Text(
                    "dB Floor: ${settings.dbFloor.toInt()} dB",
                    style = MaterialTheme.typography.labelMedium,
                    color = QAudioColors.TextSecondary
                )
                Slider(
                    value = settings.dbFloor,
                    onValueChange = { v ->
                        viewModel.updateSettings(context) { it.copy(dbFloor = v) }
                    },
                    valueRange = -120f..-70f
                )

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    NullTestDialog(
        state = nullTestState,
        dbFloor = settings.dbFloor,
        palette = settings.palette,
        diffIsPlaying = diffIsPlaying,
        diffProgress = diffProgress,
        diffBoostDb = diffBoostDb,
        diffListenMode = diffListenMode,
        diffGainMatch = diffGainMatch,
        diffPolarityInverted = diffPolarityInverted,
        diffLoopEnabled = diffLoopEnabled,
        diffLoopStart = diffLoopStart,
        diffLoopEnd = diffLoopEnd,
        abxActive = abxActive,
        abxCorrect = abxCorrect,
        abxAttempts = abxAttempts,
        abxFeedback = abxFeedback,
        onToggleDiffPlay = { viewModel.toggleDiffPlayPause() },
        onStopDiff = { viewModel.stopDiffPlayback() },
        onSeekDiffFraction = { viewModel.seekDiffFraction(it) },
        onSetDiffBoostDb = { viewModel.setDiffBoostDb(it) },
        onSetListenMode = { viewModel.setDiffListenMode(it) },
        onSetGainMatch = { viewModel.setDiffGainMatch(it) },
        onSetPolarityInverted = { viewModel.setDiffPolarityInverted(it) },
        onSetLoopStart = { viewModel.setDiffLoopStart() },
        onSetLoopEnd = { viewModel.setDiffLoopEnd() },
        onLoopPeakSpike = { viewModel.loopDiffPeakSpike() },
        onClearLoop = { viewModel.clearDiffLoop() },
        onToggleAbx = { viewModel.toggleAbxMode() },
        onGuessAbx = { viewModel.guessAbx(it) },
        onExportWav = { viewModel.exportNullWav(context) },
        onSwitchChannelMode = { mode -> viewModel.switchNullChannelMode(context, mode) },
        onPickAnotherFile = { nullTestPicker.launch(arrayOf("audio/*", "*/*")) },
        onDismiss = { viewModel.clearNullTest() }
    )

    BatchScanDialog(
        visible = batchDialogVisible,
        showReports = batchShowReports,
        state = batchScanState,
        savedReports = savedReports,
        onPickFolder = { folderPicker.launch(null) },
        onPauseScan = { viewModel.pauseBatchScan(context) },
        onResumeScan = { viewModel.resumeBatchScan() },
        onStopScan = { viewModel.stopBatchScan(context) },
        onMinimize = { viewModel.minimizeBatchScan() },
        onToggleReports = { show -> viewModel.setBatchShowReports(context, show) },
        onOpenReport = { id -> viewModel.loadSavedReport(context, id) },
        onDeleteReport = { id -> viewModel.deleteSavedReport(context, id) },
        onExportCsv = { folderName, filterLabel, items, skipped ->
            viewModel.exportBatchCsv(context, folderName, filterLabel, items, skipped)
        },
        onShareMarkdown = { folderName, filterLabel, items, skipped ->
            val text = buildFolderAuditMarkdown(folderName, filterLabel, items, skipped)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Q-Audio Folder Audit: $folderName ($filterLabel)")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            runCatching {
                context.startActivity(Intent.createChooser(shareIntent, "Share Folder Audit Report"))
            }
        },
        onOpenTrack = { item, allItems ->
            viewModel.openBatchItem(context, item.uri, allItems)
        },
        onRunNullTestPair = { a, b ->
            viewModel.runNullTestPair(context, a.uri, b.uri)
        },
        onDismiss = { viewModel.clearBatchScan() }
    )

    WaveScopeDialog(
        state = waveScopeState,
        result = (uiState as? InspectUiState.Success)?.result,
        playbackProgress = playbackProgress,
        isPlaying = isPlaying,
        liveSnapshot = liveSnapshot,
        onJumpTo = { sec, lbl, silent -> viewModel.inspectWaveAt(context, sec, lbl, silent = silent) },
        onDismiss = { viewModel.clearWaveScope() }
    )

    ForensicGlossarySheet(
        activeKey = activeGlossaryKey,
        analysisResult = (uiState as? InspectUiState.Success)?.result,
        nullTestResult = (nullTestState as? com.qaudio.ui.NullTestUiState.Success)?.result,
        onSelectKey = { activeGlossaryKey = it },
        onDismiss = { activeGlossaryKey = null }
    )
    }
}

@Composable
private fun MiniPlayingBars(accent: Color) {
    val inf = rememberInfiniteTransition(label = "miniBars")
    val b1 by inf.animateFloat(
        initialValue = 0.25f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b1"
    )
    val b2 by inf.animateFloat(
        initialValue = 0.9f,
        targetValue = 0.2f,
        animationSpec = infiniteRepeatable(tween(340, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b2"
    )
    val b3 by inf.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(490, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b3"
    )
    Canvas(modifier = Modifier.size(width = 16.dp, height = 16.dp)) {
        val w = size.width / 4.5f
        val bars = floatArrayOf(b1, b2, b3)
        bars.forEachIndexed { idx, amp ->
            val h = size.height * amp
            drawRect(
                color = accent,
                topLeft = Offset(idx * (w * 1.6f), size.height - h),
                size = Size(w, h)
            )
        }
    }
}

@Composable
private fun ScannerLoadingIndicator(
    fileName: String,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "scanner")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweep"
    )
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * kotlin.math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(QAudioColors.ViewportBlack)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                // Technical oscilloscope grid
                for (i in 1..3) {
                    val y = size.height * (i / 4f)
                    drawLine(
                        color = QAudioColors.GridLine.copy(alpha = 0.45f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f
                    )
                }
                for (i in 1..5) {
                    val x = size.width * (i / 6f)
                    drawLine(
                        color = QAudioColors.GridLine.copy(alpha = 0.35f),
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 1f
                    )
                }

                // Animated spectrum bars in the background
                val barCount = 36
                val barSlot = size.width / barCount
                for (i in 0 until barCount) {
                    val u = i.toFloat() / barCount
                    val env = kotlin.math.sin(u * kotlin.math.PI.toFloat())
                    val amp = 0.2f + 0.55f * env * (0.5f + 0.5f * kotlin.math.sin(phase * 2f + i * 0.45f))
                    val barH = size.height * amp * 0.65f
                    drawRect(
                        color = QAudioColors.LabTeal.copy(alpha = 0.22f),
                        topLeft = Offset(i * barSlot + 2f, size.height - barH),
                        size = Size((barSlot - 4f).coerceAtLeast(2f), barH)
                    )
                }

                // Multi-harmonic oscilloscope wave
                val wavePath = Path()
                val cy = size.height * 0.5f
                val steps = 96
                for (i in 0..steps) {
                    val u = i.toFloat() / steps
                    val x = u * size.width
                    val envelope = kotlin.math.sin(u * kotlin.math.PI.toFloat())
                    val yOff = (
                        0.60f * kotlin.math.sin(u * 16f - phase * 2f) +
                        0.30f * kotlin.math.sin(u * 34f + phase * 3f) +
                        0.15f * kotlin.math.cos(u * 52f - phase)
                    ) * envelope * (size.height * 0.28f)
                    if (i == 0) wavePath.moveTo(x, cy + yOff) else wavePath.lineTo(x, cy + yOff)
                }
                drawPath(
                    path = wavePath,
                    color = QAudioColors.LabCyan.copy(alpha = 0.85f),
                    style = Stroke(width = 2.2.dp.toPx())
                )

                // Sweeping cyan radar scan beam
                val beamX = size.width * sweep
                val trailW = 64.dp.toPx()
                val left = (beamX - trailW).coerceAtLeast(0f)
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, QAudioColors.LabCyan.copy(alpha = 0.28f)),
                        startX = left,
                        endX = beamX
                    ),
                    topLeft = Offset(left, 0f),
                    size = Size(beamX - left, size.height)
                )
                drawLine(
                    color = QAudioColors.LabCyan,
                    start = Offset(beamX, 0f),
                    end = Offset(beamX, size.height),
                    strokeWidth = 2.dp.toPx()
                )
            }

            Text(
                text = "DSP ENGINE • ANALYZING",
                style = MonoReadoutStyle,
                fontSize = 10.sp,
                color = QAudioColors.LabCyan,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = fileName,
            style = MaterialTheme.typography.titleSmall,
            color = QAudioColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Computing FFT spectrogram, LUFS, true bits & stereo phase…",
            style = MaterialTheme.typography.bodySmall,
            color = QAudioColors.TextSecondary
        )
    }
}
