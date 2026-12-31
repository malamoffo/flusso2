package com.flusso.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.flusso.app.data.db.FlussoDatabase
import com.flusso.app.data.model.ArticleContentEntity
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.model.EvidenzaLevel
import com.flusso.app.data.model.FeedEntity
import com.flusso.app.data.model.RedditPostEntity
import com.flusso.app.data.model.RefreshLogEntity
import com.flusso.app.data.model.SettingsEntity
import com.flusso.app.data.model.SubredditEntity
import com.flusso.app.data.model.SwipeAction
import com.flusso.app.data.repository.ArticleContentRepository
import com.flusso.app.data.repository.BackupRepository
import com.flusso.app.data.repository.RedditComment
import com.flusso.app.data.repository.RedditRepository
import com.flusso.app.data.repository.RssRepository
import com.flusso.app.data.repository.UpdateCheckRepository
import com.flusso.app.data.repository.UpdateCheckResult
import com.flusso.app.ui.model.EvidenzaFilter
import com.flusso.app.ui.model.FlussoSection
import com.flusso.app.ui.model.RedditSort
import com.flusso.app.ui.model.RefreshProgress
import com.flusso.app.widget.FlussoLatestWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Immutable UI snapshot driving the native Android RSS, Saved, and Reddit shell.
 *
 * Key invariants for future maintainers / AI agents:
 * - **Refresh policy**: RSS refresh runs ONLY on app startup or when manually triggered (pull or
 *   button). Periodic background RSS WorkManager sync and new-content notifications are removed.
 * - **`stickyReadIds`**: Keeps articles marked read during the current Inbox Unread session visible
 *   in place until the user refreshes or switches tabs, preventing jarring list jumps while reading.
 * - **Mark All as Read**: Explicitly clears `stickyReadIds` and marks active RSS or Reddit items read.
 */
data class FlussoUiState(
    val activeSection: FlussoSection = FlussoSection.INBOX,
    val inboxUnreadOnly: Boolean = true,
    val redditSort: RedditSort = RedditSort.HOT,
    val isSearchOpen: Boolean = false,
    val searchQuery: String = "",
    val selectedSourceId: String = "all",
    val selectedEvidenza: EvidenzaFilter = EvidenzaFilter.ALL,
    val isRefreshing: Boolean = false,
    val refreshProgress: RefreshProgress? = null,
    val feeds: List<FeedEntity> = emptyList(),
    val inboxArticles: List<ArticleEntity> = emptyList(),
    val savedArticles: List<ArticleEntity> = emptyList(),
    val unreadCount: Int = 0,
    val savedCount: Int = 0,
    val redditUnreadCount: Int = 0,
    val settings: SettingsEntity = SettingsEntity(),
    val isMarkAllDialogOpen: Boolean = false,
    val isAddFeedDialogOpen: Boolean = false,
    val isAddSubredditDialogOpen: Boolean = false,
    val isSettingsOpen: Boolean = false,
    val isAddingFeed: Boolean = false,
    val isAddingSubreddit: Boolean = false,
    val errorMessage: String? = null,
    val selectedArticle: ArticleEntity? = null,
    val readerContent: ArticleContentEntity? = null,
    val isReaderLoading: Boolean = false,
    val selectedImageUrl: String? = null,
    val subreddits: List<SubredditEntity> = emptyList(),
    val redditPosts: List<RedditPostEntity> = emptyList(),
    val selectedSubreddit: String = "all",
    val isRedditRefreshing: Boolean = false,
    val isLoadingMoreReddit: Boolean = false,
    val selectedRedditPost: RedditPostEntity? = null,
    val redditComments: List<RedditComment> = emptyList(),
    val isRedditCommentsLoading: Boolean = false,
    val redditCommentsError: String? = null,
    val articleCountByFeed: Map<String, Int> = emptyMap(),
    val latestPubDateByFeed: Map<String, Long> = emptyMap(),
    val errorLogs: List<RefreshLogEntity> = emptyList(),
    val updateCheckResult: UpdateCheckResult? = null,
    val isCheckingUpdates: Boolean = false,
    val xmlViewerContent: String? = null,
    val isXmlLoading: Boolean = false,
    val xmlViewerError: String? = null,
    val statusNotice: String? = null
)

