package com.flusso.app.ui.screens

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.model.RedditPostEntity
import com.flusso.app.ui.components.FlussoAmbientBackground
import com.flusso.app.ui.components.FlussoBottomBar
import com.flusso.app.ui.components.FlussoFloatingActions
import com.flusso.app.ui.components.FlussoHeader
import com.flusso.app.ui.components.ImageViewerOverlay
import com.flusso.app.ui.components.MarkAllReadDialog
import com.flusso.app.ui.components.RedditPostCard
import com.flusso.app.ui.components.RssArticleCard
import com.flusso.app.ui.components.SectionGlowOverlay
import com.flusso.app.ui.model.EvidenzaFilter
import com.flusso.app.ui.model.FlussoSection
import com.flusso.app.ui.theme.FlussoColors
import com.flusso.app.ui.viewmodel.FlussoViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.absoluteValue

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainShellScreen(
    viewModel: FlussoViewModel = viewModel(),
    onExitApp: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(
        initialPage = FlussoSection.INBOX.index,
        pageCount = { FlussoSection.entries.size }
    )
    val scope = rememberCoroutineScope()

    val savedListState = rememberLazyListState()
    val inboxListState = rememberLazyListState()
    val redditListState = rememberLazyListState()

    val activeListState = when (uiState.activeSection) {
        FlussoSection.SAVED -> savedListState
        FlussoSection.INBOX -> inboxListState
        FlussoSection.REDDIT -> redditListState
    }

    val headerScrolled by remember(activeListState) {
        derivedStateOf {
            activeListState.firstVisibleItemIndex > 0 || activeListState.firstVisibleItemScrollOffset > 20
        }
    }

    var bottomBarVisible by remember { mutableStateOf(true) }
    var lastFirstVisibleItemIndex by remember { mutableStateOf(0) }
    var lastFirstVisibleItemScrollOffset by remember { mutableStateOf(0) }

    LaunchedEffect(activeListState, activeListState.firstVisibleItemIndex, activeListState.firstVisibleItemScrollOffset) {
        val currIdx = activeListState.firstVisibleItemIndex
        val currOffset = activeListState.firstVisibleItemScrollOffset
        val delta = (currIdx - lastFirstVisibleItemIndex) * 1000 + (currOffset - lastFirstVisibleItemScrollOffset)
        if (abs(delta) > 12) {
            if (delta > 0 && currIdx > 0) {
                bottomBarVisible = false
            } else if (delta < 0 || currIdx == 0) {
                bottomBarVisible = true
            }
            lastFirstVisibleItemIndex = currIdx
            lastFirstVisibleItemScrollOffset = currOffset
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        viewModel.onSectionSelectedFromPager(FlussoSection.fromIndex(pagerState.currentPage))
    }

    // Always start at the top and restore the floating bottom bar when opening a section or switching Unread/All
    var hasInitializedSection by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.activeSection, uiState.isSettingsOpen, uiState.inboxUnreadOnly) {
        if (!uiState.isSettingsOpen) {
            bottomBarVisible = true
            lastFirstVisibleItemIndex = 0
            lastFirstVisibleItemScrollOffset = 0
            if (!hasInitializedSection) {
                hasInitializedSection = true
                return@LaunchedEffect
            }
            when (uiState.activeSection) {
                FlussoSection.SAVED -> savedListState.scrollToItem(0)
                FlussoSection.INBOX -> inboxListState.scrollToItem(0)
                FlussoSection.REDDIT -> redditListState.scrollToItem(0)
            }
        }
    }

    var lastSelectedArticleId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(uiState.selectedArticle) {
        if (uiState.selectedArticle != null) {
            lastSelectedArticleId = uiState.selectedArticle?.id
        } else if (lastSelectedArticleId != null) {
            val id = lastSelectedArticleId
            lastSelectedArticleId = null
            val articles = when (uiState.activeSection) {
                FlussoSection.SAVED -> uiState.savedArticles
                FlussoSection.INBOX -> uiState.inboxArticles
                else -> emptyList()
            }
            val idx = articles.indexOfFirst { it.id == id }
            if (idx >= 0) {
                val state = when (uiState.activeSection) {
                    FlussoSection.SAVED -> savedListState
                    else -> inboxListState
                }
                state.animateScrollToItem(idx)
            }
        }
    }

    var lastSelectedRedditPostId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(uiState.selectedRedditPost) {
        if (uiState.selectedRedditPost != null) {
            lastSelectedRedditPostId = uiState.selectedRedditPost?.id
        } else if (lastSelectedRedditPostId != null) {
            val id = lastSelectedRedditPostId
            lastSelectedRedditPostId = null
            val idx = uiState.redditPosts.indexOfFirst { it.id == id }
            if (idx >= 0) {
                redditListState.animateScrollToItem(idx)
            }
        }
    }

    var wasRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.isRefreshing) {
        if (wasRefreshing && !uiState.isRefreshing) {
            inboxListState.scrollToItem(0)
            savedListState.scrollToItem(0)
        }
        wasRefreshing = uiState.isRefreshing
    }

    var wasRedditRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.isRedditRefreshing) {
        if (wasRedditRefreshing && !uiState.isRedditRefreshing) {
            redditListState.scrollToItem(0)
        }
        wasRedditRefreshing = uiState.isRedditRefreshing
    }

    // Mark visible & scrolled-past Inbox articles as read after 2 seconds dwell time (sticky until leaving section)
    val latestInboxArticles by rememberUpdatedState(uiState.inboxArticles)
    LaunchedEffect(inboxListState, uiState.activeSection, uiState.inboxUnreadOnly) {
        if (uiState.activeSection != FlussoSection.INBOX) return@LaunchedEffect
        var userHasScrolled = false
        val markedInSession = HashSet<String>()
        snapshotFlow {
            val info = inboxListState.layoutInfo
            val firstIdx = inboxListState.firstVisibleItemIndex
            val firstOffset = inboxListState.firstVisibleItemScrollOffset
            val lastVisibleIdx = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            Triple(firstIdx, firstOffset, lastVisibleIdx)
        }.collect { (firstIdx, firstOffset, lastVisibleIdx) ->
            if (firstIdx > 0 || firstOffset > 24) {
                userHasScrolled = true
            }
            if (userHasScrolled && lastVisibleIdx >= 0) {
                delay(2000L)
                val articles = latestInboxArticles
                if (articles.isNotEmpty()) {
                    val limit = lastVisibleIdx.coerceAtMost(articles.lastIndex)
                    val toMark = ArrayList<String>()
                    for (i in 0..limit) {
                        val art = articles[i]
                        if (!art.isRead && markedInSession.add(art.id)) {
                            toMark.add(art.id)
                        }
                    }
                    if (toMark.isNotEmpty()) {
                        viewModel.markVisibleArticlesAsRead(toMark)
                    }
                }
            }
        }
    }

    BackHandler {
        when {
            uiState.selectedImageUrl != null -> viewModel.closeImageViewer()
            uiState.selectedRedditPost != null -> viewModel.closeRedditPost()
            uiState.selectedArticle != null -> viewModel.closeArticle()
            uiState.isAddSubredditDialogOpen -> viewModel.setAddSubredditDialogOpen(false)
            uiState.isAddFeedDialogOpen -> viewModel.setAddFeedDialogOpen(false)
            uiState.isMarkAllDialogOpen -> viewModel.setMarkAllDialogOpen(false)
            uiState.isSettingsOpen -> viewModel.toggleSettingsOpen()
            uiState.isSearchOpen -> viewModel.toggleSearch()
            uiState.activeSection != FlussoSection.INBOX -> {
                scope.launch { pagerState.animateScrollToPage(FlussoSection.INBOX.index) }
            }
            else -> onExitApp()
        }
    }

    val baseBg by animateColorAsState(
        targetValue = when (uiState.activeSection) {
            FlussoSection.SAVED -> FlussoColors.SavedBg
            FlussoSection.INBOX -> FlussoColors.InboxBg
            FlussoSection.REDDIT -> FlussoColors.RedditBg
        },
        animationSpec = tween(durationMillis = 450),
        label = "sectionBaseBg"
    )
    val feedsMap = remember(uiState.feeds) { uiState.feeds.associateBy { it.id } }
    val hasModalOverlay = uiState.isSettingsOpen ||
        uiState.isMarkAllDialogOpen ||
        uiState.isAddFeedDialogOpen ||
        uiState.isAddSubredditDialogOpen
    val modalBlurModifier = if (hasModalOverlay && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(16.dp)
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(baseBg)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(modalBlurModifier)
        ) {
            FlussoAmbientBackground(activeSection = uiState.activeSection)

            Column(modifier = Modifier.fillMaxSize()) {
            FlussoHeader(
                activeSection = uiState.activeSection,
                headerScrolled = headerScrolled,
                inboxUnreadOnly = uiState.inboxUnreadOnly,
                redditSort = uiState.redditSort,
                isSearchOpen = uiState.isSearchOpen,
                searchQuery = uiState.searchQuery,
                evidenzaFilter = uiState.selectedEvidenza,
                feeds = uiState.feeds,
                selectedSourceId = uiState.selectedSourceId,
                subreddits = uiState.subreddits,
                selectedSubreddit = uiState.selectedSubreddit,
                progress = uiState.refreshProgress,
                onScrollToTop = {
                    scope.launch { activeListState.animateScrollToItem(0) }
                },
                onSearchQueryChange = viewModel::setSearchQuery,
                onCloseSearch = viewModel::toggleSearch,
                onEvidenzaChange = viewModel::setEvidenzaFilter,
                onSourceChange = viewModel::setSourceFilter,
                onSubredditChange = viewModel::setSubredditFilter
            )

            HorizontalPager(
                state = pagerState,
                userScrollEnabled = uiState.selectedArticle == null && uiState.selectedRedditPost == null && uiState.selectedImageUrl == null,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { pageIndex ->
                val section = FlussoSection.fromIndex(pageIndex)
                val pageOffset = ((pagerState.currentPage - pageIndex) + pagerState.currentPageOffsetFraction)
                    .absoluteValue.coerceIn(0f, 1f)

                val sectionPageBg = when (section) {
                    FlussoSection.SAVED -> FlussoColors.SavedBg.copy(alpha = 0.72f)
                    FlussoSection.INBOX -> FlussoColors.InboxBg.copy(alpha = 0.72f)
                    FlussoSection.REDDIT -> FlussoColors.RedditBg.copy(alpha = 0.72f)
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(sectionPageBg)
                        .graphicsLayer {
                            val scale = 1f - (0.015f * pageOffset)
                            scaleX = scale
                            scaleY = scale
                            alpha = 1f - (0.65f * pageOffset)
                        }
                ) {
                    SectionGlowOverlay(variant = section)

                    when (section) {
                        FlussoSection.SAVED -> {
                            ArticleSectionList(
                                listState = savedListState,
                                articles = uiState.savedArticles,
                                feedsMap = feedsMap,
                                isSavedSection = true,
                                onArticleClick = viewModel::openArticle,
                                onToggleFavorite = viewModel::toggleFavorite,
                                emptyContent = {
                                    EmptySectionPlaceholder(
                                        icon = Icons.Rounded.StarOutline,
                                        iconTint = FlussoColors.SavedAmber.copy(alpha = 0.45f),
                                        title = "No favorites yet",
                                        subtitle = "Tieni premuto su un articolo per salvarlo nei preferiti."
                                    )
                                }
                            )
                        }

                        FlussoSection.INBOX -> {
                            PullToRefreshBox(
                                isRefreshing = uiState.isRefreshing,
                                onRefresh = viewModel::refreshFeeds,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                ArticleSectionList(
                                    listState = inboxListState,
                                    articles = uiState.inboxArticles,
                                    feedsMap = feedsMap,
                                    isSavedSection = false,
                                    onArticleClick = viewModel::openArticle,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    emptyContent = {
                                        EmptySectionPlaceholder(
                                            icon = Icons.Rounded.Inbox,
                                            iconTint = FlussoColors.InboxBlue.copy(alpha = 0.45f),
                                            title = if (uiState.feeds.isEmpty()) "No feeds yet" else "All caught up",
                                            subtitle = if (uiState.feeds.isEmpty()) {
                                                "Aggiungi un feed RSS o Atom per iniziare a leggere."
                                            } else {
                                                "Tocca Inbox nella barra in basso per passare tra Unread e All."
                                            },
                                            actionLabel = if (uiState.feeds.isEmpty()) "Aggiungi feed" else null,
                                            onAction = if (uiState.feeds.isEmpty()) {
                                                { viewModel.setAddFeedDialogOpen(true) }
                                            } else null
                                        )
                                    }
                                )
                            }
                        }

                        FlussoSection.REDDIT -> {
                            PullToRefreshBox(
                                isRefreshing = uiState.isRedditRefreshing,
                                onRefresh = { viewModel.refreshReddit(silentIfEmpty = false) },
                                modifier = Modifier.fillMaxSize()
                            ) {
                                RedditSectionList(
                                    listState = redditListState,
                                    posts = uiState.redditPosts,
                                    subredditsEmpty = uiState.subreddits.isEmpty(),
                                    isLoadingMore = uiState.isLoadingMoreReddit,
                                    onPostClick = { post -> viewModel.openRedditPost(post) },
                                    onImageClick = viewModel::openImageViewer,
                                    onLoadMore = viewModel::loadMoreReddit,
                                    onAddSubreddit = { viewModel.setAddSubredditDialogOpen(true) }
                                )
                            }
                        }
                    }
                }
            }
        }

        val controlsVisible = bottomBarVisible && !uiState.isSettingsOpen && uiState.selectedArticle == null && uiState.selectedRedditPost == null && uiState.selectedImageUrl == null
        val fabOffsetX by animateDpAsState(
            targetValue = if (controlsVisible) 0.dp else 120.dp,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.8f),
            label = "fabOffsetX"
        )
        val fabAlpha by animateFloatAsState(
            targetValue = if (controlsVisible) 1f else 0f,
            animationSpec = tween(durationMillis = 250),
            label = "fabAlpha"
        )

        FlussoFloatingActions(
            activeSection = uiState.activeSection,
            isSearchOpen = uiState.isSearchOpen,
            isRefreshing = uiState.isRefreshing,
            onToggleSearch = viewModel::toggleSearch,
            onRefreshFeeds = viewModel::refreshActiveSection,
            onOpenMarkAllDialog = { viewModel.setMarkAllDialogOpen(true) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 24.dp, bottom = 100.dp)
                .offset(x = fabOffsetX)
                .graphicsLayer { alpha = fabAlpha }
        )

        val accentColor = FlussoColors.InboxIndigo
        val bottomBarOffsetY by animateDpAsState(
            targetValue = if (controlsVisible) 0.dp else 160.dp,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.8f),
            label = "bottomBarOffset"
        )

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .offset(y = bottomBarOffsetY)
        ) {
            FlussoBottomBar(
                activeSection = uiState.activeSection,
                isSettingsOpen = uiState.isSettingsOpen,
                savedCount = uiState.savedCount,
                unreadCount = uiState.unreadCount,
                redditUnreadCount = uiState.redditUnreadCount,
                themeAccentColor = accentColor,
                onSelectSection = { target ->
                    val isSame = !uiState.isSettingsOpen && uiState.activeSection == target
                    viewModel.onBottomBarSectionTap(target)
                    scope.launch {
                        if (isSame) {
                            activeListState.animateScrollToItem(0)
                        } else {
                            pagerState.animateScrollToPage(target.index)
                        }
                    }
                },
                onOpenSettings = viewModel::toggleSettingsOpen,
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(16.dp, RoundedCornerShape(32.dp))
                    .clip(RoundedCornerShape(32.dp))
            )
        }
        }

        if (uiState.isMarkAllDialogOpen) {
            MarkAllReadDialog(
                activeSection = uiState.activeSection,
                onDismiss = { viewModel.setMarkAllDialogOpen(false) },
                onConfirm = viewModel::markAllAsRead
            )
        }

        if (uiState.isAddFeedDialogOpen) {
            AddFeedDialog(
                isLoading = uiState.isAddingFeed,
                error = uiState.errorMessage,
                onDismiss = { viewModel.setAddFeedDialogOpen(false) },
                onAddFeed = viewModel::addFeed
            )
        }

        if (uiState.isAddSubredditDialogOpen) {
            AddSubredditDialog(
                isLoading = uiState.isAddingSubreddit,
                error = uiState.errorMessage,
                onDismiss = { viewModel.setAddSubredditDialogOpen(false) },
                onAddSubreddit = viewModel::addSubreddit
            )
        }

        AnimatedVisibility(
            visible = uiState.selectedArticle != null,
            enter = fadeIn() + slideInVertically { it / 16 },
            exit = fadeOut() + slideOutVertically { it / 16 }
        ) {
            uiState.selectedArticle?.let { selected ->
                val feed = feedsMap[selected.feedId]
                val activeArticles = if (uiState.activeSection == FlussoSection.SAVED) {
                    uiState.savedArticles
                } else {
                    uiState.inboxArticles
                }
                val currentIdx = activeArticles.indexOfFirst { it.id == selected.id }

                ArticleReaderScreen(
                    article = selected,
                    feedName = feed?.title ?: "Feed",
                    feedImageUrl = feed?.imageUrl,
                    fullContent = uiState.readerContent,
                    isLoading = uiState.isReaderLoading,
                    hasPrev = currentIdx > 0,
                    hasNext = currentIdx in 0 until (activeArticles.size - 1),
                    onClose = viewModel::closeArticle,
                    onPrev = viewModel::openPrevArticle,
                    onNext = viewModel::openNextArticle,
                    onToggleFavorite = { viewModel.toggleFavorite(selected) },
                    onImageClick = viewModel::openImageViewer
                )
            }
        }

        AnimatedVisibility(
            visible = uiState.selectedRedditPost != null,
            enter = fadeIn() + slideInVertically { it / 12 },
            exit = fadeOut() + slideOutVertically { it / 12 }
        ) {
            uiState.selectedRedditPost?.let { post ->
                val currentIdx = uiState.redditPosts.indexOfFirst { it.id == post.id }
                RedditPostReaderScreen(
                    post = post,
                    comments = uiState.redditComments,
                    isLoading = uiState.isRedditCommentsLoading,
                    error = uiState.redditCommentsError,
                    hasPrev = currentIdx > 0,
                    hasNext = currentIdx in 0 until (uiState.redditPosts.size - 1),
                    onClose = viewModel::closeRedditPost,
                    onPrev = viewModel::openPrevRedditPost,
                    onNext = viewModel::openNextRedditPost,
                    onRetry = viewModel::retryRedditComments,
                    onImageClick = viewModel::openImageViewer
                )
            }
        }

        AnimatedVisibility(
            visible = uiState.isSettingsOpen,
            enter = fadeIn() + slideInVertically { it / 8 },
            exit = fadeOut() + slideOutVertically { it / 8 }
        ) {
            SettingsSheet(
                settings = uiState.settings,
                feeds = uiState.feeds,
                subreddits = uiState.subreddits,
                articleCountByFeed = uiState.articleCountByFeed,
                latestPubDateByFeed = uiState.latestPubDateByFeed,
                progress = uiState.refreshProgress,
                errorLogs = uiState.errorLogs,
                updateCheckResult = uiState.updateCheckResult,
                isCheckingUpdates = uiState.isCheckingUpdates,
                xmlViewerContent = uiState.xmlViewerContent,
                isXmlLoading = uiState.isXmlLoading,
                xmlViewerError = uiState.xmlViewerError,
                statusNotice = uiState.statusNotice,
                onDismiss = viewModel::toggleSettingsOpen,
                onUpdateSettings = viewModel::updateSettings,
                onOpenAddFeed = { viewModel.setAddFeedDialogOpen(true) },
                onOpenAddSubreddit = { viewModel.setAddSubredditDialogOpen(true) },
                onUpdateFeed = viewModel::updateFeed,
                onRemoveFeed = viewModel::removeFeed,
                onRemoveSubreddit = viewModel::removeSubreddit,
                onLoadFeedXml = viewModel::loadFeedXml,
                onClearFeedXml = viewModel::clearFeedXml,
                onBuildOpmlExport = viewModel::buildOpmlExport,
                onBuildJsonBackupExport = viewModel::buildJsonBackupExport,
                onImportOpml = viewModel::importOpml,
                onImportJsonBackup = viewModel::importJsonBackup,
                onCheckUpdates = viewModel::checkForUpdates,
                onClearErrorLogs = viewModel::clearRefreshErrorLogs,
                onClearStatusNotice = viewModel::clearStatusNotice
            )
        }

        AnimatedVisibility(
            visible = uiState.selectedImageUrl != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            uiState.selectedImageUrl?.let { imageUrl ->
                ImageViewerOverlay(
                    imageUrl = imageUrl,
                    onDismiss = viewModel::closeImageViewer
                )
            }
        }
    }
}

