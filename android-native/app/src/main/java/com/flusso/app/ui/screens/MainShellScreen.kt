package com.flusso.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flusso.app.data.model.ArticleEntity
import com.flusso.app.data.model.RedditPostEntity
import com.flusso.app.data.model.SwipeAction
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
import kotlin.math.absoluteValue

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainShellScreen(
    viewModel: FlussoViewModel = viewModel(),
    pureBlack: Boolean = true,
    onExitApp: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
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

    LaunchedEffect(pagerState.currentPage) {
        viewModel.onSectionSelectedFromPager(FlussoSection.fromIndex(pagerState.currentPage))
    }

    // Auto-mark visible unread Inbox articles as read after 5s when scrolled to bottom
    val inboxAtBottom by remember(inboxListState, uiState.inboxArticles) {
        derivedStateOf {
            val info = inboxListState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            uiState.inboxArticles.isNotEmpty() && lastVisible >= info.totalItemsCount - 1
        }
    }
    LaunchedEffect(inboxAtBottom, uiState.activeSection, uiState.inboxArticles) {
        if (uiState.activeSection == FlussoSection.INBOX && inboxAtBottom) {
            val visibleIndices = inboxListState.layoutInfo.visibleItemsInfo.map { it.index }.toSet()
            val unreadVisibleIds = uiState.inboxArticles
                .filterIndexed { idx, art -> idx in visibleIndices && !art.isRead }
                .map { it.id }
            if (unreadVisibleIds.isNotEmpty()) {
                delay(5000)
                viewModel.markVisibleArticlesAsRead(unreadVisibleIds)
            }
        }
    }

    BackHandler {
        when {
            uiState.selectedImageUrl != null -> viewModel.closeImageViewer()
            uiState.isConsoleLogsOpen -> viewModel.setConsoleLogsOpen(false)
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

    val baseBg = if (pureBlack) FlussoColors.PureBlack else FlussoColors.DeepNight
    val feedsMap = remember(uiState.feeds) { uiState.feeds.associateBy { it.id } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(baseBg)
    ) {
        FlussoAmbientBackground(activeSection = uiState.activeSection)

        Column(modifier = Modifier.fillMaxSize()) {
            FlussoHeader(
                activeSection = uiState.activeSection,
                headerScrolled = headerScrolled,
                inboxUnreadOnly = uiState.inboxUnreadOnly,
                savedUnreadOnly = false,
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
                onToggleSectionFilterMode = {},
                onCycleRedditSort = {},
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

                Box(
                    modifier = Modifier
                        .fillMaxSize()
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
                                swipeLeft = uiState.settings.swipeLeftAction,
                                swipeRight = uiState.settings.swipeRightAction,
                                fontSize = uiState.settings.fontSize,
                                onArticleClick = viewModel::openArticle,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onRemoveFromSaved = { id -> viewModel.removeFromSaved(id) },
                                emptyContent = {
                                    EmptySectionPlaceholder(
                                        icon = Icons.Rounded.StarOutline,
                                        iconTint = FlussoColors.SavedAmber.copy(alpha = 0.45f),
                                        title = "No favorites yet",
                                        subtitle = "Tieni premuto per 1 secondo su un articolo per salvarlo nei preferiti."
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
                                    swipeLeft = uiState.settings.swipeLeftAction,
                                    swipeRight = uiState.settings.swipeRightAction,
                                    fontSize = uiState.settings.fontSize,
                                    onArticleClick = viewModel::openArticle,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onRemoveFromSaved = {},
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
                                    fontSize = uiState.settings.fontSize,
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
        )

        val accentColor = remember(uiState.settings.themeColorHex) {
            runCatching { Color(android.graphics.Color.parseColor(uiState.settings.themeColorHex)) }
                .getOrDefault(FlussoColors.InboxIndigo)
        }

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
            modifier = Modifier.align(Alignment.BottomCenter)
        )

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
                    fontSize = uiState.settings.fontSize,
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
                onOpenConsoleLogs = { viewModel.setConsoleLogsOpen(true) },
                onClearErrorLogs = viewModel::clearRefreshErrorLogs,
                onClearStatusNotice = viewModel::clearStatusNotice
            )
        }

        if (uiState.isConsoleLogsOpen) {
            ConsoleLogsModal(
                logs = uiState.consoleLogs,
                onClearLogs = viewModel::clearConsoleLogs,
                onDismiss = { viewModel.setConsoleLogsOpen(false) }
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
    fontSize: String,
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
            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(posts, key = { it.id }) { post ->
                RedditPostCard(
                    post = post,
                    fontSize = fontSize,
                    onClick = { onPostClick(post) },
                    onImageClick = onImageClick
                )
            }
            item {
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
    swipeLeft: SwipeAction,
    swipeRight: SwipeAction,
    fontSize: String,
    onArticleClick: (ArticleEntity) -> Unit,
    onToggleFavorite: (ArticleEntity) -> Unit,
    onRemoveFromSaved: (String) -> Unit,
    emptyContent: @Composable () -> Unit
) {
    if (articles.isEmpty()) {
        emptyContent()
    } else {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(articles, key = { it.id }) { article ->
                val feed = feedsMap[article.feedId]
                RssArticleCard(
                    article = article,
                    feedName = feed?.title ?: "Feed",
                    isSavedSection = isSavedSection,
                    swipeLeftAction = swipeLeft,
                    swipeRightAction = swipeRight,
                    fontSize = fontSize,
                    onClick = { onArticleClick(article) },
                    onToggleFavorite = { onToggleFavorite(article) },
                    onRemoveFromSaved = { onRemoveFromSaved(article.id) }
                )
            }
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
