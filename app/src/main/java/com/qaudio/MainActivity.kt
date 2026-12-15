package com.qaudio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qaudio.ui.InspectViewModel
import com.qaudio.ui.screens.InspectScreen
import com.qaudio.ui.theme.QAudioTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            QAudioTheme {
                val vm: InspectViewModel = viewModel()
                InspectScreen(viewModel = vm)
            }
        }
    }
}
