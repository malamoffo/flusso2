package com.flusso.app

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.flusso.app.ui.screens.MainShellScreen
import com.flusso.app.ui.theme.FlussoTheme
import com.flusso.app.ui.viewmodel.FlussoViewModel
import com.flusso.app.util.FeedNotificationManager
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: FlussoViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Permission state is read dynamically in FeedNotificationManager & Settings
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        enableHighRefreshRate()

        requestNotificationPermissionOnceIfNeeded()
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

    private fun requestNotificationPermissionOnceIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!FeedNotificationManager.hasNotificationPermission(this) &&
                !FeedNotificationManager.hasAskedPermissionOnce(this)
            ) {
                FeedNotificationManager.markAskedPermissionOnce(this)
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        intent ?: return
        val articleId = intent.getStringExtra(FeedNotificationManager.EXTRA_OPEN_ARTICLE_ID)
        val section = intent.getStringExtra(FeedNotificationManager.EXTRA_OPEN_SECTION)

        if (!articleId.isNullOrBlank()) {
            intent.removeExtra(FeedNotificationManager.EXTRA_OPEN_ARTICLE_ID)
            lifecycleScope.launch {
                viewModel.openArticleById(articleId)
            }
        } else if (!section.isNullOrBlank()) {
            intent.removeExtra(FeedNotificationManager.EXTRA_OPEN_SECTION)
            viewModel.openSectionFromIntent(section)
        }
    }
}
