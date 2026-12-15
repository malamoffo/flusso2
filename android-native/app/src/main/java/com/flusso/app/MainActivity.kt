package com.flusso.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.flusso.app.ui.screens.MainShellScreen
import com.flusso.app.ui.theme.FlussoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        setContent {
            val viewModel: com.flusso.app.ui.viewmodel.FlussoViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
            val uiState by viewModel.uiState.androidx.compose.runtime.collectAsState()
            FlussoTheme(pureBlack = uiState.settings.pureBlack) {
                MainShellScreen(
                    viewModel = viewModel,
                    pureBlack = uiState.settings.pureBlack,
                    onExitApp = { finish() }
                )
            }
        }
    }
}
