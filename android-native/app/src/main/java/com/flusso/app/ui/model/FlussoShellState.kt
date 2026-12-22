package com.flusso.app.ui.model

enum class FlussoSection(val index: Int) {
    SAVED(0),
    INBOX(1),
    // [PODCASTS-MODULE:BEGIN]
    PODCASTS(2),
    REDDIT(3);
    // [PODCASTS-MODULE:END]

    companion object {
        fun fromIndex(index: Int): FlussoSection =
            entries.getOrElse(index) { INBOX }
    }
}

enum class RedditSort(val label: String) {
    HOT("Hot"),
    NEW("New")
}

enum class EvidenzaFilter(val label: String) {
    ALL("Tutte le evidenze"),
    ALTA("⚡ Evidenza Alta"),
    MEDIA("✦ Evidenza Media"),
    BASSA("• Evidenza Bassa")
}

data class RefreshProgress(
    val current: Int,
    val total: Int,
    val status: String = "Updating feeds...",
    val bytesDownloaded: Long = 0L
)
