package com.flusso.app.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.graphics.toColorInt

object BrowserHelper {
    fun openInAppBrowser(context: Context, url: String) {
        val safeUrl = url.trim()
        if (!safeUrl.startsWith("http://") && !safeUrl.startsWith("https://")) return

        val colorParams = CustomTabColorSchemeParams.Builder()
            .setToolbarColor("#0C1424".toColorInt())
            .setNavigationBarColor("#000000".toColorInt())
            .build()

        val customTabs = CustomTabsIntent.Builder()
            .setDefaultColorSchemeParams(colorParams)
            .setShowTitle(true)
            .build()

        runCatching {
            customTabs.launchUrl(context, Uri.parse(safeUrl))
        }.onFailure {
            val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        }
    }

    fun shareArticle(context: Context, title: String, url: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, "$title\n$url")
        }
        val chooser = Intent.createChooser(intent, "Condividi articolo").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
