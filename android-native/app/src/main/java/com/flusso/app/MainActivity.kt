package com.flusso.app

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.flusso.app.ui.screens.MainShellScreen
import com.flusso.app.ui.theme.FlussoTheme
import com.flusso.app.ui.viewmodel.FlussoViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: FlussoViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        enableHighRefreshRate()

        handleDeepLinkIntent(intent)

        setContent {
            FlussoTheme {
                MainShellScreen(
                    viewModel = viewModel,
                    onExitApp = { finish() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        enableHighRefreshRate()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableHighRefreshRate()
        }
    }

    private fun enableHighRefreshRate() {
        runCatching {
            val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            } ?: return

            val activeMode = currentDisplay.mode ?: return
            val bestMode = currentDisplay.supportedModes
                .filter {
                    it.physicalWidth == activeMode.physicalWidth &&
                        it.physicalHeight == activeMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
                ?: activeMode

            val params = window.attributes
            if (params.preferredDisplayModeId != bestMode.modeId) {
                params.preferredDisplayModeId = bestMode.modeId
                window.attributes = params
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                window.decorView.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        intent ?: return
        val articleId = intent.getStringExtra(EXTRA_OPEN_ARTICLE_ID)
        val section = intent.getStringExtra(EXTRA_OPEN_SECTION)

        if (!articleId.isNullOrBlank()) {
            intent.removeExtra(EXTRA_OPEN_ARTICLE_ID)
            lifecycleScope.launch {
                viewModel.openArticleById(articleId)
            }
        } else if (!section.isNullOrBlank()) {
            intent.removeExtra(EXTRA_OPEN_SECTION)
            viewModel.openSectionFromIntent(section)
        }
    }

    companion object {
        const val EXTRA_OPEN_ARTICLE_ID = "extra_open_article_id"
        const val EXTRA_OPEN_SECTION = "extra_open_section"
    }
}
