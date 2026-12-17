package com.flusso.app.data.repository

import com.flusso.app.BuildConfig
import com.flusso.app.data.network.FlussoHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class UpdateCheckResult(
    val hasUpdate: Boolean,
    val latestVersion: String,
    val releaseNotes: String? = null,
    val releaseUrl: String = "https://github.com/malamoffo/flusso2/releases/latest",
    val checkedAt: Long = System.currentTimeMillis()
)

object UpdateCheckRepository {
    suspend fun checkLatestRelease(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val current = BuildConfig.VERSION_NAME.removePrefix("v")
        val res = FlussoHttpClient.fetchText(
            url = "https://api.github.com/repos/malamoffo/flusso2/releases/latest",
            isRss = false
        )
        val json = JSONObject(res.body)
        val tagName = json.optString("tag_name", current).removePrefix("v")
        val notes = json.optString("body").takeIf { it.isNotBlank() && it != "null" }
        val htmlUrl = json.optString("html_url").ifBlank {
            "https://github.com/malamoffo/flusso2/releases/latest"
        }

        UpdateCheckResult(
            hasUpdate = isNewerVersion(tagName, current),
            latestVersion = tagName,
            releaseNotes = notes,
            releaseUrl = htmlUrl
        )
    }

    private fun isNewerVersion(remote: String, local: String): Boolean {
        val rParts = remote.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val lParts = local.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val l = lParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }
}
