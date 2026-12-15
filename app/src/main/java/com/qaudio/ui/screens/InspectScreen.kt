package com.qaudio.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.qaudio.ui.InspectUiState
import com.qaudio.ui.InspectViewModel
import com.qaudio.ui.components.BitDepthView
import com.qaudio.ui.components.MetadataPanel
import com.qaudio.ui.components.SpectrogramCanvas
import com.qaudio.ui.components.SpectrogramPalette
import com.qaudio.ui.components.SpectrumRtaView
import com.qaudio.ui.components.VerdictCard
import com.qaudio.ui.theme.QAudioColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InspectScreen(viewModel: InspectViewModel) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val settings by viewModel.settings.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var showLabSheet by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.analyzeUri(context, uri)
        }
    }

    Scaffold(
        containerColor = QAudioColors.SurfaceGraphite,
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
                    IconButton(onClick = { showLabSheet = true }) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "Lab Settings",
                            tint = QAudioColors.LabCyan
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = QAudioColors.SurfaceGraphite
                )
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { picker.launch(arrayOf("audio/*", "*/*")) },
                icon = { Icon(Icons.Default.AudioFile, contentDescription = null) },
                text = { Text("Analyze File") },
                containerColor = QAudioColors.LabCyan,
                contentColor = QAudioColors.SurfaceGraphite
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            when (val state = uiState) {
                InspectUiState.Idle -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Drop in a FLAC, WAV, DSD, ALAC, or MP3",
                            style = MaterialTheme.typography.titleMedium,
                            color = QAudioColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Detects upsampled CDs, lossy transcodes & fake 24-bit files.",
                            style = MaterialTheme.typography.bodySmall,
                            color = QAudioColors.TextSecondary
                        )
                    }
                }

                is InspectUiState.Loading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = QAudioColors.LabCyan)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Analyzing ${state.fileName}…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = QAudioColors.TextSecondary
                        )
                    }
                }

                is InspectUiState.Error -> {
                    Text(
                        text = state.message,
                        color = QAudioColors.StatusDanger,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                is InspectUiState.Success -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        VerdictCard(fileName = state.fileName, result = state.result)

                        val tabs = listOf("Spectrogram", "Spectrum", "Bit-Depth", "Metadata")
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            tabs.forEachIndexed { index, label ->
                                SegmentedButton(
                                    selected = selectedTab == index,
                                    onClick = { selectedTab = index },
                                    shape = SegmentedButtonDefaults.itemShape(index, tabs.size)
                                ) {
                                    Text(label, maxLines = 1)
                                }
                            }
                        }

                        when (selectedTab) {
                            0 -> SpectrogramCanvas(
                                result = state.result,
                                dbFloor = settings.dbFloor,
                                palette = settings.palette
                            )
                            1 -> SpectrumRtaView(
                                result = state.result,
                                dbFloor = settings.dbFloor
                            )
                            2 -> BitDepthView(result = state.result)
                            3 -> MetadataPanel(result = state.result)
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Lab DSP Settings", style = MaterialTheme.typography.titleMedium)

                Text("FFT Size", style = MaterialTheme.typography.labelMedium, color = QAudioColors.TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(4096, 8192, 16384).forEach { size ->
                        FilterChip(
                            selected = settings.fftSize == size,
                            onClick = {
                                viewModel.updateSettings(context) { it.copy(fftSize = size) }
                            },
                            label = { Text("$size") }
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

                Text("Spectrogram Palette", style = MaterialTheme.typography.labelMedium, color = QAudioColors.TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
}