private data class FilterUiInputs(
    val activeSection: FlussoSection = FlussoSection.INBOX,
    val inboxUnreadOnly: Boolean = true,
    val redditSort: RedditSort = RedditSort.HOT,
    val isSearchOpen: Boolean = false,
    val searchQuery: String = "",
    val selectedSourceId: String = "all",
    val selectedSubreddit: String = "all",
    val selectedEvidenza: EvidenzaFilter = EvidenzaFilter.ALL,
    val isMarkAllDialogOpen: Boolean = false,
    val isAddFeedDialogOpen: Boolean = false,
    val isAddSubredditDialogOpen: Boolean = false,
    val isSettingsOpen: Boolean = false,
    val isAddingFeed: Boolean = false,
    val isAddingSubreddit: Boolean = false,
    val isRedditRefreshing: Boolean = false,
    val isLoadingMoreReddit: Boolean = false,
    val errorMessage: String? = null,
    val stickyReadIds: Set<String> = emptySet()
)

private data class ReaderUiInputs(
    val selectedArticle: ArticleEntity? = null,
    val readerContent: ArticleContentEntity? = null,
    val isReaderLoading: Boolean = false,
    val selectedImageUrl: String? = null,
    val selectedRedditPost: RedditPostEntity? = null,
    val redditComments: List<RedditComment> = emptyList(),
    val isRedditCommentsLoading: Boolean = false,
    val redditCommentsError: String? = null
)

private data class SettingsUiInputs(
    val updateCheckResult: UpdateCheckResult? = null,
    val isCheckingUpdates: Boolean = false,
    val xmlViewerContent: String? = null,
    val isXmlLoading: Boolean = false,
    val xmlViewerError: String? = null,
    val statusNotice: String? = null
)

class FlussoViewModel(application: Application) : AndroidViewModel(application) {
    private val db = FlussoDatabase.getInstance(application)
    private val rssRepository = RssRepository(db)
    private val articleContentRepository = ArticleContentRepository(db)
    private val redditRepository = RedditRepository(db)
    private val backupRepository = BackupRepository(db)

    private val inputs = MutableStateFlow(FilterUiInputs())
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    private val readerInputs = MutableStateFlow(ReaderUiInputs())
    private val settingsInputs = MutableStateFlow(SettingsUiInputs())
    private var refreshJob: Job? = null
    private var redditRefreshJob: Job? = null
    private var readerLoadJob: Job? = null
    private var redditCommentsJob: Job? = null

    private val dataFlow = combine(
        rssRepository.feedsFlow,
        rssRepository.articlesFlow,
        redditRepository.subredditsFlow,
        redditRepository.postsFlow
    ) { feeds, articles, subreddits, redditPosts ->
        var unreadCount = 0
        var savedCount = 0
        val countsByFeed = HashMap<String, Int>(feeds.size.coerceAtLeast(8))
        val latestByFeed = HashMap<String, Long>(feeds.size.coerceAtLeast(8))
        val articlesById = HashMap<String, ArticleEntity>(articles.size.coerceAtLeast(16))

        for (art in articles) {
            articlesById[art.id] = art
            if (!art.isRead) unreadCount++
            if (art.isFavorite) savedCount++
            countsByFeed[art.feedId] = (countsByFeed[art.feedId] ?: 0) + 1
            val prevLatest = latestByFeed[art.feedId] ?: 0L
            if (art.pubDate > prevLatest) {
                latestByFeed[art.feedId] = art.pubDate
            }
        }

        var redditUnreadCount = 0
        val redditPostsById = HashMap<String, RedditPostEntity>(redditPosts.size.coerceAtLeast(16))
        for (post in redditPosts) {
            redditPostsById[post.id] = post
            if (!post.isRead) redditUnreadCount++
        }

        DataSnapshot(
            feeds = feeds,
            articles = articles,
            subreddits = subreddits,
            redditPosts = redditPosts,
            unreadCount = unreadCount,
            savedCount = savedCount,
            redditUnreadCount = redditUnreadCount,
            articleCountByFeed = countsByFeed,
            latestPubDateByFeed = latestByFeed,
            articlesById = articlesById,
            redditPostsById = redditPostsById
        )
    }.flowOn(Dispatchers.Default)

