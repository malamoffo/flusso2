package com.flusso.app.ui.model

enum class FlussoSection(val index: Int) {
    SAVED(0),
    INBOX(1),
    REDDIT(2);

    companion object {
        fun fromIndex(index: Int): FlussoSection =
            entries.getOrElse(index) { INBOX }
    }
}

enum class RedditSort(val label: String) {
    HOT("Hot"),
    TOP("Top"),
    NEW("New");

    fun next(): RedditSort = when (this) {
        HOT -> TOP
        TOP -> NEW
        NEW -> HOT
    }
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

data class MainShellUiState(
    val activeSection: FlussoSection = FlussoSection.INBOX,
    val inboxUnreadOnly: Boolean = true,
    val savedUnreadOnly: Boolean = false,
    val redditSort: RedditSort = RedditSort.HOT,
    val isSearchOpen: Boolean = false,
    val searchQuery: String = "",
    val selectedEvidenzaFilter: EvidenzaFilter = EvidenzaFilter.ALL,
    val isRefreshing: Boolean = false,
    val refreshProgress: RefreshProgress? = null,
    val unreadCount: Int = 0,
    val savedCount: Int = 0,
    val redditUnreadCount: Int = 0,
    val isMarkAllDialogOpen: Boolean = false,
    val isSettingsOpen: Boolean = false
)
