package com.flusso.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flusso.app.ui.screens.MainShellScreen
import com.flusso.app.ui.theme.FlussoTheme
import com.flusso.app.ui.viewmodel.FlussoViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        setContent {
            val viewModel: FlussoViewModel = viewModel()
            FlussoTheme {
                MainShellScreen(
                    viewModel = viewModel,
                    onExitApp = { finish() }
                )
            }
        }
    }
}