    private val diagnosticsFlow = combine(
        db.settingsDao().observeSettings(),
        db.refreshLogDao().observeLogs(),
        settingsInputs
    ) { storedSettings, refreshLogs, extra ->
        val normalized = normalizeSettings(storedSettings ?: SettingsEntity())
        DiagnosticsSnapshot(
            settings = normalized,
            errorLogs = refreshLogs.filter { it.status == "error" },
            extra = extra
        )
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<FlussoUiState> = combine(
        inputs,
        readerInputs,
        dataFlow,
        diagnosticsFlow,
        rssRepository.progress
    ) { ui, reader, data, diag, progress ->
        val settings = diag.settings
        val query = ui.searchQuery.trim().lowercase()
        val hasQuery = query.isNotEmpty()
        val filterEvidenza = ui.selectedEvidenza
        val sourceId = ui.selectedSourceId

        val filteredInbox = ArrayList<ArticleEntity>(data.articles.size)
        val savedList = ArrayList<ArticleEntity>(data.savedCount.coerceAtLeast(4))

        for (art in data.articles) {
            val matchesQuery = !hasQuery ||
                art.title.contains(query, ignoreCase = true) ||
                (art.contentSnippet?.contains(query, ignoreCase = true) == true)

            if (art.isFavorite && matchesQuery) {
                savedList.add(art)
            }

            if (ui.inboxUnreadOnly && art.isRead && art.id !in ui.stickyReadIds) continue
            if (sourceId != "all" && art.feedId != sourceId) continue
            val matchesEvidenza = when (filterEvidenza) {
                EvidenzaFilter.ALTA -> art.evidenza == EvidenzaLevel.ALTA
                EvidenzaFilter.MEDIA -> art.evidenza == EvidenzaLevel.MEDIA
                EvidenzaFilter.BASSA -> art.evidenza == EvidenzaLevel.BASSA
                EvidenzaFilter.ALL -> true
            }
            if (matchesEvidenza && matchesQuery) {
                filteredInbox.add(art)
            }
        }

        val filteredReddit = data.redditPosts
            .filter { post ->
                if (ui.selectedSubreddit != "all" && !post.subredditName.equals(ui.selectedSubreddit, true)) {
                    return@filter false
                }
                if (hasQuery) {
                    val hitTitle = post.title.contains(query, ignoreCase = true)
                    val hitSub = post.subredditName.contains(query, ignoreCase = true)
                    val hitAuthor = post.author.contains(query, ignoreCase = true)
                    if (!hitTitle && !hitSub && !hitAuthor) return@filter false
                }
                true
            }
            .let { list ->
                if (ui.redditSort == RedditSort.HOT) {
                    list.sortedWith(compareByDescending<RedditPostEntity> { it.score + it.numComments * 2 }.thenByDescending { it.createdUtc })
                } else {
                    list.sortedByDescending { it.createdUtc }
                }
            }

        val resolvedSelected = reader.selectedArticle?.let { sel ->
            data.articlesById[sel.id] ?: sel
        }
        val resolvedRedditPost = reader.selectedRedditPost?.let { sel ->
            data.redditPostsById[sel.id] ?: sel
        }

        FlussoUiState(
            activeSection = ui.activeSection,
            inboxUnreadOnly = ui.inboxUnreadOnly,
            redditSort = ui.redditSort,
            isSearchOpen = ui.isSearchOpen,
            searchQuery = ui.searchQuery,
            selectedSourceId = ui.selectedSourceId,
            selectedEvidenza = ui.selectedEvidenza,
            isRefreshing = progress != null,
            refreshProgress = progress,
            feeds = data.feeds,
            inboxArticles = filteredInbox,
            savedArticles = savedList,
            unreadCount = data.unreadCount,
            savedCount = data.savedCount,
            redditUnreadCount = data.redditUnreadCount,
            settings = settings,
            isMarkAllDialogOpen = ui.isMarkAllDialogOpen,
            isAddFeedDialogOpen = ui.isAddFeedDialogOpen,
            isAddSubredditDialogOpen = ui.isAddSubredditDialogOpen,
            isSettingsOpen = ui.isSettingsOpen,
            isAddingFeed = ui.isAddingFeed,
            isAddingSubreddit = ui.isAddingSubreddit,
            errorMessage = ui.errorMessage,
            selectedArticle = resolvedSelected,
            readerContent = reader.readerContent,
            isReaderLoading = reader.isReaderLoading,
            selectedImageUrl = reader.selectedImageUrl,
            subreddits = data.subreddits,
            redditPosts = filteredReddit,
            selectedSubreddit = ui.selectedSubreddit,
            isRedditRefreshing = ui.isRedditRefreshing,
            isLoadingMoreReddit = ui.isLoadingMoreReddit,
            selectedRedditPost = resolvedRedditPost,
            redditComments = reader.redditComments,
            isRedditCommentsLoading = reader.isRedditCommentsLoading,
            redditCommentsError = reader.redditCommentsError,
            articleCountByFeed = data.articleCountByFeed,
            latestPubDateByFeed = data.latestPubDateByFeed,
            errorLogs = diag.errorLogs,
            updateCheckResult = diag.extra.updateCheckResult,
            isCheckingUpdates = diag.extra.isCheckingUpdates,
            xmlViewerContent = diag.extra.xmlViewerContent,
            isXmlLoading = diag.extra.isXmlLoading,
            xmlViewerError = diag.extra.xmlViewerError,
            statusNotice = diag.extra.statusNotice
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = FlussoUiState()
        )

    init {
        viewModelScope.launch {
            if (db.settingsDao().getSettings() == null) {
                db.settingsDao().save(SettingsEntity())
            }
        }
        refreshFeeds()
        refreshReddit(silentIfEmpty = true)
    }

    fun onSectionSelectedFromPager(section: FlussoSection) {
        if (inputs.value.activeSection != section) {
            closeArticle()
            closeRedditPost()
            _searchQuery.value = ""
            inputs.value = inputs.value.copy(
                activeSection = section,
                selectedSourceId = "all",
                isSearchOpen = false,
                searchQuery = "",
                stickyReadIds = emptySet()
            )
        }
    }

    /**
     * Bottom Bar tap rules (matching App.tsx handleFilterChange):
     * - Tapping active Inbox icon toggles Unread <-> All
     * - Tapping active Reddit icon toggles Trending (HOT) <-> New (NEW)
     * - Switching via Bottom Bar to Inbox shows All, to Reddit selects New
     */
    fun onBottomBarSectionTap(target: FlussoSection) {
        val current = inputs.value
        if (current.isSettingsOpen) {
            inputs.value = current.copy(
                isSettingsOpen = false,
                activeSection = target,
                stickyReadIds = emptySet()
            )
            return
        }

        if (current.activeSection == target) {
            when (target) {
                FlussoSection.INBOX -> {
                    inputs.value = current.copy(
                        inboxUnreadOnly = !current.inboxUnreadOnly,
                        stickyReadIds = emptySet()
                    )
                }
                FlussoSection.REDDIT -> {
                    val nextSort = if (current.redditSort == RedditSort.NEW) RedditSort.HOT else RedditSort.NEW
                    inputs.value = current.copy(redditSort = nextSort)
                    refreshReddit(silentIfEmpty = false)
                }
                FlussoSection.SAVED -> Unit
                // [PODCASTS-MODULE:BEGIN]
                FlussoSection.PODCASTS -> Unit
                // [PODCASTS-MODULE:END]
            }
        } else {
            closeArticle()
            closeRedditPost()
            _searchQuery.value = ""
            inputs.value = current.copy(
                activeSection = target,
                inboxUnreadOnly = if (target == FlussoSection.INBOX) false else current.inboxUnreadOnly,
                redditSort = if (target == FlussoSection.REDDIT) RedditSort.NEW else current.redditSort,
                isSearchOpen = false,
                searchQuery = "",
                selectedSourceId = "all",
                selectedSubreddit = "all",
                stickyReadIds = emptySet()
            )
            if (target == FlussoSection.REDDIT && uiState.value.redditPosts.isEmpty()) {
                refreshReddit(silentIfEmpty = true)
            }
        }
    }

    fun refreshActiveSection() {
        if (inputs.value.activeSection == FlussoSection.REDDIT) {
            refreshReddit(silentIfEmpty = false)
        } else {
            refreshFeeds()
        }
    }

    fun refreshFeeds() {
        val currentJob = refreshJob
        if (currentJob != null && currentJob.isActive) {
            currentJob.cancel()
            refreshJob = null
            return
        }
        inputs.value = inputs.value.copy(stickyReadIds = emptySet())
        refreshJob = viewModelScope.launch {
            rssRepository.refreshAllFeeds(3)
            FlussoLatestWidgetProvider.updateAll(getApplication())
        }
    }

    fun refreshReddit(silentIfEmpty: Boolean = false) {
        redditRefreshJob?.cancel()
        redditRefreshJob = viewModelScope.launch {
            if (!silentIfEmpty) {
                inputs.value = inputs.value.copy(isRedditRefreshing = true)
            }
            runCatching {
                redditRepository.refreshAllSubreddits(
                    sort = inputs.value.redditSort,
                    retentionDays = 3
                )
            }
            inputs.value = inputs.value.copy(isRedditRefreshing = false)
        }
    }

    fun loadMoreReddit() {
        if (inputs.value.isLoadingMoreReddit || inputs.value.isRedditRefreshing) return
        viewModelScope.launch {
            inputs.value = inputs.value.copy(isLoadingMoreReddit = true)
            runCatching { redditRepository.loadMore(inputs.value.redditSort) }
            inputs.value = inputs.value.copy(isLoadingMoreReddit = false)
        }
    }

    fun addFeed(url: String) {
        if (url.isBlank()) return
        viewModelScope.launch {
            inputs.value = inputs.value.copy(isAddingFeed = true, errorMessage = null)
            try {
                rssRepository.addFeed(url)
                FlussoLatestWidgetProvider.updateAll(getApplication())
                inputs.value = inputs.value.copy(isAddingFeed = false, isAddFeedDialogOpen = false)
            } catch (e: Exception) {
                inputs.value = inputs.value.copy(
                    isAddingFeed = false,
                    errorMessage = e.message ?: "Impossibile aggiungere il feed"
                )
            }
        }
    }

    fun addSubreddit(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            inputs.value = inputs.value.copy(isAddingSubreddit = true, errorMessage = null)
            try {
                redditRepository.addSubreddit(name)
                inputs.value = inputs.value.copy(isAddingSubreddit = false, isAddSubredditDialogOpen = false)
            } catch (e: Exception) {
                inputs.value = inputs.value.copy(
                    isAddingSubreddit = false,
                    errorMessage = e.message ?: "Impossibile aggiungere il subreddit"
                )
            }
        }
    }

    fun removeSubreddit(id: String) {
        viewModelScope.launch { redditRepository.removeSubreddit(id) }
    }

    fun markArticleAsRead(articleId: String) {
        viewModelScope.launch {
            rssRepository.markAsRead(articleId)
            runCatching { FlussoLatestWidgetProvider.updateAll(getApplication()) }
        }
    }

    fun markVisibleArticlesAsRead(ids: List<String>) {
        if (ids.isEmpty()) return
        inputs.update { current ->
            if (current.activeSection == FlussoSection.INBOX && current.inboxUnreadOnly) {
                current.copy(stickyReadIds = current.stickyReadIds + ids)
            } else {
                current
            }
        }
        viewModelScope.launch {
            rssRepository.markIdsAsRead(ids)
            runCatching { FlussoLatestWidgetProvider.updateAll(getApplication()) }
        }
    }

    fun toggleFavorite(article: ArticleEntity) {
        viewModelScope.launch { rssRepository.toggleFavorite(article) }
    }

    fun markAllAsRead() {
        val isReddit = inputs.value.activeSection == FlussoSection.REDDIT
        val targetIds = if (isReddit) {
            uiState.value.redditPosts.filter { !it.isRead }.map { it.id }
        } else {
            uiState.value.inboxArticles.filter { !it.isRead }.map { it.id }
        }
        inputs.update { current ->
            current.copy(
                isMarkAllDialogOpen = false,
                stickyReadIds = if (isReddit) current.stickyReadIds else emptySet()
            )
        }
        if (targetIds.isEmpty()) return
        viewModelScope.launch {
            if (isReddit) {
                redditRepository.markIdsAsRead(targetIds)
            } else {
                rssRepository.markIdsAsRead(targetIds)
                runCatching { FlussoLatestWidgetProvider.updateAll(getApplication()) }
            }
        }
    }

    fun toggleSearch() {
        inputs.value = inputs.value.copy(isSearchOpen = !inputs.value.isSearchOpen)
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
        inputs.value = inputs.value.copy(searchQuery = query)
    }

    fun setEvidenzaFilter(evidenza: EvidenzaFilter) {
        inputs.value = inputs.value.copy(selectedEvidenza = evidenza)
    }

    fun setSourceFilter(sourceId: String) {
        inputs.value = inputs.value.copy(selectedSourceId = sourceId)
    }

    fun setSubredditFilter(subreddit: String) {
        inputs.value = inputs.value.copy(selectedSubreddit = subreddit)
    }

    fun setMarkAllDialogOpen(open: Boolean) {
        inputs.value = inputs.value.copy(isMarkAllDialogOpen = open)
    }

    fun setAddFeedDialogOpen(open: Boolean) {
        inputs.value = inputs.value.copy(isAddFeedDialogOpen = open, errorMessage = null)
    }

    fun setAddSubredditDialogOpen(open: Boolean) {
        inputs.value = inputs.value.copy(isAddSubredditDialogOpen = open, errorMessage = null)
    }

    fun toggleSettingsOpen() {
        inputs.value = inputs.value.copy(isSettingsOpen = !inputs.value.isSettingsOpen)
    }

    fun clearError() {
        inputs.value = inputs.value.copy(errorMessage = null)
    }

    fun toggleArticle(article: ArticleEntity) {
        if (readerInputs.value.selectedArticle?.id == article.id) {
            closeArticle()
        } else {
            openArticle(article)
        }
    }

    fun openArticle(article: ArticleEntity) {
        val latest = uiState.value.inboxArticles.firstOrNull { it.id == article.id }
            ?: uiState.value.savedArticles.firstOrNull { it.id == article.id }
            ?: article
        if (!latest.isRead || !article.isRead) {
            inputs.update { current ->
                if (current.activeSection == FlussoSection.INBOX && current.inboxUnreadOnly) {
                    current.copy(stickyReadIds = current.stickyReadIds + article.id)
                } else {
                    current
                }
            }
            markArticleAsRead(article.id)
        }
        readerLoadJob?.cancel()
        readerInputs.value = readerInputs.value.copy(
            selectedArticle = article,
            readerContent = null,
            isReaderLoading = true
        )
        readerLoadJob = viewModelScope.launch {
            val content = runCatching {
                articleContentRepository.getOrFetchArticleContent(article)
            }.getOrNull()
            if (readerInputs.value.selectedArticle?.id == article.id) {
                readerInputs.value = readerInputs.value.copy(
                    readerContent = content,
                    isReaderLoading = false
                )
            }
        }
    }

    fun closeArticle() {
        readerLoadJob?.cancel()
        readerInputs.value = readerInputs.value.copy(
            selectedArticle = null,
            readerContent = null,
            isReaderLoading = false
        )
    }

    fun openNextArticle() {
        val state = uiState.value
        val current = state.selectedArticle ?: return
        val list = if (state.activeSection == FlussoSection.SAVED) state.savedArticles else state.inboxArticles
        val idx = list.indexOfFirst { it.id == current.id }
        if (idx >= 0 && idx + 1 < list.size) {
            openArticle(list[idx + 1])
        }
    }

    fun openPrevArticle() {
        val state = uiState.value
        val current = state.selectedArticle ?: return
        val list = if (state.activeSection == FlussoSection.SAVED) state.savedArticles else state.inboxArticles
        val idx = list.indexOfFirst { it.id == current.id }
        if (idx > 0) {
            openArticle(list[idx - 1])
        }
    }

    fun toggleRedditPost(post: RedditPostEntity) {
        if (readerInputs.value.selectedRedditPost?.id == post.id) {
            closeRedditPost()
        } else {
            openRedditPost(post)
        }
    }

    fun openRedditPost(post: RedditPostEntity, forceRefreshComments: Boolean = false) {
        if (!post.isRead) {
            viewModelScope.launch { redditRepository.markAsRead(post.id) }
        }
        redditCommentsJob?.cancel()
        readerInputs.value = readerInputs.value.copy(
            selectedRedditPost = post,
            redditComments = emptyList(),
            isRedditCommentsLoading = true,
            redditCommentsError = null
        )
        redditCommentsJob = viewModelScope.launch {
            runCatching {
                redditRepository.fetchComments(post, forceRefresh = forceRefreshComments)
            }.onSuccess { result ->
                if (readerInputs.value.selectedRedditPost?.id == post.id) {
                    readerInputs.value = readerInputs.value.copy(
                        redditComments = result.comments,
                        isRedditCommentsLoading = false,
                        redditCommentsError = null
                    )
                }
            }.onFailure {
                if (readerInputs.value.selectedRedditPost?.id == post.id) {
                    readerInputs.value = readerInputs.value.copy(
                        isRedditCommentsLoading = false,
                        redditCommentsError = "Errore di connessione a Reddit. Riprova più tardi."
                    )
                }
            }
        }
    }

    fun retryRedditComments() {
        val post = readerInputs.value.selectedRedditPost ?: return
        openRedditPost(post, forceRefreshComments = true)
    }

    fun closeRedditPost() {
        redditCommentsJob?.cancel()
        readerInputs.value = readerInputs.value.copy(
            selectedRedditPost = null,
            redditComments = emptyList(),
            isRedditCommentsLoading = false,
            redditCommentsError = null
        )
    }

    fun openNextRedditPost() {
        val state = uiState.value
        val current = state.selectedRedditPost ?: return
        val list = state.redditPosts
        val idx = list.indexOfFirst { it.id == current.id }
        if (idx >= 0 && idx + 1 < list.size) {
            openRedditPost(list[idx + 1])
        }
    }

    fun openPrevRedditPost() {
        val state = uiState.value
        val current = state.selectedRedditPost ?: return
        val list = state.redditPosts
        val idx = list.indexOfFirst { it.id == current.id }
        if (idx > 0) {
            openRedditPost(list[idx - 1])
        }
    }

    fun openImageViewer(url: String) {
        readerInputs.value = readerInputs.value.copy(selectedImageUrl = url)
    }

    fun closeImageViewer() {
        readerInputs.value = readerInputs.value.copy(selectedImageUrl = null)
    }

    fun openArticleById(articleId: String) {
        viewModelScope.launch {
            val article = db.articleDao().getById(articleId) ?: return@launch
            inputs.value = inputs.value.copy(
                activeSection = FlussoSection.INBOX,
                isSettingsOpen = false
            )
            openArticle(article)
        }
    }

    fun openSectionFromIntent(sectionName: String) {
        val target = when (sectionName.lowercase()) {
            // [PODCASTS-MODULE:BEGIN]
            "podcasts" -> FlussoSection.PODCASTS
            // [PODCASTS-MODULE:END]
            "reddit" -> FlussoSection.REDDIT
            "saved" -> FlussoSection.SAVED
            else -> FlussoSection.INBOX
        }
        inputs.value = inputs.value.copy(
            activeSection = target,
            isSettingsOpen = false,
            stickyReadIds = emptySet()
        )
    }

    fun updateSettings(transform: (SettingsEntity) -> SettingsEntity) {
        viewModelScope.launch {
            val current = normalizeSettings(db.settingsDao().getSettings() ?: SettingsEntity())
            val updated = normalizeSettings(transform(current))
            db.settingsDao().save(updated)
        }
    }

    private fun normalizeSettings(settings: SettingsEntity): SettingsEntity = settings.copy(
        swipeLeftAction = SwipeAction.NONE,
        swipeRightAction = SwipeAction.NONE,
        fontSize = "large",
        refreshIntervalMinutes = 0,
        themeColorHex = "#4F46E5",
        pureBlack = true,
        articleRetentionDays = 3,
        redditRetentionDays = 3
    )

    fun updateFeed(feedId: String, title: String, feedUrl: String) {
        viewModelScope.launch {
            rssRepository.updateFeed(feedId, title, feedUrl)
            settingsInputs.value = settingsInputs.value.copy(statusNotice = "Feed aggiornato")
        }
    }

    fun removeFeed(feedId: String) {
        viewModelScope.launch {
            rssRepository.removeFeed(feedId)
            FlussoLatestWidgetProvider.updateAll(getApplication())
        }
    }

    fun loadFeedXml(feedUrl: String) {
        settingsInputs.value = settingsInputs.value.copy(
            xmlViewerContent = null,
            isXmlLoading = true,
            xmlViewerError = null
        )
        viewModelScope.launch {
            runCatching { rssRepository.fetchRawXml(feedUrl) }
                .onSuccess { xml ->
                    settingsInputs.value = settingsInputs.value.copy(
                        xmlViewerContent = xml,
                        isXmlLoading = false,
                        xmlViewerError = null
                    )
                }
                .onFailure { err ->
                    settingsInputs.value = settingsInputs.value.copy(
                        isXmlLoading = false,
                        xmlViewerError = err.message ?: "Impossibile caricare il file XML del feed."
                    )
                }
        }
    }

    fun clearFeedXml() {
        settingsInputs.value = settingsInputs.value.copy(
            xmlViewerContent = null,
            isXmlLoading = false,
            xmlViewerError = null
        )
    }

    suspend fun buildOpmlExport(): String = backupRepository.exportOpml()

    fun importOpml(xmlInput: String, replaceExisting: Boolean) {
        viewModelScope.launch {
            runCatching { backupRepository.importOpml(xmlInput, replaceExisting) }
                .onSuccess { summary ->
                    settingsInputs.value = settingsInputs.value.copy(
                        statusNotice = "Importati ${summary.feedsImported} feed OPML"
                    )
                    refreshFeeds()
                }
                .onFailure { err ->
                    settingsInputs.value = settingsInputs.value.copy(
                        statusNotice = err.message ?: "Errore importazione OPML"
                    )
                }
        }
    }

    fun clearStatusNotice() {
        settingsInputs.value = settingsInputs.value.copy(statusNotice = null)
    }

    fun checkForUpdates() {
        settingsInputs.value = settingsInputs.value.copy(isCheckingUpdates = true)
        viewModelScope.launch {
            val result = runCatching { UpdateCheckRepository.checkLatestRelease() }.getOrNull()
            settingsInputs.value = settingsInputs.value.copy(
                isCheckingUpdates = false,
                updateCheckResult = result
            )
        }
    }

    fun clearRefreshErrorLogs() {
        viewModelScope.launch { db.refreshLogDao().clear() }
    }
}

private data class DataSnapshot(
    val feeds: List<FeedEntity>,
    val articles: List<ArticleEntity>,
    val subreddits: List<SubredditEntity>,
    val redditPosts: List<RedditPostEntity>,
    val unreadCount: Int,
    val savedCount: Int,
    val redditUnreadCount: Int,
    val articleCountByFeed: Map<String, Int>,
    val latestPubDateByFeed: Map<String, Long>,
    val articlesById: Map<String, ArticleEntity>,
    val redditPostsById: Map<String, RedditPostEntity>
)

private data class DiagnosticsSnapshot(
    val settings: SettingsEntity,
    val errorLogs: List<RefreshLogEntity>,
    val extra: SettingsUiInputs
)