@Composable
private fun RedditSectionList(
    listState: LazyListState,
    posts: List<RedditPostEntity>,
    subredditsEmpty: Boolean,
    isLoadingMore: Boolean,
    onPostClick: (RedditPostEntity) -> Unit,
    onImageClick: (String) -> Unit,
    onLoadMore: () -> Unit,
    onAddSubreddit: () -> Unit
) {
    if (posts.isEmpty()) {
        EmptySectionPlaceholder(
            icon = Icons.Rounded.ChatBubbleOutline,
            iconTint = FlussoColors.RedditPurple.copy(alpha = 0.45f),
            title = if (subredditsEmpty) "No subreddits yet" else "No Reddit posts",
            subtitle = if (subredditsEmpty) {
                "Aggiungi un subreddit per vedere i post qui."
            } else {
                "Trascina verso il basso per aggiornare o tocca Reddit per alternare Trending/New."
            },
            actionLabel = if (subredditsEmpty) "Aggiungi subreddit" else null,
            onAction = if (subredditsEmpty) onAddSubreddit else null
        )
    } else {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 6.dp, top = 4.dp, end = 6.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(posts, key = { it.id }, contentType = { "reddit_post" }) { post ->
                Box(modifier = Modifier.scrollFadeItem(listState = listState, itemKey = post.id)) {
                    RedditPostCard(
                        post = post,
                        onClick = { onPostClick(post) },
                        onImageClick = onImageClick
                    )
                }
            }
            item(key = "reddit_load_more_footer", contentType = "footer") {
                LaunchedEffect(posts.size) {
                    onLoadMore()
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(FlussoColors.RedditPurple.copy(alpha = 0.12f))
                            .border(1.dp, FlussoColors.RedditPurple.copy(alpha = 0.25f), CircleShape)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isLoadingMore) {
                            CircularProgressIndicator(
                                color = FlussoColors.RedditPurple,
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp
                            )
                        }
                        Text(
                            text = if (isLoadingMore) "LOADING MORE POSTS" else "CARICA ALTRI POST",
                            color = FlussoColors.RedditPurpleLight,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArticleSectionList(
    listState: LazyListState,
    articles: List<ArticleEntity>,
    feedsMap: Map<String, com.flusso.app.data.model.FeedEntity>,
    isSavedSection: Boolean,
    onArticleClick: (ArticleEntity) -> Unit,
    onToggleFavorite: (ArticleEntity) -> Unit,
    emptyContent: @Composable () -> Unit
) {
    if (articles.isEmpty()) {
        emptyContent()
    } else {
        val pulseAlphaProvider: () -> Float = if (!isSavedSection) {
            val pulseTransition = rememberInfiniteTransition(label = "inboxPulse")
            val pulseAlphaState = pulseTransition.animateFloat(
                initialValue = 0.55f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
                label = "inboxPulseAlpha"
            )
            remember(pulseAlphaState) { { pulseAlphaState.value } }
        } else {
            { 1f }
        }

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 6.dp, top = 4.dp, end = 6.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(articles, key = { it.id }, contentType = { "rss_article" }) { article ->
                val feed = feedsMap[article.feedId]
                Box(modifier = Modifier.scrollFadeItem(listState = listState, itemKey = article.id)) {
                    RssArticleCard(
                        article = article,
                        feedName = feed?.title ?: "Feed",
                        isSavedSection = isSavedSection,
                        onClick = { onArticleClick(article) },
                        onToggleFavorite = { onToggleFavorite(article) },
                        pulseAlphaProvider = pulseAlphaProvider
                    )
                }
            }
        }
    }
}

private fun Modifier.scrollFadeItem(
    listState: LazyListState,
    itemKey: Any,
    bottomObstruction: Dp = 92.dp
): Modifier = graphicsLayer {
    val layoutInfo = listState.layoutInfo
    val visibleItems = layoutInfo.visibleItemsInfo
    var isExitingTop = false
    val rawVisibility = if (visibleItems.isEmpty()) {
        1f
    } else {
        val itemInfo = visibleItems.firstOrNull { it.key == itemKey }
        if (itemInfo == null || itemInfo.size <= 0) {
            0f
        } else {
            val topInsetPx = 10.dp.toPx()
            val bottomObstructionPx = bottomObstruction.toPx()
            val effectiveStart = layoutInfo.viewportStartOffset + topInsetPx
            val effectiveEnd = (layoutInfo.viewportEndOffset - bottomObstructionPx)
                .coerceAtLeast(effectiveStart + 1f)
            val itemTop = itemInfo.offset.toFloat()
            val itemBottom = (itemInfo.offset + itemInfo.size).toFloat()
            val fadeZone = minOf(200.dp.toPx(), itemInfo.size * 0.65f).coerceAtLeast(1f)
            val topVis = ((itemBottom - effectiveStart) / fadeZone).coerceIn(0f, 1f)
            val bottomVis = ((effectiveEnd - itemTop) / fadeZone).coerceIn(0f, 1f)
            isExitingTop = topVis < bottomVis
            minOf(topVis, bottomVis)
        }
    }
    val eased = rawVisibility * rawVisibility * (3f - 2f * rawVisibility)
    alpha = eased
    val scale = 0.90f + (0.10f * eased)
    scaleX = scale
    scaleY = scale
    translationY = if (eased >= 0.999f) {
        0f
    } else {
        (1f - eased) * (if (isExitingTop) -12.dp.toPx() else 12.dp.toPx())
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val blurPx = ((1f - eased) * 11f).toInt().toFloat()
        renderEffect = if (blurPx >= 1f) {
            AndroidRenderEffect.createBlurEffect(
                blurPx,
                blurPx,
                Shader.TileMode.CLAMP
            ).asComposeRenderEffect()
        } else {
            null
        }
    }
}

@Composable
private fun AddFeedDialog(
    isLoading: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onAddFeed: (String) -> Unit
) {
    var urlInput by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(FlussoColors.DialogGlass)
                .border(1.dp, FlussoColors.CardGlassBorder, RoundedCornerShape(24.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Aggiungi Feed RSS",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = FlussoColors.TextPrimary
            )
            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                singleLine = true,
                placeholder = { Text("https://sito.it o URL feed", color = FlussoColors.TextMuted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = FlussoColors.InboxBlue,
                    unfocusedBorderColor = FlussoColors.CardGlassBorder
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            if (!error.isNullOrBlank()) {
                Text(text = error, color = FlussoColors.ErrorRed, fontSize = 12.sp)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = FlussoColors.FabDark),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Annulla", color = FlussoColors.TextPrimary)
                }
                Button(
                    onClick = { onAddFeed(urlInput) },
                    enabled = !isLoading && urlInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = FlussoColors.InboxBlueDeep),
                    shape = CircleShape,
                    modifier = Modifier.weight(1f)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(" Aggiungi", color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun AddSubredditDialog(
    isLoading: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onAddSubreddit: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(FlussoColors.DialogGlass)
                .border(1.dp, FlussoColors.CardGlassBorder, RoundedCornerShape(24.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Aggiungi Subreddit",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = FlussoColors.TextPrimary
            )
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                singleLine = true,
                placeholder = { Text("r/italy o nome subreddit", color = FlussoColors.TextMuted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = FlussoColors.RedditPurple,
                    unfocusedBorderColor = FlussoColors.CardGlassBorder
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            if (!error.isNullOrBlank()) {
                Text(text = error, color = FlussoColors.ErrorRed, fontSize = 12.sp)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = FlussoColors.FabDark),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Annulla", color = FlussoColors.TextPrimary)
                }
                Button(
                    onClick = { onAddSubreddit(input) },
                    enabled = !isLoading && input.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = FlussoColors.RedditPurpleDeep),
                    shape = CircleShape,
                    modifier = Modifier.weight(1f)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(" Aggiungi", color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptySectionPlaceholder(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp)
            .padding(bottom = 96.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(64.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            fontSize = 14.sp,
            color = FlussoColors.TextMuted,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onAction,
                colors = ButtonDefaults.buttonColors(containerColor = FlussoColors.InboxBlueDeep),
                shape = CircleShape
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(" $actionLabel", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
