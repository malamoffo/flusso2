package com.flusso.app.features.podcasts.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.flusso.app.features.podcasts.data.PodcastDatabase
import com.flusso.app.features.podcasts.data.PodcastEntity
import com.flusso.app.features.podcasts.data.PodcastEpisodeEntity
import com.flusso.app.features.podcasts.data.PodcastRepository
import com.flusso.app.features.podcasts.data.PodcastSearchResult
import com.flusso.app.features.podcasts.data.PodcastSearchService
import com.flusso.app.ui.model.RefreshProgress
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PodcastsUiState(
    val podcasts: List<PodcastEntity> = emptyList(),
    val allEpisodes: List<PodcastEpisodeEntity> = emptyList(),
    val visibleEpisodes: List<PodcastEpisodeEntity> = emptyList(),
    val savedEpisodes: List<PodcastEpisodeEntity> = emptyList(),
    val unreadCount: Int = 0,
    val savedCount: Int = 0,
    val selectedPodcastId: String = "all",
    val selectedEpisodeId: String? = null,
    val isRefreshing: Boolean = false,
    val refreshProgress: RefreshProgress? = null,
    val refreshError: String? = null,
    val isSearchDialogOpen: Boolean = false,
    val searchResults: List<PodcastSearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val searchError: String? = null,
    val activeCategoryId: String? = null,
    val categoryResults: List<PodcastSearchResult> = emptyList(),
    val isLoadingCategory: Boolean = false,
    val categoryError: String? = null,
    val previewTarget: PodcastSearchResult? = null,
    val previewPodcast: PodcastEntity? = null,
    val previewEpisodes: List<PodcastEpisodeEntity> = emptyList(),
    val isLoadingPreview: Boolean = false,
    val isImportingOpml: Boolean = false,
    val opmlImportMessage: String? = null,
    val opmlImportIsError: Boolean = false,
    val isAdding: Boolean = false,
    val addError: String? = null,
    val playback: PodcastPlaybackState = PodcastPlaybackState(),
    val activeEpisode: PodcastEpisodeEntity? = null,
    val loadingChaptersId: String? = null
)

private data class PodcastLocalInputs(
    val selectedPodcastId: String = "all",
    val selectedEpisodeId: String? = null,
    val isRefreshing: Boolean = false,
    val refreshProgress: RefreshProgress? = null,
    val refreshError: String? = null,
    val isSearchDialogOpen: Boolean = false,
    val searchResults: List<PodcastSearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val searchError: String? = null,
    val activeCategoryId: String? = null,
    val categoryResults: List<PodcastSearchResult> = emptyList(),
    val isLoadingCategory: Boolean = false,
    val categoryError: String? = null,
    val previewTarget: PodcastSearchResult? = null,
    val previewPodcast: PodcastEntity? = null,
    val previewEpisodes: List<PodcastEpisodeEntity> = emptyList(),
    val isLoadingPreview: Boolean = false,
    val isImportingOpml: Boolean = false,
    val opmlImportMessage: String? = null,
    val opmlImportIsError: Boolean = false,
    val isAdding: Boolean = false,
    val addError: String? = null,
    val searchQuery: String = "",
    val loadingChaptersId: String? = null,
    val inspectedEpisode: PodcastEpisodeEntity? = null
)

/**
 * Fully self-contained ViewModel for the Podcast module (parity with Web `usePodcastsFeature`).
 *
 * Key invariants for future maintainers / AI agents:
 * - **Read/unread policy**: NO scroll, open/view, or play auto-read. Read/Unread changes ONLY via
 *   the Mark All button or favoriting.
 * - **Transient `inspectedEpisode`**: When the user taps one of the latest-10 episodes inside a
 *   subscribed podcast dialog and it is read or absent from `podcast_episodes`,
 *   [openAndExpandEpisode] surfaces it at the top of `visibleEpisodes` without altering its DB read
 *   flag or inflating `unreadCount`. It clears on collapse/close, stays excluded from
 *   [markAllVisible], feeds `activeEpisode` for mini-player parity, caches chapters in memory, and
 *   is promoted to a persisted read favorite if the user taps the heart icon.
 * - **Startup sequence**: Prunes read/completed non-favorites, immediately pins existing artworks
 *   for offline Android Auto display, upgrades raw RSS feeds via Apple/Spreaker directories, starts
 *   feed refresh, and refreshes all latest-10 recent caches in the background.
 */
class PodcastViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = PodcastRepository(
        db = PodcastDatabase.getInstance(application),
        appContext = application.applicationContext
    )
    private val inputs = MutableStateFlow(PodcastLocalInputs())
    private val attemptedChaptersIds = HashSet<String>()
    private var searchJob: Job? = null
    private var categoryJob: Job? = null
    private var previewJob: Job? = null
    private var refreshJob: Job? = null

    private val audioPlayer = PodcastAudioPlayer(
        context = application,
        scope = viewModelScope,
        onPersistPosition = { episodeId, posSec ->
            viewModelScope.launch {
                repository.savePlaybackPosition(episodeId, posSec)
            }
        }
    )

    init {
        viewModelScope.launch {
            repository.pruneCompletedAndReadNonFavorites()
            if (repository.hasPodcasts()) {
                launch {
                    runCatching { repository.syncPinnedArtworks() }
                }
                runCatching { repository.syncRssPodcastsWithDirectories() }
                startRefresh(isManual = false)
                // Wait for refreshAll() to populate caches before checking if any podcast is still missing rows
                launch {
                    refreshJob?.join()
                    runCatching {
                        repository.refreshAllRecentCachesInBackground(limit = 10, onlyMissing = true)
                    }
                }
            }
        }
    }

    val playbackFlow: StateFlow<PodcastPlaybackState> = audioPlayer.state

    private val coarsePlaybackFlow = audioPlayer.state
        .map { it.copy(currentPositionSec = 0) }
        .distinctUntilChanged()

    val uiState: StateFlow<PodcastsUiState> = combine(
        repository.podcastsFlow,
        repository.episodesFlow,
        inputs,
        coarsePlaybackFlow
    ) { podcasts, episodes, inp, playback ->
        val q = inp.searchQuery.trim()
        val hasQ = q.isNotEmpty()

        val visibleBase = episodes.filter { ep ->
            if (ep.isRead) return@filter false
            if (inp.selectedPodcastId != "all" && ep.podcastId != inp.selectedPodcastId) return@filter false
            if (hasQ) {
                val hit = ep.title.contains(q, true) ||
                    ep.podcastTitle.contains(q, true) ||
                    ep.description.contains(q, true)
                if (!hit) return@filter false
            }
            true
        }

        val inspected = inp.inspectedEpisode
        val visible = if (
            inspected != null &&
            inp.selectedEpisodeId == inspected.id &&
            visibleBase.none { it.id == inspected.id }
        ) {
            val liveMatch = episodes.firstOrNull { it.id == inspected.id }
            listOf(liveMatch ?: inspected) + visibleBase
        } else {
            visibleBase
        }

        val saved = episodes.filter { ep ->
            if (!ep.isFavorite) return@filter false
            if (hasQ) {
                val hit = ep.title.contains(q, true) ||
                    ep.podcastTitle.contains(q, true) ||
                    ep.description.contains(q, true)
                if (!hit) return@filter false
            }
            true
        }

        val activeEp = playback.activeEpisodeId?.let { id ->
            episodes.firstOrNull { it.id == id }
                ?: inp.inspectedEpisode?.takeIf { it.id == id }
                ?: audioPlayer.activeEpisode.value?.takeIf { it.id == id }
        }

        PodcastsUiState(
            podcasts = podcasts,
            allEpisodes = episodes,
            visibleEpisodes = visible,
            savedEpisodes = saved,
            unreadCount = episodes.count { !it.isRead },
            savedCount = episodes.count { it.isFavorite },
            selectedPodcastId = inp.selectedPodcastId,
            selectedEpisodeId = inp.selectedEpisodeId,
            isRefreshing = inp.isRefreshing,
            refreshProgress = inp.refreshProgress,
            refreshError = inp.refreshError,
            isSearchDialogOpen = inp.isSearchDialogOpen,
            searchResults = inp.searchResults,
            isSearching = inp.isSearching,
            searchError = inp.searchError,
            activeCategoryId = inp.activeCategoryId,
            categoryResults = inp.categoryResults,
            isLoadingCategory = inp.isLoadingCategory,
            categoryError = inp.categoryError,
            previewTarget = inp.previewTarget,
            previewPodcast = inp.previewPodcast,
            previewEpisodes = inp.previewEpisodes,
            isLoadingPreview = inp.isLoadingPreview,
            isImportingOpml = inp.isImportingOpml,
            opmlImportMessage = inp.opmlImportMessage,
            opmlImportIsError = inp.opmlImportIsError,
            isAdding = inp.isAdding,
            addError = inp.addError,
            playback = playback,
            activeEpisode = activeEp,
            loadingChaptersId = inp.loadingChaptersId
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PodcastsUiState()
    )

    fun setSearchQuery(query: String) {
        inputs.value = inputs.value.copy(searchQuery = query)
    }

    fun setPodcastFilter(podcastId: String) {
        inputs.value = inputs.value.copy(selectedPodcastId = podcastId, selectedEpisodeId = null)
    }

    fun toggleEpisode(episode: PodcastEpisodeEntity) {
        // Deliberately does NOT mark as read when opening/viewing (requirement #5)
        val nextId = if (inputs.value.selectedEpisodeId == episode.id) null else episode.id
        inputs.value = inputs.value.copy(
            selectedEpisodeId = nextId,
            inspectedEpisode = if (nextId == null) null else inputs.value.inspectedEpisode?.takeIf { it.id == nextId }
        )
        if (nextId != null) {
            ensureChaptersLoaded(episode)
        }
    }

    fun openAndExpandEpisode(episode: PodcastEpisodeEntity) {
        val nextPodcastFilter = if (inputs.value.selectedPodcastId != "all" && inputs.value.selectedPodcastId != episode.podcastId) {
            "all"
        } else {
            inputs.value.selectedPodcastId
        }
        val alreadyUnreadInDb = uiState.value.allEpisodes.any { it.id == episode.id && !it.isRead } &&
            inputs.value.searchQuery.isBlank()
        inputs.value = inputs.value.copy(
            selectedPodcastId = nextPodcastFilter,
            selectedEpisodeId = episode.id,
            inspectedEpisode = if (alreadyUnreadInDb) null else episode
        )
        ensureChaptersLoaded(episode)
    }

    fun closeEpisode() {
        if (inputs.value.selectedEpisodeId != null || inputs.value.inspectedEpisode != null) {
            inputs.value = inputs.value.copy(selectedEpisodeId = null, inspectedEpisode = null)
        }
    }

    fun ensureChaptersLoaded(episode: PodcastEpisodeEntity) {
        if (!episode.chaptersJson.isNullOrBlank()) return
        if (episode.chaptersUrl.isNullOrBlank()) return
        if (!attemptedChaptersIds.add(episode.id)) return
        viewModelScope.launch {
            inputs.value = inputs.value.copy(loadingChaptersId = episode.id)
            val chapters = repository.fetchAndSaveChapters(episode)
            val currentInspected = inputs.value.inspectedEpisode
            if (chapters.isNotEmpty() && currentInspected?.id == episode.id) {
                val serialized = com.flusso.app.features.podcasts.data.PodcastChaptersService.serialize(chapters)
                inputs.value = inputs.value.copy(
                    inspectedEpisode = currentInspected.copy(chaptersJson = serialized)
                )
            }
            if (inputs.value.loadingChaptersId == episode.id) {
                inputs.value = inputs.value.copy(loadingChaptersId = null)
            }
        }
    }

    fun togglePlayEpisode(episode: PodcastEpisodeEntity) {
        ensureChaptersLoaded(episode)
        audioPlayer.togglePlayEpisode(episode)
    }

    fun togglePlayPause() {
        audioPlayer.togglePlayPause()
    }

    fun seekTo(targetSec: Int, episode: PodcastEpisodeEntity? = null) {
        audioPlayer.seekTo(targetSec, episode)
    }

    fun skipBy(deltaSec: Int, episode: PodcastEpisodeEntity? = null) {
        audioPlayer.skipBy(deltaSec, episode)
    }

    fun jumpToChapter(episode: PodcastEpisodeEntity, startTimeSec: Int) {
        ensureChaptersLoaded(episode)
        audioPlayer.loadAndPlay(episode, startTimeSec)
    }

    fun cyclePlaybackRate() {
        audioPlayer.cyclePlaybackRate()
    }

    fun stopAndClosePlayer() {
        audioPlayer.stopAndClose()
    }

    fun toggleFavorite(episode: PodcastEpisodeEntity) {
        viewModelScope.launch {
            val live = uiState.value.allEpisodes.firstOrNull { it.id == episode.id }
            val wasReadFav = live != null && live.isRead && live.isFavorite
            repository.toggleFavorite(episode)
            if (wasReadFav && inputs.value.selectedEpisodeId == episode.id) {
                inputs.value = inputs.value.copy(selectedEpisodeId = null, inspectedEpisode = null)
            }
        }
    }

    fun markAllVisible() {
        val current = uiState.value
        val inspectedId = inputs.value.inspectedEpisode?.id
        val ids = current.visibleEpisodes
            .filter { ep -> ep.id != inspectedId && !ep.isRead }
            .map { it.id }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.markReadBulk(ids, isRead = true)
        }
    }

    private fun startRefresh(isManual: Boolean) {
        if (inputs.value.isRefreshing) return
        refreshJob = viewModelScope.launch {
            try {
                inputs.value = inputs.value.copy(
                    isRefreshing = true,
                    refreshError = null,
                    refreshProgress = RefreshProgress(
                        current = 0,
                        total = uiState.value.podcasts.size.coerceAtLeast(1),
                        status = "Aggiornamento podcast...",
                        bytesDownloaded = 0L
                    )
                )
                val err = repository.refreshAll(isManual = isManual) { p ->
                    inputs.value = inputs.value.copy(refreshProgress = p)
                }
                inputs.value = inputs.value.copy(refreshError = err)
            } finally {
                inputs.value = inputs.value.copy(isRefreshing = false, refreshProgress = null)
            }
        }
    }

    fun refreshPodcasts() {
        if (inputs.value.isRefreshing) {
            refreshJob?.cancel()
            refreshJob = null
            inputs.value = inputs.value.copy(isRefreshing = false, refreshProgress = null)
            return
        }
        viewModelScope.launch {
            if (!repository.hasPodcasts()) return@launch
            startRefresh(isManual = true)
        }
    }

    fun setSearchDialogOpen(open: Boolean) {
        searchJob?.cancel()
        if (!open) {
            categoryJob?.cancel()
            previewJob?.cancel()
        }
        inputs.value = inputs.value.copy(
            isSearchDialogOpen = open,
            addError = null,
            searchError = null,
            searchResults = if (open) inputs.value.searchResults else emptyList(),
            isSearching = false,
            previewTarget = if (open) inputs.value.previewTarget else null,
            previewPodcast = if (open) inputs.value.previewPodcast else null,
            previewEpisodes = if (open) inputs.value.previewEpisodes else emptyList(),
            isLoadingPreview = false
        )
    }

    fun searchDirectory(rawQuery: String) {
        searchJob?.cancel()
        val trimmed = rawQuery.trim()
        if (trimmed.length < 2 || trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            inputs.value = inputs.value.copy(searchResults = emptyList(), isSearching = false, searchError = null)
            return
        }
        searchJob = viewModelScope.launch {
            delay(350L)
            inputs.value = inputs.value.copy(isSearching = true, searchError = null)
            val response = PodcastSearchService.search(trimmed)
            inputs.value = inputs.value.copy(
                searchResults = response.results,
                isSearching = false,
                searchError = response.partialError
            )
        }
    }

    fun toggleCategory(genreId: String) {
        categoryJob?.cancel()
        if (inputs.value.activeCategoryId == genreId) {
            inputs.value = inputs.value.copy(
                activeCategoryId = null,
                categoryResults = emptyList(),
                isLoadingCategory = false,
                categoryError = null
            )
            return
        }
        inputs.value = inputs.value.copy(
            activeCategoryId = genreId,
            categoryResults = emptyList(),
            isLoadingCategory = true,
            categoryError = null
        )
        categoryJob = viewModelScope.launch {
            runCatching { PodcastSearchService.fetchByCategory(genreId) }
                .onSuccess { items ->
                    inputs.value = inputs.value.copy(
                        categoryResults = items,
                        isLoadingCategory = false,
                        categoryError = null
                    )
                }
                .onFailure { err ->
                    inputs.value = inputs.value.copy(
                        isLoadingCategory = false,
                        categoryError = err.message ?: "Impossibile caricare la categoria."
                    )
                }
        }
    }

    fun openPreview(item: PodcastSearchResult) {
        previewJob?.cancel()
        val sourceLabel = if (item.sources.any { it.name.equals("APPLE", true) }) "apple" else "spreaker"
        val stub = PodcastEntity(
            id = item.id,
            title = item.title,
            author = item.author,
            feedUrl = item.feedUrl,
            websiteUrl = null,
            artworkUrl = item.artworkUrl,
            description = item.description,
            source = sourceLabel,
            lastFetched = null
        )
        inputs.value = inputs.value.copy(
            previewTarget = item,
            previewPodcast = stub,
            previewEpisodes = emptyList(),
            isLoadingPreview = true
        )
        previewJob = viewModelScope.launch {
            val res = repository.previewPodcast(
                feedUrl = item.feedUrl,
                titleHint = item.title,
                authorHint = item.author,
                artworkHint = item.artworkUrl,
                descriptionHint = item.description,
                source = sourceLabel
            )
            res.onSuccess { (pod, eps) ->
                if (inputs.value.previewTarget?.feedUrl == item.feedUrl) {
                    inputs.value = inputs.value.copy(
                        previewPodcast = pod,
                        previewEpisodes = eps,
                        isLoadingPreview = false
                    )
                }
            }.onFailure {
                if (inputs.value.previewTarget?.feedUrl == item.feedUrl) {
                    inputs.value = inputs.value.copy(isLoadingPreview = false)
                }
            }
        }
    }

    fun dismissPreview() {
        previewJob?.cancel()
        inputs.value = inputs.value.copy(
            previewTarget = null,
            previewPodcast = null,
            previewEpisodes = emptyList(),
            isLoadingPreview = false
        )
    }

    fun importOpmlXml(xml: String) {
        if (inputs.value.isImportingOpml) return
        viewModelScope.launch {
            inputs.value = inputs.value.copy(
                isImportingOpml = true,
                opmlImportMessage = null,
                opmlImportIsError = false
            )
            runCatching { PodcastSearchService.parseOpml(xml) }
                .onSuccess { entries ->
                    if (entries.isEmpty()) {
                        inputs.value = inputs.value.copy(
                            isImportingOpml = false,
                            opmlImportMessage = "Nessun feed podcast trovato nel file OPML.",
                            opmlImportIsError = true
                        )
                    } else {
                        val summary = repository.importOpmlEntries(entries)
                        val parts = mutableListOf("${summary.added} importati")
                        if (summary.skipped > 0) parts.add("${summary.skipped} già presenti")
                        if (summary.failed > 0) parts.add("${summary.failed} errori")
                        inputs.value = inputs.value.copy(
                            isImportingOpml = false,
                            opmlImportMessage = parts.joinToString(" · "),
                            opmlImportIsError = summary.added == 0 && summary.failed > 0
                        )
                    }
                }
                .onFailure { err ->
                    inputs.value = inputs.value.copy(
                        isImportingOpml = false,
                        opmlImportMessage = err.message ?: "File OPML non valido.",
                        opmlImportIsError = true
                    )
                }
        }
    }

    fun addPodcast(
        feedUrl: String,
        titleHint: String? = null,
        authorHint: String? = null,
        artworkHint: String? = null,
        descriptionHint: String? = null,
        source: String = "rss"
    ) {
        if (inputs.value.isAdding) return
        viewModelScope.launch {
            inputs.value = inputs.value.copy(isAdding = true, addError = null)
            val result = repository.addPodcast(
                feedUrl = feedUrl,
                titleHint = titleHint,
                authorHint = authorHint,
                artworkHint = artworkHint,
                descriptionHint = descriptionHint,
                source = source
            )
            result.onSuccess {
                inputs.value = inputs.value.copy(
                    isAdding = false,
                    addError = null,
                    isSearchDialogOpen = false,
                    previewTarget = null,
                    previewPodcast = null,
                    previewEpisodes = emptyList(),
                    isLoadingPreview = false
                )
            }.onFailure { err ->
                inputs.value = inputs.value.copy(
                    isAdding = false,
                    addError = err.message ?: "Impossibile aggiungere il podcast."
                )
            }
        }
    }

    fun removePodcast(podcastId: String) {
        if (uiState.value.activeEpisode?.podcastId == podcastId) {
            audioPlayer.stopAndClose()
        }
        viewModelScope.launch {
            repository.removePodcast(podcastId)
            inputs.value = inputs.value.copy(
                selectedPodcastId = if (inputs.value.selectedPodcastId == podcastId) "all" else inputs.value.selectedPodcastId,
                selectedEpisodeId = null
            )
        }
    }

    override fun onCleared() {
        audioPlayer.release()
        super.onCleared()
    }
}
